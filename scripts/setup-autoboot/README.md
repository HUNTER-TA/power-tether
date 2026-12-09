# 電源 OFF → USB 給電自動起動セットアップガイド（Google Pixel 7a）

Android アプリは電源 OFF 中には動作しないため、**「USB 給電開始で自動的に Android OS を起動する」** 挙動は初回のみ OS 起動前の設定を行います。

---

## 方法 1（第一推奨・最も安全）: Fastboot でオフモード充電を無効化

ブートローダアンロック済みの Pixel 端末では、まず以下のコマンドを試してください。

```bash
./enable-fastboot-autoboot.sh
```

または手動実行：

```bash
adb reboot bootloader
fastboot oem off-mode-charge 0
fastboot reboot
```

- `OKAY` が返れば完了です。電源を切った状態で USB ケーブルを挿すと、自動的に Android OS が起動します。
- 元に戻したい場合は `fastboot oem off-mode-charge 1` を実行してください。

---

## 方法 2（フォールバック）: Pixel 7a `init_boot.img` への `overlay.d` 注入

上記コマンドが `FAILED (remote: 'unknown command')` 等で非対応だった場合のみ、Pixel 7a の Magisk パッチ済み **`init_boot.img`**（Pixel 7 以降は `boot.img` ではなく `init_boot.img` に ramdisk があります）へ `on charger` 自動起動スクリプトを注入します。

> **安全ガード内蔵**: 同梱の `autoboot_guard.sh` はバッテリー残量が **5% 以上** の場合のみ OS を起動します。バッテリー完全放電（0%）時に無理に起動してブートループに陥る事故を防ぎます。

### 事前準備
- お手元の Pixel 7a の現在のビルド番号と完全に一致する **ストック `init_boot.img`**（必ず PC にバックアップを保管してください）
- Magisk アプリでパッチ済みの `magisk_patched_init_boot.img`

### 注入手順（端末上の Magisk `magiskboot` を利用）

1. パッチ済み `init_boot.img` と本ディレクトリの 2 ファイルを端末の `/data/local/tmp/autoboot/` へ転送します：
   ```bash
   adb shell mkdir -p /data/local/tmp/autoboot
   adb push magisk_patched_init_boot.img /data/local/tmp/autoboot/init_boot.img
   adb push autoboot.rc /data/local/tmp/autoboot/autoboot.rc
   adb push autoboot_guard.sh /data/local/tmp/autoboot/autoboot_guard.sh
   ```
2. 端末上で `magiskboot` を使って `overlay.d` を追加・再パックします：
   ```bash
   adb shell su -c '
     set -e
     cd /data/local/tmp/autoboot
     MAGISKBOOT=/data/adb/magisk/magiskboot
     $MAGISKBOOT unpack init_boot.img
     $MAGISKBOOT cpio ramdisk.cpio \
       "mkdir 0750 overlay.d" \
       "mkdir 0750 overlay.d/sbin" \
       "add 0750 overlay.d/autoboot.rc autoboot.rc" \
       "add 0750 overlay.d/sbin/autoboot_guard.sh autoboot_guard.sh"
     $MAGISKBOOT repack init_boot.img init_boot_autoboot.img
   '
   ```
3. 作成したイメージを PC へ取り出し、Fastboot でフラッシュします：
   ```bash
   adb pull /data/local/tmp/autoboot/init_boot_autoboot.img ./init_boot_autoboot.img
   adb reboot bootloader
   fastboot flash init_boot init_boot_autoboot.img
   fastboot reboot
   ```

### 万が一起動しなくなった場合の復旧手順

1. 電源ボタン＋音量下ボタンを長押しして Fastboot モードへ入ります。
2. 事前にバックアップしておいたストック `init_boot.img`（または元の Magisk パッチ済み `init_boot.img`）を書き戻します：
   ```bash
   fastboot flash init_boot stock_init_boot.img
   fastboot reboot
   ```
