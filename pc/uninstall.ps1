# Remove the per-user ShadowNovels installation made by install.ps1.
$ErrorActionPreference = "Stop"
$AppDir = Join-Path $env:LOCALAPPDATA "ShadowNovels"
$BinDir = Join-Path $env:LOCALAPPDATA "Programs\ShadowNovels"
Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $AppDir, $BinDir
$shortcutPath = Join-Path ([Environment]::GetFolderPath("Programs")) "ShadowNovels Reader.lnk"
Remove-Item -Force -ErrorAction SilentlyContinue $shortcutPath
$userPath = [Environment]::GetEnvironmentVariable("PATH", "User")
$kept = ($userPath -split ";") | Where-Object { $_ -and $_ -ne $BinDir }
[Environment]::SetEnvironmentVariable("PATH", ($kept -join ";"), "User")
Write-Host "Removed ShadowNovels PC companion. Your library (Books\Novels) was left untouched."
