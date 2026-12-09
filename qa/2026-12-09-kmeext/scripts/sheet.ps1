param([string[]]$Files, [string]$Out, [int]$Cols = 8, [int]$TW = 160)
Add-Type -AssemblyName System.Drawing
$TH = [int]($TW * 2772 / 1280)
$rows = [Math]::Ceiling($Files.Count / $Cols)
$sheet = New-Object System.Drawing.Bitmap ($Cols * $TW), ($rows * ($TH + 18))
$g = [System.Drawing.Graphics]::FromImage($sheet)
$g.Clear([System.Drawing.Color]::DimGray)
$g.InterpolationMode = 'HighQualityBilinear'
$font = New-Object System.Drawing.Font 'Consolas', 9
for ($i = 0; $i -lt $Files.Count; $i++) {
    $x = ($i % $Cols) * $TW; $y = [Math]::Floor($i / $Cols) * ($TH + 18)
    $img = [System.Drawing.Image]::FromFile($Files[$i])
    $g.DrawImage($img, $x, $y + 18, $TW - 2, $TH)
    $img.Dispose()
    $name = [IO.Path]::GetFileNameWithoutExtension($Files[$i])
    $g.DrawString($name, $font, [System.Drawing.Brushes]::Yellow, $x + 1, $y + 2)
}
$sheet.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $sheet.Dispose()
