# Check the actual executable resources, including high-DPI shell sizes.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class LiveWatcherIconTest
{
    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    public static extern uint PrivateExtractIcons(string file, int index, int width, int height,
        out IntPtr icon, out uint resource, uint count, uint flags);
    [DllImport("user32.dll")]
    public static extern bool DestroyIcon(IntPtr icon);
}
"@

$exe = (Resolve-Path "$PSScriptRoot/../dist/release/LiveWatcher.exe").Path
foreach ($size in 16,20,24,28,30,32,36,40,44,48,56,60,64,72,80,96,128,256) {
    $handle = [IntPtr]::Zero
    $id = [uint32]0
    $result = [LiveWatcherIconTest]::PrivateExtractIcons($exe, 0, $size, $size, [ref]$handle, [ref]$id, 1, 0)
    if ($result -ne 1 -or $handle -eq 0) { throw "Cannot load $size px icon" }
    $bitmap = $null
    try {
        $bitmap = [Drawing.Icon]::FromHandle($handle).ToBitmap()
        if ($bitmap.Width -ne $size -or $bitmap.Height -ne $size) { throw "Unexpected size for $size px" }
        foreach ($edge in 0,($size - 1)) {
            if ($bitmap.GetPixel($edge, $size/2).A -lt 128 -or $bitmap.GetPixel($size/2, $edge).A -lt 128) {
                throw "Unexpected transparent padding at $size px"
            }
        }
        if ($bitmap.GetPixel(0, 0).A -gt 128) { throw "Missing rounded corner at $size px" }
    }
    finally {
        if ($bitmap) { $bitmap.Dispose() }
        [void][LiveWatcherIconTest]::DestroyIcon($handle)
    }
}
Write-Output 'Shell icon checks passed.'
