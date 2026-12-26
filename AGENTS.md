# AGENTS.md — PowerTether

このファイルは、LLM / コーディングエージェントが **PowerTether** リポジトリを理解・改修・テスト・リリースする際の指針と不変条件（Invariants）を定義します。

---

## 1. プロジェクト概要

- **アプリ名**: PowerTether (`com.powertether.app`)
- **目的**: 外部 USB 給電の有無をトリガーに、root 化済み Android 端末の起動維持・複合超省電力モード移行・自動復帰・安全シャットダウンを完全自動制御する汎用電源ライフサイクル管理ユーティリティ。
- **主なユースケース**:
  - 車載専用端末（ACC 電源連動）
  - 壁掛けスマートホーム・ダッシュボード / キオスク・サイネージ端末
  - 定点観測・常設モニター端末
- **主検証ターゲット**: Google Pixel 7a (`lynx`) / Android 13〜15+ (`minSdk=33`, `targetSdk=35`) / Magisk root
- **言語・フレームワーク**: Kotlin 2.0 / Jetpack Compose (Material 3) / Coroutines / Gradle Kotlin DSL

---

## 2. ディレクトリ構成とレイヤー責務

```text
power-tether/
├── AGENTS.md                         # 本ファイル（LLM向け開発指針）
├── README.md                         # ユーザー向け導入・運用ガイド
├── Dockerfile.build                  # ローカル再現ビルド用（JDK 17 + Android SDK 35）
├── .github/workflows/
│   ├── ci.yml                        # PR/push時の自動テスト・Lint・Debug APK生成
│   └── release.yml                   # タグ(v*)または手動実行時のRelease自動公開
├── scripts/
│   ├── build-apk.sh                  # Docker経由のテスト・Lint・APKビルド
│   ├── generate-keystore.sh          # Release署名Keystore & GitHub Secrets用Base64生成
│   └── setup-autoboot/               # OS起動前（電源OFF→USB給電自動起動）設定資産
└── app/src/
    ├── main/java/com/powertether/app/
    │   ├── domain/                   # 純粋Kotlin（Android SDK依存禁止）
    │   │   ├── PowerState.kt         # 状態・バッテリー情報・スナップショット・ログモデル
    │   │   ├── AppSettings.kt        # 設定モデルと範囲サニタイズ
    │   │   └── PowerStateMachine.kt  # 決定論的ステートマシン（Event -> NextState + Effects）
    │   ├── root/
    │   │   ├── RootShell.kt          # su -c 実行インターフェース＆タイムアウト付き実装
    │   │   └── RootPowerController.kt# 超省電力適用・状態復元・安全シャットダウン・診断
    │   ├── data/
    │   │   └── DeviceProtectedStore.kt # Direct Boot対応の永続化（設定・スナップショット・ログ）
    │   ├── service/
    │   │   ├── PowerTetherService.kt # 常駐Foreground Service・通知アクション・副作用実行
    │   │   ├── AlarmScheduler.kt     # Deep Doze耐性のExact Alarmスケジューラ
    │   │   ├── BatteryInfoParser.kt  # ACTION_BATTERY_CHANGEDパーサ
    │   │   └── PowerRuntimeBus.kt    # Service <-> UI 間のStateFlow共有
    │   ├── receiver/
    │   │   ├── BootReceiver.kt       # LOCKED_BOOT_COMPLETED / BOOT_COMPLETED / PACKAGE_REPLACED
    │   │   └── AlarmReceiver.kt      # Alarm発火 -> Serviceへフェーズタイムアウト通知
    │   └── ui/                       # Jetpack Compose UI（Material 3 ダークテーマ）
    └── test/java/com/powertether/app/
        ├── domain/PowerStateMachineTest.kt
        └── root/RootPowerControllerTest.kt
```

---

## 3. 設計上の不変条件（絶対に破らないこと）

1. **`domain/` パッケージは純粋 Kotlin に保つ**
   - `android.*` への import を追加してはならない。時刻は必ずイベント引数（`nowElapsedMs`, `nowWallMs`）で注入し、JVM 単体テストで決定論的に検証できる状態を維持する。
