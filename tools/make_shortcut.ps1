# Creates or repairs the "MusicHub" shortcut that opens app\MusicHub.exe with the MusicHub icon.
#
# The icon is copied to %APPDATA%\MusicHub so shortcuts keep their icon even if you
# move the project folder or the shortcut itself.
#
#   powershell -ExecutionPolicy Bypass -File tools\make_shortcut.ps1          # create / repair
#   powershell -ExecutionPolicy Bypass -File tools\make_shortcut.ps1 -Desktop # also put one on the desktop
param([switch]$Desktop, [switch]$Quiet)

$root    = Split-Path -Parent $PSScriptRoot
$exe     = Join-Path $root "app\MusicHub.exe"
$appDir  = Join-Path $env:APPDATA "MusicHub"
$icon    = Join-Path $appDir "musichub.ico"
New-Item -ItemType Directory -Force $appDir | Out-Null
$src = Join-Path $root "desktop\assets\app.ico"
if (Test-Path $src) { Copy-Item $src $icon -Force }
$iconLoc = if (Test-Path $icon) { "$icon,0" } else { "$exe,0" }   # the exe carries the icon too

$shell   = New-Object -ComObject WScript.Shell
$deskDir = [Environment]::GetFolderPath("Desktop")

function Set-Shortcut($path) {
    $lnk = $shell.CreateShortcut($path)
    $lnk.TargetPath       = $exe
    $lnk.WorkingDirectory = Split-Path -Parent $exe
    $lnk.IconLocation     = $iconLoc
    $lnk.Description      = "MusicHub - search, download and play music"
    $lnk.WindowStyle      = 1
    $lnk.Save()
    if (-not $Quiet) { Write-Output "Updated $path" }
}

# Repair every existing MusicHub shortcut in the usual places (wherever you moved it)
$places = @($root, $deskDir,
            (Join-Path $env:APPDATA "Microsoft\Windows\Start Menu\Programs"),
            (Join-Path $env:APPDATA "Microsoft\Internet Explorer\Quick Launch\User Pinned\TaskBar"))
$found = @()
foreach ($dir in $places) {
    if (Test-Path $dir) {
        Get-ChildItem $dir -Filter "*.lnk" -ErrorAction SilentlyContinue | ForEach-Object {
            $t = $shell.CreateShortcut($_.FullName).TargetPath
            if ($_.BaseName -like "MusicHub*" -or $t -like "*\MusicHub\run.bat" -or $t -like "*\MusicHub\app\MusicHub.exe") {
                Set-Shortcut $_.FullName
                $found += $_.FullName
            }
        }
    }
}

# None anywhere yet -> make one in the project folder (and on the desktop if asked)
if ($found.Count -eq 0) { Set-Shortcut (Join-Path $root "MusicHub.lnk") }
if ($Desktop -and -not ($found | Where-Object { $_ -like "$deskDir\*" })) {
    Set-Shortcut (Join-Path $deskDir "MusicHub.lnk")
}
