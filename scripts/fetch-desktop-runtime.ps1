<#
Downloads the Windows desktop runtime files that are too big (or not source) for git, from this
repo's "desktop-runtime" release, and checks each file's SHA-256.

  CI:          ./scripts/fetch-desktop-runtime.ps1             (libmpv only)
  Local runs:  ./scripts/fetch-desktop-runtime.ps1 -LocalDev   (also the prebuilt player bridge and
               WebView2 loader, for PCs without Visual Studio C++ and the WebView2 SDK)
#>
param([switch]$LocalDev)

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$repo = if ($env:GITHUB_REPOSITORY) { $env:GITHUB_REPOSITORY } else { "ZEKEyo/NuvioSift" }
$base = "https://github.com/$repo/releases/download/desktop-runtime"
$native = Join-Path $PSScriptRoot "..\NuvioDesktop\composeApp\src\desktopMain\native\windows"

$files = @(
    @{ Name = "libmpv-2.dll"; Dir = "runtime"; Sha256 = "07c68bb211f23a218ded0a36eb12207dc3aeb44e5318ffca6ce9dcc7c3173906" }
)
if ($LocalDev) {
    $files += @{ Name = "WebView2Loader.dll"; Dir = "runtime"; Sha256 = "239a9d6614a6cfade62b47cdb0be36e3069eedc438c3e0647a9e7b7c84ef6ea0" }
    $files += @{ Name = "player_bridge.dll"; Dir = "prebuilt"; Sha256 = "c54929f5ed6d8984fedba88a416323cd3f45e1d7ad031bc235bca3d80c07990b" }
}

foreach ($file in $files) {
    $dir = Join-Path $native $file.Dir
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $target = Join-Path $dir $file.Name
    if ((Test-Path $target) -and ((Get-FileHash $target -Algorithm SHA256).Hash.ToLowerInvariant() -eq $file.Sha256)) {
        Write-Host "OK (already there): $($file.Name)"
        continue
    }
    $temp = "$target.part"
    Write-Host "Downloading $($file.Name)"
    Invoke-WebRequest -Uri "$base/$($file.Name)" -OutFile $temp -UseBasicParsing
    $actual = (Get-FileHash $temp -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $file.Sha256) {
        Remove-Item $temp -Force
        throw "SHA-256 mismatch for $($file.Name): expected $($file.Sha256), got $actual"
    }
    Move-Item -Force $temp $target
    Write-Host "OK: $($file.Name)"
}
