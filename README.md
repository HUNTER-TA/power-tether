# PowerTether

**PowerTether** は、外部 USB 給電の有無に連動して root 化済み Android 端末の **起動維持・複合超省電力モード移行・自動復帰・安全シャットダウン** を完全自動制御する汎用電源ライフサイクル管理アプリです。

主検証ターゲット: **Google Pixel 7a (Magisk root化済み / Android 13〜15+)**

## 主なユースケース

- **車載専用端末（ACC 電源連動）**: イグニッション ON（USB 給電開始）で自動起動。コンビニ立ち寄り等の短時間停車は超省電力モードで即復帰し、長時間の駐車時は自動で安全シャットダウンしてバッテリー消費を防止。
- **壁掛けスマートホーム・ダッシュボード / キオスク・サイネージ**: 外部電源スケジュールや停電に連動して自動休止・安全シャットダウン。
- **定点観測・常設モニター端末**: 給電中のみ稼働し、非給電時は電力消費を極限まで抑制して端末バッテリーを保護。

## 主な機能

1. **Direct Boot 対応の常駐監視**
   - `LOCKED_BOOT_COMPLETED` に対応し、端末起動直後のロック未解除状態から USB 給電状態を監視します。非給電状態で起動した場合も自動的にタイマー監視へ入ります。
2. **給電チャタリング対策（デバウンス）**
   - エンジン始動時の電圧降下や一瞬の接触断を指定秒数（デフォルト 10 秒）無視し、誤動作を防止します。
3. **2段階タイマー（Deep Doze 耐性）**
   - `AlarmManager.setExactAndAllowWhileIdle` により、超省電力・Deep Doze 中でも正確な時刻に起床して制御します。
   - 非給電確定 → 一定時間（デフォルト 5 分）後に **超省電力モード** → さらに一定時間（デフォルト 30 分）後に **安全シャットダウン**。
4. **複合カスタム超省電力モード & 自動復元（Snapshot & Restore）**
   - 画面消灯（`KEYCODE_SLEEP`）、メディア停止、OS バッテリーセーバー ON、機内モード一括 ON（または Wi-Fi/BT/モバイルデータ/位置情報の個別 OFF）、Deep Doze 強制、Pixel スーパーバッテリーセーバー（Flipendo・任意）を UI から項目別に ON/OFF 可能。
   - 移行直前の状態を Device Protected Storage に保存し、給電復帰時に元の状態へ復元＆画面自動点灯（`KEYCODE_WAKEUP`）します。
   - シャットダウン直前にも必ず無線・省電力状態を復元してから電源を切るため、次回自動起動時に機内モードが残るトラブルを防ぎます。
5. **安全・保護機能**
   - **低バッテリー即時シャットダウン**: 非給電時に残量が閾値（デフォルト 15%）以下になったらタイマーを待たず安全シャットダウン。
   - **緊急一時停止（ポーズ）**: アプリ UI および常駐通知のアクションボタンからワンタップでタイマー＆シャットダウンを停止（次回給電接続時の自動再開オプション付き）。
6. **シャットダウン復帰時の音楽自動再開（Amazon Music / Android Auto 対応）**
   - `NotificationListenerService`（イベント駆動・ポーリングなし）で直前に再生していた曲名・アーティスト・プレイリスト情報を Device Protected Storage へ自動記憶します。
   - シャットダウン後の起動や Android Auto 接続時に、Amazon Music 等がキュー空（`PlaybackState = NONE`）で純正の自動再生が空振りした場合のみ、`MediaBrowser` 経由で裏からセッションを起こし、直前の曲・プレイリスト再現 → フォールバック指定（例: `マイ・サウンドトラック` や指定プレイリスト名／URL）の順で自動再生します。

---

## 導入手順（Google Pixel 7a / Magisk Root 環境）

### 1. APK のインストールと初期設定

1. [GitHub Releases](../../releases) から最新 APK をダウンロードするか、ローカルで `./scripts/build-apk.sh` を実行して APK を生成します。
2. 端末へインストールします：
   ```bash
   adb install -r dist/power-tether-debug.apk
   ```
