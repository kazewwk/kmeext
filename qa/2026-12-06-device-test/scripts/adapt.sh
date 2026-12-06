for p in com.tencent.mobileqq com.tencent.mm; do
  f=/data/data/$p/files/.velum/adaptation.json
  echo "== $p"
  head -c 700 "$f"; echo
  echo "-- missing/ambiguous/failed mentions:"
  grep -o -E '"(missing|ambiguous|failed|error)[^]]{0,400}' "$f" | head -5
  echo "-- count of resolved descriptors:"; grep -o '"descriptor"' "$f" | wc -l
done
