for p in com.tencent.mobileqq com.tencent.mm; do
  echo "== $p"
  ls -la /data/data/$p/cache/velum/ 2>&1 | head -12
  ls -la /data/data/$p/files/.velum 2>&1 | head -3
  for f in /data/data/$p/cache/velum/boot /data/data/$p/cache/velum/state* ; do [ -f "$f" ] && { echo "-- $f"; cat "$f"; echo; }; done
done
