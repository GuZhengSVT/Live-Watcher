param([switch]$PackageOnly)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$tools = Join-Path $root '.winbuild'
if (Test-Path "$tools/sdk/dotnet.exe") {
    $env:DOTNET_ROOT = "$tools/sdk"
    $env:Path = "$tools/sdk;$env:Path"
}
if (Test-Path "$tools/nsis/Bin/makensis.exe") {
    $env:Path = "$tools/nsis/Bin;$env:Path"
}
if (Test-Path "$HOME/.cargo/bin/cargo.exe") {
    $env:Path = "$HOME/.cargo/bin;$env:Path"
}
if (Test-Path "$tools/LLVM") {
    $llvm = Get-ChildItem "$tools/LLVM/*/bin/clang.exe" | Select-Object -First 1
    if ($llvm) { $env:Path = "$($llvm.DirectoryName);$env:Path" }
}
$publish = Join-Path $PSScriptRoot 'dist\release'
$version = ([xml](Get-Content "$PSScriptRoot/LiveWatcher.csproj" -Raw)).Project.PropertyGroup.Version
Push-Location $root
try {
    if (-not $PackageOnly) {
        $env:CC_x86_64_pc_windows_gnullvm = (Get-Command clang.exe).Source
        $env:AR_x86_64_pc_windows_gnullvm = (Get-Command llvm-ar.exe).Source
        $env:CARGO_TARGET_X86_64_PC_WINDOWS_GNULLVM_LINKER = (Get-Command clang.exe).Source
        # GNU-host build scripts need GCC even when the target DLL uses LLVM-MinGW.
        $gcc = "$(rustc --print sysroot)/lib/rustlib/x86_64-pc-windows-gnu/bin/self-contained/x86_64-w64-mingw32-gcc.exe"
        if (Test-Path -LiteralPath $gcc) {
            $env:CARGO_TARGET_X86_64_PC_WINDOWS_GNU_LINKER = (Get-Item -LiteralPath $gcc).FullName
        }
        cargo build --locked --release -p livewatcher-windows --target x86_64-pc-windows-gnullvm
        if ($LASTEXITCODE) { throw 'Rust build failed' }
        if (Test-Path -LiteralPath $publish) {
            $resolved = (Resolve-Path -LiteralPath $publish).Path
            if ($resolved -ne "$PSScriptRoot\dist\release" -or (Get-Item $resolved).LinkType) { throw 'Unexpected output path' }
            Remove-Item -LiteralPath $resolved -Recurse -Force
        }
        dotnet publish windows/LiveWatcher.csproj -c Release -o $publish
        if ($LASTEXITCODE) { throw 'WinUI publish failed' }
    }
    foreach ($name in 'LiveWatcher.exe','LiveWatcher.pri','livewatcher_windows.dll','coreclr.dll','Microsoft.UI.Xaml.dll') {
        if (-not (Test-Path -LiteralPath "$publish\$name")) { throw "Missing $name" }
    }
    # Remove only files owned by this installer. User configuration is outside the install directory.
    $lines = foreach ($file in Get-ChildItem $publish -Recurse -File -Exclude *.pdb) {
        'Delete "$INSTDIR\' + $file.FullName.Substring($publish.Length + 1) + '"'
    }
    $lines += foreach ($dir in Get-ChildItem $publish -Recurse -Directory | Sort-Object FullName -Descending) {
        'RMDir "$INSTDIR\' + $dir.FullName.Substring($publish.Length + 1) + '"'
    }
    $lines | Set-Content "$PSScriptRoot/dist/uninstall-files.nsh" -Encoding utf8
    makensis.exe /V2 /INPUTCHARSET UTF8 "/DVERSION=$version" windows\packaging\installer.nsi
    if ($LASTEXITCODE) { throw 'NSIS failed' }
    Get-FileHash "$PSScriptRoot/dist/Live-Watcher-$version-Windows-x64-Setup.exe"
}
finally { Pop-Location }