3. 端末で **PowerTether** を起動し、通知権限と **Magisk のスーパーユーザー（root）権限** を許可します。
4. アプリ下部タブ **「診断・ログ」** を開き、**「最適化除外を適用」** をタップします（Doze ホワイトリスト登録・Exact Alarm 権限許可を root で一括適用します）。

### 2. 電源 OFF 状態からの USB 給電自動起動設定（初回1回のみ）

電源 OFF 状態から USB 給電開始で自動起動する挙動は OS 起動前のレイヤーで制御されるため、初回のみ PC から設定します。

#### 方法 A（第一推奨・最も安全）: Fastboot コマンド
```bash
./scripts/setup-autoboot/enable-fastboot-autoboot.sh
```
または手動実行：
```bash
adb reboot bootloader
fastboot oem off-mode-charge 0
fastboot reboot
```

#### 方法 B（フォールバック）: Pixel 7a `init_boot.img` パッチ
ファームウェア側で `fastboot oem off-mode-charge 0` が `FAILED` となる場合は、[`scripts/setup-autoboot/README.md`](scripts/setup-autoboot/README.md) に記載の Magisk `init_boot.img` `overlay.d` 注入手順を使用してください（0% バッテリーでの無限再起動を防ぐ最低残量ガード付き）。

---

## 実機動作確認チェックリスト

導入後、以下の手順で動作を確認してください：

1. **「タイマー」タブ** でテスト用に短縮設定にする（例: チャタリング `5秒` / 超省電力 `15秒` / シャットダウン `30秒`）。
2. USB ケーブルを抜き、5 秒以内に再接続 → 超省電力に入らず「給電中」へ戻ること。
3. USB ケーブルを抜いて約 20 秒待機 → 画面消灯・機内モード ON・省電力 ON になること。
4. 超省電力中に USB ケーブルを再接続 → 画面が自動点灯し、機内モード OFF・元の無線状態へ復元されること。
5. 通知または「状態」タブから **「緊急一時停止」** を押し、ケーブルを抜いてもシャットダウンしないこと。
6. 一時停止を解除してケーブルを抜き、約 50 秒待機 → 状態復元後に自動でシャットダウンすること。
7. 電源 OFF の状態で USB ケーブルを接続 → 自動起動し、ロック画面のまま抜いても監視タイマーが動くこと。
8. 確認後、運用したい時間（例: デバウンス 10 秒 / 超省電力 5 分 / シャットダウン 30 分）へ戻します。

---

## ローカルビルド（Docker）

JDK や Android SDK をホストにインストールせず、共通ビルダーイメージ（`ghcr.io/hunter-ta/android-builder:sdk35`）でテスト・Lint・APK ビルドまで完結できます。

```bash
# 統一 CLI（導入済み環境）
android-dev build debug

# またはスタンドアロンラッパー
./scripts/build-apk.sh debug
```

成果物は `dist/power-tether-debug.apk` に出力されます。

---

## アプリ内アップデートと権限について

「診断・ログ」タブの **アプリ更新** カードから GitHub Releases の最新バージョンを確認・ダウンロード・インストールできます。

- **通信の透明性（`INTERNET` 権限）**: ユーザーがロック解除後に「アップデートを確認」や「ダウンロード＆更新」をタップしたときのみ GitHub Releases API へ HTTPS 通信を行います（バックグラウンド常時ポーリングは一切行いません）。
- **整合性検証（`REQUEST_INSTALL_PACKAGES` 権限）**: ダウンロードした APK は同リリースの `SHA256SUMS.txt` と SHA-256 照合した上で OS 標準インストーラへ渡します。

---

## GitHub Actions による CI / Release 自動化

- **CI (`.github/workflows/ci.yml`)**: `HUNTER-TA/android-devkit` の共通 Reusable Workflow 経由でユニットテスト・Lint・Debug APK ビルドを自動実行します。
- **Release (`.github/workflows/release.yml`)**: `v1.0.0` などのタグを push（または Actions タブから手動実行）すると、テスト・Lint 通過後に APK と `SHA256SUMS.txt` を添付した GitHub Release を自動公開します。

### 署名付き Release APK を有効にする手順（推奨）

同一署名鍵でビルドすることで、次回以降のバージョンをアンインストールせずに上書きアップデートできます。

```bash
android-dev keystore create power-tether
android-dev keystore sync power-tether
android-dev release v1.0.0
```
