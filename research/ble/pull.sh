#!/usr/bin/env bash
# Pull the phone's Bluetooth HCI snoop log over wireless debugging, keep only
# the btsnoop files, and delete the full bug report (it holds far more
# personal data than Bluetooth). Output lands in data/ble/<stamp>/ in the repo,
# which is git-ignored.
#
#   research/ble/pull.sh 192.0.2.10:41234    # host:port from Wireless debugging
#   research/ble/pull.sh                     # find the phone over mDNS
#
# First time on this machine, pair once:
#   adb pair <ip>:<pairing-port> <six-digit code>
# (Wireless debugging -> Pair device with pairing code.)
set -euo pipefail
ADB=${ADB:-$(command -v adb || echo "$HOME/tools/platform-tools/adb")}
OUT_ROOT=$(cd "$(dirname "$0")/../.." && pwd)/data/ble
STAMP=$(date +%Y%m%d-%H%M%S)
OUT=$OUT_ROOT/$STAMP

target=${1:-}
if [ -z "$target" ]; then
    target=$("$ADB" mdns services | awk '/_adb-tls-connect/ {print $NF; exit}')
    [ -n "$target" ] || { echo "phone not found over mDNS; pass host:port from Wireless debugging" >&2; exit 1; }
fi
# An mDNS serial (adb-…._adb-tls-connect._tcp) is already connected by the adb server.
case "$target" in
    *._adb-tls-connect._tcp) ;;
    *) "$ADB" connect "$target" | grep -q "connected" || { echo "could not connect to $target (paired? wireless debugging on?)" >&2; exit 1; } ;;
esac
echo ">>> connected to $target"

mode=$("$ADB" -s "$target" shell getprop persist.bluetooth.btsnooplogmode | tr -d '\r')
echo ">>> snoop log mode: ${mode:-unset}"
[ "$mode" = "full" ] || echo "!!! mode is not 'full' — set Developer options > Bluetooth HCI snoop log > Enabled, toggle Bluetooth, redo the session" >&2

mkdir -p "$OUT"
chmod 700 "$OUT_ROOT" "$OUT"
echo ">>> taking bug report (takes 1-3 minutes)"
"$ADB" -s "$target" bugreport "$OUT/bugreport.zip" >/dev/null
names=$(unzip -Z1 "$OUT/bugreport.zip" | grep -E 'btsnoop_hci\.log(\.last)?$' || true)
[ -n "$names" ] || { echo "no btsnoop log in the bug report"; rm -f "$OUT/bugreport.zip"; exit 1; }
for n in $names; do unzip -qjo "$OUT/bugreport.zip" "$n" -d "$OUT"; done
rm -f "$OUT/bugreport.zip"
ls -la "$OUT"
echo ">>> decode: python3 $(dirname "$0")/btsnoop_att.py $OUT/btsnoop_hci.log --summary"

