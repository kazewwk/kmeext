param([string]$PlanFile)
# Plan lines: src|dst|rects   rects = "x,y,w,h;x,y,w,h" in source pixels, empty = no mosaic
Add-Type -AssemblyName System.Drawing
$jpeg = [System.Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object { $_.MimeType -eq 'image/jpeg' }
$ep = New-Object System.Drawing.Imaging.EncoderParameters 1
$ep.Param[0] = New-Object System.Drawing.Imaging.EncoderParameter ([System.Drawing.Imaging.Encoder]::Quality), 80L
$block = 24
foreach ($line in Get-Content $PlanFile) {
    if (-not $line.Trim()) { continue }
    $src, $dst, $rects = $line.Split('|')
    $img = [System.Drawing.Bitmap]::FromFile($src)
    $work = New-Object System.Drawing.Bitmap $img.Width, $img.Height
    $g = [System.Drawing.Graphics]::FromImage($work)
    $g.DrawImage($img, 0, 0, $img.Width, $img.Height)
    if ($rects) {
        foreach ($r in $rects.Split(';')) {
            $x, $y, $w, $h = $r.Split(',') | ForEach-Object { [int]$_ }
            $w = [Math]::Min($w, $img.Width - $x); $h = [Math]::Min($h, $img.Height - $y)
            if ($w -le 0 -or $h -le 0) { continue }
            $sw = [Math]::Max(1, [int][Math]::Ceiling($w / $block)); $sh = [Math]::Max(1, [int][Math]::Ceiling($h / $block))
            $small = New-Object System.Drawing.Bitmap $sw, $sh
            $gs = [System.Drawing.Graphics]::FromImage($small)
            $gs.InterpolationMode = 'HighQualityBilinear'
            $gs.DrawImage($img, (New-Object System.Drawing.Rectangle 0, 0, $sw, $sh), (New-Object System.Drawing.Rectangle $x, $y, $w, $h), 'Pixel')
            $gs.Dispose()
            $g.InterpolationMode = 'NearestNeighbor'; $g.PixelOffsetMode = 'Half'
            $g.DrawImage($small, (New-Object System.Drawing.Rectangle $x, $y, $w, $h), 0, 0, $sw, $sh, 'Pixel')
            $small.Dispose()
        }
    }
    $g.Dispose()
    $tw = 720; $th = [int]($img.Height * $tw / $img.Width)
    $out = New-Object System.Drawing.Bitmap $tw, $th
    $go = [System.Drawing.Graphics]::FromImage($out)
    $go.InterpolationMode = 'HighQualityBicubic'
    $go.DrawImage($work, 0, 0, $tw, $th)
    $go.Dispose()
    $out.Save($dst, $jpeg, $ep)
    $out.Dispose(); $work.Dispose(); $img.Dispose()
}
