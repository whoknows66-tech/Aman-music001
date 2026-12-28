# A.D music (formerly AMAN MUSIC) — Modules 1-5 + Online section

Free, offline, no ads, no analytics, no login. Package `com.aman.music`. Music stays on the phone.

## BUILD STATUS (read first)
Written without an Android SDK, Gradle or a phone. NOT compiled, NOT run, NOT tested on a device. No APK is included.
Expect a few compile errors on the first build; send them back and they will be fixed.

NOTE ON THE STARTING POINT: the working folder was not identical to the Module 4 zip. It already held unfinished Module 5
work (database v2 migration, DAO queries, SleepTimer + countdown inside PlaybackService, Backup.kt, Importer duplicate/relink/
check/refresh code, queue move in PlaybackManager). That work was kept as-is and completed; it is listed below as "found".

## Build
1. Android Studio (free) > Open this folder > let Gradle sync (it downloads Gradle 8.9 itself).
2. Run on a phone (USB debugging) or Build > Build APK(s).
3. Command line needs the wrapper jar, which could not be generated offline: run `gradle wrapper --gradle-version 8.9` once.

## Module 5 — what was done
Fixes: (1) Albums are now keyed by album name + album artist (tag, else track artist), so same-named albums by different
artists stay separate. (2) Playlist order uses a real position counter (next = max+1, inside one transaction); the v2 migration
renumbers old positions that tied. (3) Playlist tables inspected: playlist_songs has primary key (playlistId, songId), foreign keys
with ON DELETE CASCADE to playlists and songs. Consequence: removing a song from the library also removes it from playlists.
Playlists: rename, drag to reorder playlists, drag / move up / move down songs inside a playlist, remove song, delete with
confirmation, no duplicate songs (feedback "Already in ..."), song count, artwork from the first song, Play and Shuffle.
Favorites / Recently played / Recently added are kept.
Sleep timer (Now Playing, timer icon): 5/10/15/30/45/60 min, custom minutes, countdown, cancel, pauses at the end, optional fade
over the last 15 s. The countdown runs in the playback service (works with the screen off); one delay, volume steps only during the
fade; the dialog clock ticks only while open.
Queue: drag handle, Move up / Move down, remove one, Clear with confirmation, Play next / Add to queue (song menu). ExoPlayer keeps the
playing song and position correct when items move. Only the queue is edited; no files are touched.
Backup / restore (Home > wrench icon > Library tools): choose library details / favorites / playlists, save through the system file
picker, restore through the system file picker. Validation, preview (what matches, what will be added as "file missing") and a
confirmation step come before anything changes. Merge only: duplicates skipped, favorites only turned on, play counts take the higher
value. Format documented in BACKUP_FORMAT.md. Library tools also has Check files, Refresh tags, a Missing files list with per-song
Relink, and Relink from a folder (importing a folder relinks missing songs by title/artist/album).
Performance: search is debounced; list screens ignore play-count-only changes (no redraw or regrouping per play); the Now Playing heart
reads one row instead of the library; queue windows large lists to 1000 songs (found); duplicate files are skipped on import (found).

## Database migration (v1 -> v2, in data/Db.kt, found and kept)
Adds songs.albumArtist (default ''), songs.missing (default 0), playlists.sortOrder (default 0 = old alphabetical order), then renumbers
playlist_songs.position through a temp table. No rows deleted, no destructive fallback. Schema is version 2.

## Files
New: ui/ReorderList.kt, ui/SleepTimerDialog.kt, ui/ToolsScreen.kt, ToolsViewModel.kt, BACKUP_FORMAT.md.
Found on disk and kept (not rewritten): data/Backup.kt, playback/SleepTimer.kt, data/Importer.kt, data/Db.kt, data/Entities.kt,
  data/Dao.kt, playback sleep-timer code in PlaybackService.kt, queue move in PlaybackManager.kt.
