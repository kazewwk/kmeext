$global:D = '<adb-serial>'
$global:W = 'C:\Users\Claude\AppData\Local\Claude-Data\claude_pzs8sxrjxfjjc\scratch-workspaces\5cee7c64-ff1c-463b-8889-53686b6c9a1c\66830f3c-1d7e-4919-9b36-bffb87963f81\scratch-2026-12-06-55faba\velum-test'
$global:SP = 'C:\Users\Claude\AppData\Local\Temp\claude\s\080304528467\scratchpad'
$global:K = "$W\screenshots\k"

function Save-Shot([string]$name) {
  adb -s $D shell screencap -p /sdcard/_vt.png | Out-Null
  adb -s $D pull /sdcard/_vt.png "$K\$name.png" 2>&1 | Out-Null
  "$K\$name.png"
}
# Montage of shots in $K by name, scaled
function M([string]$out, [string[]]$names, [double]$scale = 0.33) {
  & "$SP\montage.ps1" -Out "$K\_$out.png" -In ($names | ForEach-Object { "$K\$_.png" }) -Scale $scale | Out-Null
  "$K\_$out.png"
}
function Tap([int]$x, [int]$y) { adb -s $D shell input tap $x $y }
function Swipe([int]$x1, [int]$y1, [int]$x2, [int]$y2, [int]$ms = 400) { adb -s $D shell input swipe $x1 $y1 $x2 $y2 $ms }
function Back { adb -s $D shell input keyevent 4 }
function Su([string]$cmd) { adb -s $D shell su -c "$cmd" }
function Start-App([string]$pkg) { adb -s $D shell monkey -p $pkg -c android.intent.category.LAUNCHER 1 2>&1 | Out-Null }
function Stop-App([string]$pkg) { adb -s $D shell am force-stop $pkg }
