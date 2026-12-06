cd /data/adb/lspd/log
M=$(ls -t modules_*.log | head -1)
V=$(ls -t verbose_*.log | head -1)
QQPID=$(pidof com.tencent.mobileqq)
echo "== QQ main pid: $QQPID ; mm: $(pidof com.tencent.mm)"
echo "== modules log lines for QQ main pid"
grep -E "[: ]$QQPID: " "$M" | grep -v VectorModuleManager | tail -40
echo "== modules log: non-loader lines (last 40)"
grep -v -E "VectorModuleManager|VectorModuleAppService" "$M" | tail -40
echo "== verbose: Velum/exception lines for QQ pid"
grep -E "[: ]$QQPID: " "$V" | grep -i -E "velum|exception|error|fatal|throw" | tail -30
