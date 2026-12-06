echo "== remote files"; find /data/adb/lspd/modules -path '*velum*' 2>/dev/null | head -20
ls -laR /data/adb/lspd/modules 2>/dev/null | grep -B2 -A6 velum | head -40
echo "== sqlite"; which sqlite3 2>/dev/null
DB=/data/adb/lspd/modules_config.db
if command -v sqlite3 >/dev/null; then
  sqlite3 $DB ".tables"
  sqlite3 $DB "select * from configs where module_pkg_name like '%velum%' limit 20;" 2>&1 | cut -c1-300
fi
