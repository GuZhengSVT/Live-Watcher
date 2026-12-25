# Compile the original macOS icon to native Windows shell sizes without the
# platform-specific transparent margin. Re-run when the source icon changes.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$root = Split-Path $PSScriptRoot
$source = [Drawing.Bitmap]::new("$root\..\macos\App\Assets.xcassets\AppIcon.appiconset\icon-1024.png")
$edge = 0
while ($source.GetPixel($edge, $source.Height/2).A -lt 128) { $edge++ }
$bounds = [Drawing.Rectangle]::new($edge, $edge, $source.Width-2*$edge, $source.Height-2*$edge)
$sizes = 16,20,24,28,30,32,36,40,44,48,56,60,64,72,80,96,128,256
$frames = [IO.MemoryStream]::new()
$ico = [IO.BinaryWriter]::new([IO.File]::Create("$root\LiveWatcher.ico"))
try {
    $ico.Write([uint16]0)
    $ico.Write([uint16]1)
    $ico.Write([uint16]$sizes.Count)
    foreach ($size in $sizes) {
        $image = [Drawing.Bitmap]::new($size, $size)
        $g = [Drawing.Graphics]::FromImage($image)
        $g.InterpolationMode = 'HighQualityBicubic'
        $g.PixelOffsetMode = 'Half'
        $g.DrawImage($source, [Drawing.Rectangle]::new(0,0,$size,$size), $bounds, [Drawing.GraphicsUnit]::Pixel)
        $g.Dispose()
        $offset = $frames.Position
        $image.Save($frames, [Drawing.Imaging.ImageFormat]::Png)
        if ($size -eq 64) {
            $image.Save("$root\brand.png", [Drawing.Imaging.ImageFormat]::Png)
        }
        $image.Dispose()
        $ico.Write([byte]($size % 256))
        $ico.Write([byte]($size % 256))
        $ico.Write([uint16]0)
        $ico.Write([uint16]1)
        $ico.Write([uint16]32)
        $ico.Write([uint32]($frames.Position-$offset))
        $ico.Write([uint32](6 + 16*$sizes.Count + $offset))
    }
    $ico.Write($frames.ToArray())
}
finally { $ico.Dispose(); $frames.Dispose(); $source.Dispose() }
