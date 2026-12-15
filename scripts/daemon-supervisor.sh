#!/system/bin/sh
# Installed as a Magisk service.d hook by the privileged installer.
D=/data/adb/charge-control
umask 077
# flock is supplied by Magisk BusyBox; fail closed if unavailable.
BB=/data/adb/magisk/busybox
[ -x "$BB" ] || exit 1
if [ "${CC_SUPERVISOR_LOCKED:-0}" != 1 ]; then
  export CC_SUPERVISOR_LOCKED=1
  exec "$BB" flock -n "$D/supervisor.lock" /system/bin/sh "$0" "$@"
fi
while [ -f "$D/supervisor.enabled" ]; do
  uid="$(cat "$D/app.uid")" || exit 1
  case "$uid" in ''|*[!0-9]*) exit 1;; esac
  "$D/chargecontrold" --app-uid "$uid" run
  sleep 5
done
