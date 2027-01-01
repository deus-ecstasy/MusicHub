# MusicHub for Android

Tap a song and it plays. Search (an exact match shows first as the **Top result**) or
pick from Home's recommendations; the song downloads to a temp folder with your default
format and starts playing, and a **radio** keeps going with songs in the same mood.
Like one? **Quick download** keeps it in your MusicHub folder, filed into
`Category/Subcategory`. Plus a library with playlists, recategorizing, background
playback and lock-screen controls.

## How the radio picks songs

- It starts from the song you tapped and builds a pool from Deezer's artist radio for
  that artist, the artist's top songs and top songs of related artists.
- It learns *in the moment*: songs you finish (or pick) pull their artist up, skipping
  within 30 seconds pushes it down, and the mood follows the latest song you liked.
- Variety: never the same artist twice in a row; your favourite comes back every other
  song or so. Your library's top artists get a small boost.
- It keeps the next songs downloaded ahead (1–5, set in Settings › Temp folder; 2 by default), so there's
  no silence between songs and quick skips don't leave you waiting. More songs ahead use more space.
- If you skip before the next song is ready, the player shows it downloading and switches to it as soon
  as it's done; the current song plays on until then. This works from the lock screen and headphones too.
- If a pick is already in your MusicHub folder, it plays that copy (no download).

Playing your Library or a playlist works as before (no radio).

**Download options:** hold any song in Search or Home, or hold the Quick download button,
to choose where it's saved (phone/cloud), the format, the quality (kbps) and the
Category › Subcategory. It downloads in the background (a progress strip shows above the
player). If the song is already in the temp folder in that format and quality, it's
simply copied – no second download.

## Spotify-style extras

- **★ Favorites:** tap the star in the player (or hold a song › Favorite). The song goes into
  the pinned *Favorites* playlist; a song that's only in the temp folder is kept first.
- **Queue:** full player › Queue. Drag ≡ to reorder, swipe a song away to remove it, tap to
  jump to it. *Add to queue* from any song's menu (hold it) or the Library's ⋮ menu.
- **Artist pages:** tap the artist in the player, a top artist on Home, or *Go to artist*.
  Popular songs, your songs, *Play artist radio*, and *Fans also like*.
- **Home:** *Jump back in* (recently played) and *Your mixes* (Daily Mix radios built
  around your top artists).
- **Player:** swipe the mini player left/right to skip; pull the full player down to close
  it; its colours follow the album cover; synced lyrics (from LRCLIB) follow the song –
  tap a line to jump there.
- **Search history:** your recent searches show on the Search tab (remove one or clear all).

## The temp folder

Instantly played songs land in the temp folder first: on the phone (MusicHub's own app
storage, hidden from other music apps) or in a `MusicHub Temp` folder in your cloud
folder (Settings › Temp folder). It's emptied when you stop listening (MusicHub closed
and nothing playing) and on the next start. Quick download saves to your
**Quick download saves to** setting (Phone, Cloud, or Ask).

## Install it on your phone

1. Copy one APK from `release/` to your phone (USB, Google Drive, email…):
   - `MusicHub-1.4.1-arm64.apk` — almost every phone from the last ~8 years
   - `MusicHub-1.4.1-arm32.apk` — older/budget phones
   - `MusicHub-1.4.1-universal.apk` — works on both if you're not sure (bigger)

   To update, just install the newer APK over the old one; your songs and playlists stay.
   If the app ever closes unexpectedly, it shows the error next time you open it, with a
   **Copy details** button – send that text along with the problem.
2. Open it on the phone. Android asks to allow installing from that app
   (Files, Chrome, Drive…) — allow it, then tap **Install**.
3. First launch takes a little longer while the download engine (yt-dlp + ffmpeg) is
   unpacked and updated. Needs Android 10 or newer.

## Where kept songs go

- **Phone:** `Music/MusicHub/Category/Subcategory/Artist - Title.mp3`, so every music
  app sees the songs too.
- **Cloud:** in Settings, *Choose folder* and pick a folder from any app that offers
  folders there (OneDrive, Nextcloud, an SD card, sync apps…). Google Drive's app does
  not let other apps write into its folders; use a sync app (e.g. Autosync) pointed at
  `Music/MusicHub`.

Tips: share a link from YouTube/Spotify/your browser to MusicHub to search it. In the
Library, long-press songs to select several, then recategorize, add to a playlist or
delete them.

## Build it yourself

Needs JDK 17 and the Android SDK (platform 35). From this folder:

    gradlew assembleRelease      # APKs in app/build/outputs/apk/release
    gradlew testDebugUnitTest    # search / recommendation / radio logic tests (use the iTunes + Deezer APIs)

The release key is `keystore/musichub-release.jks` (passwords in `keystore.properties`).
**Keep both** — Android only installs updates signed with the same key. To redo the
launcher icons, run `python tools/make_icon.py` in the project root.

Only download music you have the right to download.
