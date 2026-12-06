param([string]$Out, [string[]]$In, [double]$Scale = 0.33)
Add-Type -AssemblyName System.Drawing
$imgs = $In | ForEach-Object { [System.Drawing.Image]::FromFile($_) }
$w = [int]($imgs[0].Width * $Scale); $h = [int]($imgs[0].Height * $Scale)
$bmp = New-Object System.Drawing.Bitmap ($w * $imgs.Count + 10 * ($imgs.Count - 1)), $h
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.Clear([System.Drawing.Color]::Black)
$g.InterpolationMode = 'HighQualityBicubic'
for ($i = 0; $i -lt $imgs.Count; $i++) { $g.DrawImage($imgs[$i], ($w + 10) * $i, 0, $w, $h) }
$bmp.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose(); $imgs | ForEach-Object { $_.Dispose() }
$Out
