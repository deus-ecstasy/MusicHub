# MusicHub

Search for a song and it starts playing. Keep the ones you like with one click, and they're filed
automatically as `Category › Subcategory`. Home recommends songs and Daily Mixes from what you keep,
and an endless radio plays more songs in the same mood.

* **Windows:** a native C++ / Qt 6 app in `app\` (source in [`desktop/`](desktop/)).
* **Android:** the phone version is in [`android/`](android/README.md). Ready-to-install APKs are in `android/release/`.

## Run it (Windows)

Double-click **MusicHub** (the shortcut with the neon vinyl icon) or `run.bat`. You can drag the
shortcut to your desktop or right-click it and choose **Pin to taskbar**.

Nothing needs installing: `app\` contains everything, including the download engine (yt-dlp) and
ffmpeg in `app\tools\`. yt-dlp updates itself once a day.

Each time `run.bat` runs it repairs MusicHub shortcuts in the project folder, on the desktop, in the
Start menu and on the taskbar (the icon is kept in `%APPDATA%\MusicHub`, so it survives moving things).

## How it works

* **Search:** type a song or artist, or paste a link from YouTube, Spotify, SoundCloud, Apple Music…
  An exact match for what you typed is shown first as the **Top result**, followed by related songs.
  **Recent searches** are listed under the search box.
* **Click a song and it plays.** It downloads into a temp folder with your default format, then plays.
* **Radio:** after that, MusicHub keeps picking songs in the same mood and downloads the next ones in
  advance so there's no gap: 1–5 songs (Settings › Temp folder, 2 by default). More lets you skip quickly
  without waiting, but takes more space. Songs you finish count for more; songs you skip in the first 30 seconds
  count against that artist. If a pick is already in your library, it plays your copy instead.
  If you skip before the next song is ready, the player shows it downloading and switches to it as soon as it's done.
* **Quick download** (in the player) keeps the playing song in your library, using
  Settings › *Quick download saves to* (This PC, Cloud, or Ask).
* **Right-click** any song (or the Quick download button) for Play, Add to queue, ★ Favorite,
  Go to artist and the full **download options**: save to, format (MP3, M4A, FLAC, WAV, OGG, OPUS),
  kbps, and Category › Subcategory.
* **★ Favorites:** the star in the player adds the song to the Favorites playlist (a song from the
  temp folder is kept first).
* **Temp folder:** on this PC or in your cloud folder (Settings). It's emptied when you close MusicHub.

Saved songs are converted, tagged (title, artist, album, genre, cover art) and filed as
`<save folder>/<Category>/<Subcategory>/<Artist> - <Title>.<ext>`, e.g.
`Music/MusicHub/Pop/K-Pop/BTS - Dynamite.mp3`.

## Player

* **Home:** Jump back in, Your mixes (Daily Mix 1–4), Recently added, Your top artists, more songs
  from your top artists, and the current charts for your favourite genres.
* **Library:** filter, Category › Subcategory chips, Play / Shuffle. **Ctrl+click** selects several
  songs. Right-click for Play next, Add to queue, Add to playlist, ★ Favorite, Recategorize,
  Go to artist, Show in File Explorer and Delete (to the Recycle Bin).
* **Playlists:** ★ Favorites is pinned first. Create, rename, delete, play or shuffle.
* **Artist pages:** click an artist name for their photo, Play artist radio, Popular songs,
  the songs you have and "Fans also like".
* **Player bar:** shows where it's playing from (e.g. `Library › Hip-Hop › Underground` or
  `Playlists › Favorites`); long names slowly scroll back and forth. Shuffle, previous, play/pause,
  next, repeat (off / all / one), seek and volume with a %. The bar takes its colour from the cover.
* **Queue:** drag ≡ to reorder, × to remove, click a song to jump to it.
* **Now playing + lyrics:** big cover and synced lyrics (from LRCLIB); click a line to jump there.
* **Keys:** Space = play/pause, Ctrl+→ / Ctrl+← = next / previous, Ctrl+F = search, Esc = back.
  Your keyboard's media keys work even when MusicHub is in the background.

## Cloud drives

MusicHub saves into the folder that your cloud provider's desktop app keeps in sync, and that app
uploads the file. MusicHub never needs your cloud password or any API keys. It detects these:

| Service | Install |
|---|---|
| Google Drive | Google Drive for desktop (shows up as `G:\My Drive`) |
| OneDrive | Built into Windows |
| Dropbox | Dropbox desktop app |
| iCloud Drive | iCloud for Windows |
| Anything else | Settings → Service → *Custom folder…* |

## Files

* Settings, playlists and history: `%APPDATA%\MusicHub\`
* Cover cache and temp songs: `%LOCALAPPDATA%\MusicHub\`

## Building it yourself

The build tools (Qt 6.10 with MinGW, CMake, Ninja, TagLib) live in `%LOCALAPPDATA%\MusicHubBuild`.

```
powershell -ExecutionPolicy Bypass -File desktop\build.ps1          # build + deploy to app\
powershell -ExecutionPolicy Bypass -File desktop\build.ps1 -Tests   # also run the logic tests
```

The app icon is `desktop/assets/app.ico` (the logo shown inside the app is `desktop/assets/logo.png`);
replace them and rebuild to change it.

## License

MusicHub is free and open-source software under the **GNU General Public License v3.0**: you can use,
study, change and share it, and versions you distribute must stay open source under the same license.
See [LICENSE](LICENSE). The downloadable apps include third-party software under their own licenses;
see [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

## Note

Only download music you have the right to download. Respect copyright and each site's terms of service.