Modified: LibraryViewModel.kt (album key, playlist ordering/duplicates, playlist info, debounce, display-only list updates),
  PlaybackViewModel.kt (favorite flow), data/Dao.kt (+playlistLinks, favoriteOf), playback/PlaybackState.kt + PlaybackManager.kt
  (unique queue keys), MainActivity.kt, app/build.gradle.kts (version 0.5), ui/AppScaffold.kt, Components.kt, Dialogs.kt,
  HomeScreen.kt, LibraryScreens.kt, NowPlayingScreen.kt, QueueScreen.kt.
Dependencies added: none. Permissions: unchanged (no internet, no storage).

## Testing checklist (NONE of this has been run)
Upgrade an existing install (data kept, playlists in the same order) / fresh install; two albums with the same name by different
artists; add 5 songs at once to a playlist, order kept; add same song twice ("Already in"); rename, reorder playlists, reorder songs
(drag and menu), delete playlist; sleep timer 5 min with screen off, cancel, fade, custom value; queue drag, up/down, remove,
clear (confirm), shuffle on while moving; save backup, restore on same phone (no changes), restore after removing a song (comes back
as missing or matched), bad file rejected; Check files after moving a file; Relink one / from folder; play, lock, notification,
Bluetooth still work; favorites and play counts intact.

## Known limitations
- Not compiled or device-tested.
- Play counts still live in the songs table, so each play makes the database re-query songs in the background; the screens no longer
  redraw for it. A separate stats table would remove the query (not done, to avoid another migration).
- Backup file locations rarely survive a new phone: songs come back as "file missing" until relinked (explained in the app).
- While shuffle is on the queue shows library order, not play order; moving an item gives it a new random place in the shuffle.
- Dragging has no auto-scroll; use Move up / Move down on long lists.
- Albums on files without an album-artist tag are split by track artist (compilations from older imports need the tag or Refresh tags).
- Playing from a list of over 1000 songs queues a 1000-song window around the chosen song (found).

## Online section (added after Module 5)
Home > cloud icon. Search, stream and download from two free, official sources only:
- Jamendo (Creative Commons music). Needs YOUR free client ID: create an account and application at devportal.jamendo.com, paste the
  ID in the app once (stored on the phone, never in the code). Empty search shows this week's popular tracks.
- Internet Archive (public-domain and live recordings): search, open an item, stream or download its MP3 files.
Download button appears only when the source allows it ("Stream only" otherwise). Saved songs go to Music/AMAN MUSIC (Android 10+, no
storage permission) or the app's music folder (older Android) and are added to the library like imported songs. A song already in the
library (same title and artist) is not downloaded again. Keep the app open while a download runs.
Streamed tracks are not added to the library, have no play history or favorite, and show no artwork.
New permission: INTERNET (used only here). Library playback stays offline. No new dependencies.
Deliberately NOT included: any YouTube / SoundCloud / Spotify / JioSaavn style extraction (unofficial access to copyrighted music).
Files: new data/Online.kt, data/OnlineDownloader.kt, OnlineViewModel.kt, ui/OnlineScreen.kt. Edited: AndroidManifest.xml, data/Db.kt (one key),
ui/Artwork.kt (skip web addresses), playback/PlaybackManager.kt + PlaybackViewModel.kt (playOnline), ui/Components.kt, HomeScreen.kt,
AppScaffold.kt, MainActivity.kt, app/build.gradle.kts (version 0.6).
Not compiled or tested: needs a GitHub build and a phone test, as before.

## Rename and icon
App name shown on the phone and on Home: "A.D music". Package name is still com.aman.music (changing it would break installs and data).
Launcher icon: adaptive icon drawn in XML (res/drawable/ic_launcher_*.xml, res/mipmap-anydpi-v26): near-black background, purple disc,
white music note; also used as the themed (monochrome) icon on Android 13+. Downloads now go to Music/A.D music.
Backup files still use the internal format id "aman-music-backup" so older backups keep restoring.
