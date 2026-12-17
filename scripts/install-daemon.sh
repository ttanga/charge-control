#!/system/bin/sh
# Root-only installer backend. Caller must stage trusted APK assets in a root-private directory.
set -eux
umask 077
D=/data/adb/charge-control
HOOK=/data/adb/service.d/charge-control.sh
BB=/data/adb/magisk/busybox
S="${1:?root-private staging directory}"
UID_APP="${2:?application UID}"
HASH="${3:?expected SHA256}"
START=50
STOP=60
ENABLED=false
[ "$(id -u)" = 0 ]
case "$UID_APP" in ''|*[!0-9]*) exit 1;; esac
[ "$UID_APP" -ge 10000 ]
case "$START:$STOP" in *[!0-9:]*) exit 1;; esac
[ "$START" -ge 10 ] && [ "$STOP" -le 95 ] && [ "$START" -lt "$STOP" ] || exit 1
case "$ENABLED" in true|false) ;; *) exit 1;; esac
[ -x "$BB" ]
[ "$("$BB" stat -c %u:%a "$S")" = 0:700 ]
[ "$("$BB" sha256sum "$S/chargecontrold" | cut -d ' ' -f1)" = "$HASH" ]
chmod 700 "$S/chargecontrold"
"$S/chargecontrold" probe
mkdir -p "$D" /data/adb/service.d
chmod 700 "$D"
# BusyBox ash keeps explicitly opened descriptors available to flock.
# Never pass the installation lock to the long-lived supervisor.
if [ "${CC_INSTALL_LOCKED:-0}" != 1 ]; then
 export CC_INSTALL_LOCKED=1
 exec "$BB" ash -c 'exec 9>"$1/install.lock"; shift; /data/adb/magisk/busybox flock -n 9 || { echo "Installer lock busy" >&2; exit 1; }; exec /data/adb/magisk/busybox ash "$@"' ash "$D" "$0" "$@"
fi
# Stop only the known executable, not an arbitrary PID.
stop_service(){
 rm -f "$D/supervisor.enabled"
 if [ -x "$D/chargecontrold" ]; then
   set +x
   for p in /proc/[0-9]*/exe; do
     [ "$(readlink "$p" 2>/dev/null || true)" = "$D/chargecontrold" ] || continue
     n="${p#/proc/}"; kill "${n%/exe}" 2>/dev/null || true
   done
   set -x
 fi
 # BusyBox flock does not support -w; bounded nonblocking retries.
 n=0
 until "$BB" flock -n "$D/supervisor.lock" /system/bin/true; do
   n=$((n+1))
   if [ "$n" -ge 20 ]; then echo "Supervisor lock timeout" >&2; return 1; fi
   sleep 1
 done
}
stop_service
B="$(mktemp -d "$D/rollback.XXXXXX")"
for f in chargecontrold app.uid config.json; do [ ! -f "$D/$f" ] || cp -p "$D/$f" "$B/$f"; done
[ ! -f "$HOOK" ] || cp -p "$HOOK" "$B/hook"
rollback(){
 trap - EXIT
 stop_service || true
 for f in chargecontrold app.uid config.json; do
   if [ -f "$B/$f" ]; then cp -p "$B/$f" "$D/$f"; else rm -f "$D/$f"; fi
 done
 if [ -f "$B/hook" ]; then
   cp -p "$B/hook" "$HOOK"
   if [ -x "$D/chargecontrold" ]; then touch "$D/supervisor.enabled"; fi
   "$BB" nohup "$HOOK" 9>&- </dev/null >>"$D/supervisor.log" 2>&1 &
 else rm -f "$HOOK"; fi
 echo "Installation failed; rollback attempted" >&2
 exit 1
}
trap rollback EXIT
cp "$S/chargecontrold" "$D/chargecontrold.new"
chmod 700 "$D/chargecontrold.new"
mv -f "$D/chargecontrold.new" "$D/chargecontrold"
printf '%s\n' "$UID_APP" > "$D/app.uid"
if [ ! -f "$D/config.json" ]; then
 printf '{"enabled":%s,"start":%s,"stop":%s}\n' "$ENABLED" "$START" "$STOP" > "$D/config.json.new"
 mv "$D/config.json.new" "$D/config.json"
fi
cp "$S/supervisor.sh" "$HOOK.new"
chmod 700 "$HOOK.new"
mv -f "$HOOK.new" "$HOOK"
touch "$D/supervisor.enabled"
"$BB" nohup "$HOOK" 9>&- </dev/null >>"$D/supervisor.log" 2>&1 &
i=0
while [ "$i" -lt 15 ]; do
 if "$D/chargecontrold" live-version 2>/dev/null | grep -q "\"build_id\":\"$HASH\""; then
   trap - EXIT
   rm -rf "$B"
   echo "Installed $HASH"
   exit 0
 fi
 i=$((i+1)); sleep 1
done
exit 1
