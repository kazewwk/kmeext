H=${HMA_DIR:?set HMA_DIR=/data/misc/hide_my_applist_<id>}
echo "== velum ctx in HMA config"; grep -o '.\{200\}velum.\{120\}' $H/config.json
echo "== velum in preset cache"; grep -o '.\{60\}velum.\{60\}' $H/preset_cache_v2.json | head -3
echo "== filter_count velum"; grep -o '.\{80\}velum.\{40\}' $H/filter_count.json | head -3
for p in com.tencent.mobileqq com.tencent.mm; do
  echo "== $p QUERY_ALL_PACKAGES"; dumpsys package $p | grep -m2 QUERY_ALL_PACKAGES
done