2. **Direct Boot 対応と Device Protected Storage の徹底**
   - 常設・車載端末は再起動後にロック画面（PIN未解除）で止まるケースが多い。
   - `AndroidManifest.xml` の `Application`, `PowerTetherService`, `BootReceiver`, `AlarmReceiver`, `MainActivity` には `android:directBootAware="true"` を維持する。
   - 設定・スナップショット・ログは必ず `Context.createDeviceProtectedStorageContext()` に保存し、通常の Credential Protected Storage を参照してはならない。
3. **Doze（ディープスリープ）中でもタイマーが止まらない設計**
   - 超省電力移行・シャットダウンまでの待機タイマーに `Coroutine delay()` や `Handler.postDelayed()` を使用してはならない（Deep Doze 中に停止する）。
   - 必ず `AlarmScheduler`（`AlarmManager.setExactAndAllowWhileIdle` + `ELAPSED_REALTIME_WAKEUP`）経由でスケジュールする。
4. **画面制御にトグルキーを使わない**
   - 消灯には必ず `input keyevent KEYCODE_SLEEP`、点灯には必ず `input keyevent KEYCODE_WAKEUP` を使用する。`KEYCODE_POWER` は現在状態によって反転するため使用禁止。
5. **シャットダウン前の状態復元 ＋ 起動時残存スナップショットの二重安全策**
   - 機内モードやバッテリーセーバーが ON のまま電源が切れると、次回自動起動時に通信不能になる。
   - `RootPowerController.executeShutdown()` はシャットダウンコマンド実行**前**に必ず `exitSuperSaver(..., wakeScreen = false)` で元の状態へ復元する。
   - さらに `PowerStateMachine` は起動時に `hadPersistedSnapshot == true` を検知した場合、必ず `ExitSuperSaver` を発行してリカバリする。
6. **状態遷移と root コマンド実行の直列化**
   - `PowerTetherService` 内の状態遷移と副作用実行は `stateMutex` で直列化し、実行中はタイムアウト付きの `PARTIAL_WAKE_LOCK` を保持する。
7. **OS 起動前自動起動スクリプトの 0% ブートループ防止**
   - `scripts/setup-autoboot/` の `init_boot` フォールバックスクリプトを改修する際は、バッテリー残量チェック（`MIN_CAPACITY >= 5`）を絶対に削除しないこと。

---

## 4. ビルド・テスト・Lint コマンド

### ローカル（Docker 経由・推奨）
```bash
# 統一 CLI（推奨）
android-dev build debug
android-dev build release

# スタンドアロン（android-dev 未導入環境でも共通 GHCR イメージで実行可）
./scripts/build-apk.sh debug
```

### ローカル（JDK 17 + Android SDK 35 が導入済みの環境）
```bash
./gradlew --no-daemon testDebugUnitTest
./gradlew --no-daemon lintDebug
./gradlew --no-daemon assembleDebug
```

### 変更時の必須チェック
- `domain/` または `root/` を変更したら、必ず対応するユニットテストを追加・更新し `testDebugUnitTest` が全件通過することを確認する。
- `AndroidManifest.xml` や権限・サービス種別を変更したら、必ず `lintDebug` でエラーがないことを確認する。

---

## 5. GitHub Actions CI / Release 運用規則

- **CI (`.github/workflows/ci.yml`)**: `HUNTER-TA/android-devkit` の Reusable Workflow (`reusable-android-ci.yml@v1`) を呼び出し、`main` への push / PR で自動実行。
- **Release (`.github/workflows/release.yml`)**: `HUNTER-TA/android-devkit` の Reusable Workflow (`reusable-android-release.yml@v1`) を呼び出し、`vX.Y.Z` タグ push または `workflow_dispatch` で GitHub Releases へ自動公開。
- **アプリ内アップデート**: 共通ライブラリ `io.github.hunter-ta:android-updater` により、ロック解除後の画面操作（オンデマンド）でのみ GitHub Releases API へ通信し、`SHA256SUMS.txt` で整合性検証のうえ OS 標準インストーラへ渡す（Direct Boot 起動シーケンスへ非干渉）。
- **禁止事項**: `.jks` / `.keystore` ファイルやパスワードを絶対にリポジトリへコミットしないこと。共通規約は [`/home/hunter/git/android_apps/AGENTS.md`](/home/hunter/git/android_apps/AGENTS.md) を参照。
