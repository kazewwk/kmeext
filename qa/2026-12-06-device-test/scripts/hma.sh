H=${HMA_DIR:?set HMA_DIR=/data/misc/hide_my_applist_<id>}
ls -la $H
f=$H/config.json
[ -f "$f" ] || exit 0
echo "== size $(wc -c < $f)"
for p in com.tencent.mobileqq com.tencent.mm; do
  echo "== $p"
  grep -o "\"$p\":{[^}]*}" "$f" | head -c 800; echo
done
echo "== velum mentioned?"; grep -c velum "$f"
