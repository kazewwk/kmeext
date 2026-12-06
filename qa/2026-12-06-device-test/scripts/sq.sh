DB=/data/adb/lspd/modules_config.db
sqlite3 $DB ".tables" 2>&1
sqlite3 $DB ".schema" 2>&1 | grep -i "create table" | cut -c1-220
