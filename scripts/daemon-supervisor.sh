#!/system/bin/sh
# Installed as a Magisk service.d hook by the privileged installer.
D=/data/adb/charge-control
umask 077
# flock is supplied by Magisk BusyBox; fail closed if unavailable.
BB=/data/adb/magisk/busybox
[ -x "$BB" ] || exit 1
exec 9>"$D/supervisor.lock" || exit 1
"$BB" flock -n 9 || exit 0
while [ -f "$D/supervisor.enabled" ]; do
  uid="$(cat "$D/app.uid")" || exit 1
  case "$uid" in ''|*[!0-9]*) exit 1;; esac
  "$D/chargecontrold" --app-uid "$uid" run 9>&-
  sleep 5
done
