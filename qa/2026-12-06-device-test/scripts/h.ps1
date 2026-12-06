# Velum 真机测试辅助函数（PowerShell）。用法：. .\h.ps1
# 先设置设备序列号与输出目录：
#   $env:ANDROID_SERIAL = '<adb devices 里的序列号>'
#   $env:VELUM_TEST_DIR = 'D:\velum-test'   # 截图写到 $VELUM_TEST_DIR\screenshots
$global:D  = $env:ANDROID_SERIAL
$global:W  = if ($env:VELUM_TEST_DIR) { $env:VELUM_TEST_DIR } else { Join-Path $PWD 'velum-test' }
$global:SP = $PSScriptRoot
New-Item -ItemType Directory -Force "$W\screenshots" | Out-Null

# 截图：screencap 到 /sdcard 再 pull（这台机器 uiautomator dump 会失败，导航全靠截图坐标）
function Save-Shot([string]$name) {
  adb -s $D shell screencap -p /sdcard/_vt.png | Out-Null
  adb -s $D pull /sdcard/_vt.png "$W\screenshots\$name.png" | Out-Null
  "$W\screenshots\$name.png"
}
function Tap([int]$x, [int]$y) { adb -s $D shell input tap $x $y }
# 注意：Vector CLI 在同一个 su 会话里只有第一条命令有效，每条命令单独 su
function Su([string]$cmd) { adb -s $D shell su -c "$cmd" }
function Start-App([string]$pkg) { adb -s $D shell monkey -p $pkg -c android.intent.category.LAUNCHER 1 | Out-Null }
function Stop-App([string]$pkg) { adb -s $D shell am force-stop $pkg }
function Top-Activity { adb -s $D shell "dumpsys activity activities | grep -E 'topResumedActivity|ResumedActivity' | head -2" }
# 统计宿主 View 树里的 Velum 视图（OverlayLayer 等）
function Count-VelumViews { adb -s $D shell "dumpsys activity top | grep -c 'io.github.kazewwk.velum'" }
