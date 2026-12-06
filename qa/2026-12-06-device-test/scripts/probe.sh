echo "== users"; pm list users
echo "== pkgs"; pm list packages --user 0 | grep -iE 'lsposed|vector|velum|xposed|kernelsu|ksu|lspd|magisk|apatch'
echo "== modules"
for m in /data/adb/modules/*; do
  echo "-- $m"
  grep -E '^(id|name|version|versionCode)=' "$m/module.prop"
  [ -f "$m/disable" ] && echo "(disabled)"
done
echo "== ksud"; ksud -V 2>/dev/null; cat /proc/version
echo "== lspd"; ls /data/adb/lspd 2>/dev/null; ls /data/adb/lspd/config 2>/dev/null
echo "== qq/wx users"; pm list packages --user 11 2>/dev/null | grep -E 'tencent.(mobileqq|mm)$'
echo "== dark"; cmd uimode night
echo "== screen"; wm size; wm density
