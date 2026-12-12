# Third-party software

MusicHub's own code is licensed under the GNU General Public License v3.0 (see [LICENSE](LICENSE)).
The ready-to-run downloads also include the following software, each under its own license.

## Windows app (`MusicHub-Windows.zip`)

| Component | License | Source |
|---|---|---|
| Qt 6.10.3 (Core, Gui, Qml, Quick, Quick Controls, Multimedia, Network, Svg…), dynamically linked | LGPL-3.0 ([text](licenses/LGPL-3.0.txt)) | https://download.qt.io/official_releases/qt/6.10/ |
| FFmpeg libraries used by Qt Multimedia (avcodec-61 etc.) | LGPL-2.1+ | https://ffmpeg.org/download.html |
| TagLib 2.3.2, statically linked | MPL-1.1 (dual-licensed LGPL-2.1 / MPL-1.1; used under MPL) | https://github.com/taglib/taglib |
| yt-dlp 2026.12.06 (`tools\yt-dlp.exe`) | Unlicense (public domain) | https://github.com/yt-dlp/yt-dlp |
| FFmpeg N-129784-gdbae3e20a8 (`tools\ffmpeg.exe`, `ffprobe.exe` and DLLs), "gpl-shared" build by yt-dlp/FFmpeg-Builds | GPL-3.0 | https://github.com/FFmpeg/FFmpeg/commit/dbae3e20a8 · build scripts: https://github.com/yt-dlp/FFmpeg-Builds |
| MinGW-w64 GCC runtime (libstdc++, libgcc, winpthread) | GPL-3.0 with GCC Runtime Library Exception / MIT-style | https://www.mingw-w64.org/ |

To relink MusicHub against a different Qt build, build it from this repository with
`desktop\build.ps1` (see the README).

## Android app (APKs)

| Component | License | Source |
|---|---|---|
| youtubedl-android 0.18.1 (bundles Python, yt-dlp and FFmpeg) | GPL-3.0 | https://github.com/JunkFood02/youtubedl-android |
| AndroidX / Jetpack Compose, Media3 (ExoPlayer) | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| Kotlin coroutines | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines |
| Coil 2.7.0 | Apache-2.0 | https://github.com/coil-kt/coil |

## Online services used at runtime

Song details and artwork come from the iTunes Search API and Deezer's public API, lyrics from
LRCLIB, and audio is fetched by yt-dlp. No accounts or API keys are used. Only download music you
have the right to download, and respect each site's terms of service.
