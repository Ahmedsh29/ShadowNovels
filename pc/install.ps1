# ShadowNovels PC companion installer (Windows, per-user).
# Copies pc/ to %LOCALAPPDATA%\ShadowNovels, adds a Start-menu shortcut
# and a `shadownovels-pc` command. No autostart.
# Remove everything later with uninstall.ps1.
$ErrorActionPreference = "Stop"

$Src = Split-Path -Parent $MyInvocation.MyCommand.Path
$AppDir = Join-Path $env:LOCALAPPDATA "ShadowNovels"
$BinDir = Join-Path $env:LOCALAPPDATA "Programs\ShadowNovels"
$LibDir = Join-Path $HOME "Books\Novels"

$python = Get-Command python3 -ErrorAction SilentlyContinue
if (-not $python) { $python = Get-Command py -ErrorAction SilentlyContinue }
if (-not $python) {
    Write-Error "Python 3.9+ not found. Install it from https://www.python.org/downloads/ and re-run."
    exit 1
}
$pythonExe = $python.Source
$pythonArgs = if ($python.Name -like "py*") { @("-3") } else { @() }

New-Item -ItemType Directory -Force -Path $AppDir, $BinDir, $LibDir | Out-Null
Copy-Item -Path (Join-Path $Src "*") -Destination $AppDir -Recurse -Force
Get-ChildItem -Path $AppDir -Recurse -Directory -Filter "__pycache__" | Remove-Item -Recurse -Force

# Command shim: %LOCALAPPDATA%\Programs\ShadowNovels\shadownovels-pc.cmd
$shim = Join-Path $BinDir "shadownovels-pc.cmd"
$argLine = ($pythonArgs -join " ")
@"
@echo off
if "%PORT%"=="" set "PORT=8765"
"$pythonExe" $argLine "%LOCALAPPDATA%\ShadowNovels\shadownovels.py" --library "%USERPROFILE%\Books\Novels" --port %PORT% %*
"@ | Set-Content -Path $shim -Encoding ASCII

# Add BinDir to the user PATH if missing.
$userPath = [Environment]::GetEnvironmentVariable("PATH", "User")
if (($userPath -split ";") -notcontains $BinDir) {
    [Environment]::SetEnvironmentVariable("PATH", "$userPath;$BinDir", "User")
    Write-Host "Added $BinDir to your user PATH (reopen the terminal to use it)."
}

# Start-menu shortcut ("ShadowNovels Reader").
$programs = [Environment]::GetFolderPath("Programs")
$shortcutPath = Join-Path $programs "ShadowNovels Reader.lnk"
$shell = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut($shortcutPath)
$shortcut.TargetPath = Join-Path $env:SystemRoot "System32\cmd.exe"
$shortcut.Arguments = "/k title ShadowNovels Reader && `"$shim`""
$shortcut.WorkingDirectory = $AppDir
$shortcut.Save()

Write-Host ""
Write-Host "Installed ShadowNovels PC companion:"
Write-Host "  app:      $AppDir"
Write-Host "  command:  shadownovels-pc (in $BinDir)"
Write-Host "  library:  $LibDir (default; override with --library)"
Write-Host ""
Write-Host "Run it:  shadownovels-pc"
Write-Host "Then open http://127.0.0.1:8765 in your browser."
Write-Host "From the Start menu: search 'ShadowNovels Reader'."
Write-Host "No autostart was configured. To remove everything, run uninstall.ps1 in $AppDir."
