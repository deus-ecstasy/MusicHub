# Builds MusicHub (C++/Qt) and puts a ready-to-run copy in ..\app
#   powershell -ExecutionPolicy Bypass -File desktop\build.ps1            # build + deploy
#   powershell -ExecutionPolicy Bypass -File desktop\build.ps1 -Tests     # also run the logic tests
param([switch]$Tests, [switch]$NoDeploy)
$ErrorActionPreference = 'Stop'

$b     = "$env:LOCALAPPDATA\MusicHubBuild"
$qt    = "$b\qt\6.10.3\mingw_64"
$src   = $PSScriptRoot
$build = "$b\musichub-build"
$app   = Join-Path (Split-Path -Parent $src) "app"
$env:Path = "$qt\bin;$b\qt\Tools\mingw1310_64\bin;$b\qt\Tools\CMake_64\bin;$b\qt\Tools\Ninja;$env:Path"

cmake -S $src -B $build -G Ninja -DCMAKE_BUILD_TYPE=Release "-DCMAKE_PREFIX_PATH=$qt;$b\taglib-install" | Out-Null
if ($LASTEXITCODE) { throw "configure failed" }
cmake --build $build --parallel
if ($LASTEXITCODE) { throw "build failed" }

if ($Tests) {
    Copy-Item "$b\tools\*" (New-Item -ItemType Directory -Force "$build\tools") -Force
    & "$build\mhtests.exe"
}
if ($NoDeploy -or -not (Test-Path "$build\MusicHub.exe")) { return }

# ---- deploy: exe + Qt runtime + yt-dlp/ffmpeg
New-Item -ItemType Directory -Force $app, "$app\tools" | Out-Null
Copy-Item "$build\MusicHub.exe" $app -Force
& "$qt\bin\windeployqt.exe" --release --qmldir "$src\qml" --no-translations --no-system-d3d-compiler --no-opengl-sw "$app\MusicHub.exe" | Out-Null
foreach ($dll in "libgcc_s_seh-1.dll", "libstdc++-6.dll", "libwinpthread-1.dll") {
    Copy-Item "$b\qt\Tools\mingw1310_64\bin\$dll" $app -Force
}
# yt-dlp, plus ffmpeg/ffprobe and their shared DLLs. yt-dlp.exe updates itself in place, so an
# existing copy is left alone; the ffmpeg files are refreshed when they differ.
foreach ($f in Get-ChildItem "$b\tools" -File) {
    $dest = "$app\tools\$($f.Name)"
    $have = Get-Item $dest -ErrorAction SilentlyContinue
    if (-not $have -or ($f.Name -ne "yt-dlp.exe" -and $have.Length -ne $f.Length)) { Copy-Item $f.FullName $dest -Force }
}
Write-Output "Built: $app\MusicHub.exe"
