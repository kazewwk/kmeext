# Builds the redaction plan for all screenshots.
$W = 'C:\Users\Claude\AppData\Local\Claude-Data\claude_pzs8sxrjxfjjc\scratch-workspaces\5cee7c64-ff1c-463b-8889-53686b6c9a1c\66830f3c-1d7e-4919-9b36-bffb87963f81\scratch-2026-12-06-55faba\velum-test'
$Q = "$W\src\qa"
$FULL = '0,100,1280,2672'
$NICK = '0,100,900,420'
$BUBBLE = '200,2100,220,260'
$NOTIF = '0,100,1280,350'
$CARD = '0,380,1280,1080'
$CONTACTS = '0,100,300,400;0,1150,1280,1622'
$SETAV = '950,550,330,400'
$EMPTY = "$NICK;$BUBBLE"
$hostRe = '(^|_)(qq|wx)_|baseline|first_launch'
$mgrRe = 'studio|settings|manager|mgr|themes?_|import|menu|parts|topbar_reset|transparency_off$|quality_low$|^97_glass_off|input_on|input_off|input_reset|verbose_on|verbose_off|switch|compat|_detail|after_use|home_after|home_scrolled|push|color_picker|logs|clear_confirm|cleanup_|bases|home_query|resume|miku_apply|miku_used|topbar_glass_off'
$override = @{
    '137_import_t5' = $NOTIF; '10_studio' = $NOTIF; 'r93_settings_bottom' = $FULL
}
$k = @{}
foreach ($n in 'k01','k02','k03','k04','k05','k06','k07','k08','k09','k16','k32','k34','k35','k36','k37','k38','k39','k40','k41','k42','k44','k64','k68','k69','k70','k71','k72','k74','k75','k77','k78') { $k[$n] = '' }
foreach ($n in 'k11','k12','k13','k14','k15','k17','k18','k19','k20','k21','k31','k33','k43','k50','k63','k79','k80') { $k[$n] = $EMPTY }
$k['k10'] = "$EMPTY;$NOTIF"
foreach ($n in 'k22','k23','k26','k28','k29','k51','k59','k60','k61','k62','k65','k81','k84') { $k[$n] = $CONTACTS }
foreach ($n in 'k24','k25','k27','k52','k57','k58','k82','k83') { $k[$n] = $CARD }
foreach ($n in 'k30','k66','k45','k46','k47','k48','k49','k53','k54','k55','k56','k86','k85','k88') { $k[$n] = $FULL }
$k['k28'] = '0,100,300,400;0,600,1280,2172'; $k['k29'] = $k['k28']
foreach ($n in 'k67','k73','k76') { $k[$n] = $SETAV }
$k['k87'] = "$SETAV;$NOTIF"

$lines = @()
foreach ($f in Get-ChildItem "$W\screenshots\*.png" | Where-Object { $_.Name -notmatch '^_' }) {
    $b = $f.BaseName
    $dir = if ($b -match '^r\d') { "$Q\2026-12-07-retest\screenshots" } else { "$Q\2026-12-06-device-test\screenshots" }
    if ($override.ContainsKey($b)) { $r = $override[$b] }
    elseif ($b -match 'studio') { $r = '' }
    elseif ($b -match $hostRe) { $r = $FULL }
    elseif ($b -match $mgrRe) { $r = '' }
    else { $r = $FULL }
    $lines += "$($f.FullName)|$dir\$b.jpg|$r"
}
foreach ($f in Get-ChildItem "$W\screenshots\k\k*.png") {
    $id = $f.BaseName.Substring(0, 3)
    if (-not $k.ContainsKey($id)) { throw "unclassified $($f.Name)" }
    $lines += "$($f.FullName)|$Q\2026-12-09-kmeext\screenshots\$($f.BaseName).jpg|$($k[$id])"
}
foreach ($d in '2026-12-06-device-test','2026-12-07-retest','2026-12-09-kmeext') { New-Item -ItemType Directory -Force "$Q\$d\screenshots" | Out-Null }
$lines | Set-Content -Encoding utf8 "$PSScriptRoot\plan.txt"
"lines: $($lines.Count)"
$lines | ForEach-Object { $p = $_.Split('|'); '{0} -> {1}' -f [IO.Path]::GetFileNameWithoutExtension($p[0]), $(if ($p[2] -eq $FULL) { 'FULL' } elseif ($p[2]) { 'REGION' } else { 'none' }) } | Group-Object { $_.Split(' ')[-1] } | ForEach-Object { '{0}: {1}' -f $_.Name, $_.Count }



