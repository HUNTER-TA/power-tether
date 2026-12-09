#!/system/bin/sh
# PowerTether Offline-Charger Auto-Boot Guard
# Prevents 0% battery boot-loops by waiting until battery capacity >= MIN_CAPACITY before booting OS.

MIN_CAPACITY=5
CAP_FILE="/sys/class/power_supply/battery/capacity"

# Wait briefly for power_supply sysfs to initialize
sleep 2

while true; do
    if [ -r "$CAP_FILE" ]; then
        CAP=$(cat "$CAP_FILE" 2>/dev/null)
        if [ -n "$CAP" ] && [ "$CAP" -ge "$MIN_CAPACITY" ] 2>/dev/null; then
            setprop ro.bootmode "normal"
            setprop sys.powerctl "reboot"
            exit 0
        fi
    fi
    # Battery too low: stay safely in offline charging mode and re-check every 15 seconds
    sleep 15
done
