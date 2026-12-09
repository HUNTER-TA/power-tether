#!/usr/bin/env bash
set -euo pipefail

# Enables auto-boot on USB charge via Fastboot (Recommended first method for Pixel 7a).

echo "==> Checking connected ADB device..."
adb get-state

echo "==> Rebooting device into bootloader..."
adb reboot bootloader

echo "==> Waiting for fastboot device..."
for i in $(seq 1 30); do
    if fastboot devices | grep -q "fastboot"; then
        break
    fi
    sleep 1
done

fastboot devices

echo "==> Disabling off-mode-charge (enabling auto-boot on USB power)..."
if fastboot oem off-mode-charge 0; then
    echo "==> SUCCESS: off-mode-charge disabled. Rebooting device..."
    fastboot reboot
else
    echo "==> FAILED: This bootloader build rejected 'fastboot oem off-mode-charge 0'." >&2
    echo "    See scripts/setup-autoboot/README.md for the Pixel 7a init_boot.img overlay.d fallback." >&2
    fastboot reboot || true
    exit 1
fi
