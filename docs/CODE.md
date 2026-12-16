# Bobbee: notes for developers

[README.md](../README.md) is the front page. This file is for building Bobbee and finding your way around the code.

## Build

You need JDK 21 and the Android SDK (platform 37, build-tools 37).

```sh
export JAVA_HOME=/path/to/jdk-21 ANDROID_HOME=/path/to/Android/Sdk
./gradlew :app:assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease    # app/build/outputs/apk/release/app-release.apk (minified)
```

The release build is signed with your debug key unless you name a signing file. Put `bobbeeSigning=/path/to/signing.properties` in `~/.gradle/gradle.properties`. That file gives `storeFile`, `storePassword`, `keyAlias` and `keyPassword`.

Install on a phone with USB debugging turned on:

```sh
adb install -r app/build/outputs/apk/release/app-release.apk
```

Connected tests and the baseline profile can uninstall the app, so they refuse to run unless `ANDROID_SERIAL` names an emulator.

## Where things are

| Area | Where |
| --- | --- |
| Library: saved in the database so it shows at once, incremental MediaStore scans (generation numbers, Android 11+), tags read from the files themselves (multi-value artists and genres, composer, BPM, ReplayGain), artist and genre splitting with exception lists, albums merged across folders, duplicate copies merged, folders to leave out | `data/LibraryRepository.kt`, `data/LibraryBuilder.kt`, `data/TagReader.kt`, `data/Duplicates.kt` |
| Ranked search (accents and punctuation ignored, one-typo matches, titles first, ties to the most played) | `data/Search.kt` |
| Listens, most played, lost memories, mixes, ratings, playlists, saved queues (Room) | `data/HistoryRepository.kt`, `data/Database.kt` |
| Player: queue with "inserted" tracks, play next / after inserted / last, shuffle the upcoming queue, sleep timer, listen counting, lyrics loading, queue restore | `playback/PlayerHub.kt` |
| Media notification, lock screen, headset buttons | `playback/PlaybackService.kt` |
| Songs that can't be played are skipped, a saved queue comes back on the right song, and a very long queue is shown to Bluetooth and Android Auto a part at a time | `playback/PlayFailures.kt`, `playback/RestorePosition.kt`, `playback/SessionWindow.kt`, `playback/QueueMarks.kt` |
| A song keeps playing, and seeks to the right place, while its tags are being saved | `playback/SongSources.kt` |
| Equalizer and loudness boost: a precise 10-band equalizer with a limiter (DynamicsProcessing) following the five sliders, or the phone's own equalizer | `playback/AudioFx.kt` |
| Fade on play/pause and skips, fade between songs (albums stay gapless), ReplayGain (track/album/auto, pre-amp, clipping guard), EQ headroom: gain applied inside the audio sink | `playback/SoundGain.kt`, `playback/PlayerHub.kt` |
| Crossfade (songs overlap): a hidden second player replays the end of the outgoing song in step with the main one, takes it over, and fades it out while the next song fades in on the main player | `playback/Crossfader.kt` |
| Lyrics: embedded (USLT, SYLT, Vorbis), `.lrc`/`.txt` next to the track, optional LRCLIB lookup with a cache (titles and artists are tidied first, so remasters, live recordings and songs saved from video sites are found too, in at most four requests), manual search, paste and edit. The line being sung fills as it's sung, by its word times when the lyrics have them; Dynamic lyrics turns that off to save battery | `lyrics/` |
| Tag editing for one file or many at once (long-press tracks to pick them): composer, disc and track totals, BPM, comment, sort fields, artwork from the gallery, fill from the file name, undo, "keep file modified date" | `data/TagWriter.kt`, `data/TagValues.kt`, `data/TagMessages.kt`, `ui/screens/TagEditorScreen.kt` |
| Reading and saving a song's tags. Bobbee's own code finds the tags in the song and hands them to jaudiotagger, so the editor, the save and Undo all see the same ones. (In an M4A jaudiotagger reads the file, and Bobbee checks for anything it left out.) jaudiotagger works out how the changed tags are written, and Bobbee's own code puts them in the file. It makes a copy beside the song with everything else kept byte for byte, reads the copy back and compares the two, and only then puts the copy in the song's place, in one step. If anything doesn't match, or another app changes the song meanwhile, the song stays as it was | `data/SongSave.kt`, `data/SongCopies.kt`, and one part for each kind of file: `data/Id3Save.kt` (MP3), `data/Mp4Save.kt` and `data/Mp4Layout.kt` (M4A), `data/VorbisSave.kt` (FLAC), `data/OggSave.kt`, `data/ChunkSave.kt` (WAV and AIFF) |
| Your listening: minutes of music, top songs, artists, albums and genres, a day-by-day chart and a 24-hour dial, Home's "Your week", and a yearly Recap to swipe through and share as a picture | `data/Stats.kt`, `ui/screens/StatsScreen.kt`, `ui/screens/RecapScreen.kt` |
| Home-screen widgets in three sizes (Glance) | `widget/` |
| Android Auto, other media browsers and voice search; favourite, shuffle or repeat in the notification | `playback/LibraryBrowser.kt`, `playback/NotificationControls.kt` |
| Audio files and M3U playlists opened with or shared to Bobbee from other apps | `playback/Incoming.kt` |
| Hiding songs and artists from shuffle, mixes and suggestions; deleting song files, always after asking; shuffling by album; pausing when the volume is turned right down | `data/Hidden.kt`, `playback/Deletion.kt`, `playback/PlayerHub.kt` |
| Romanised lyrics (made on the phone) and translations from the LRC file under each line, text sizes, a focus mode, artwork or plain background | `lyrics/Romanise.kt`, `ui/screens/LyricsScreen.kt` |
| A letter rail for long lists and a pill back to the playing song; Lossless and Hi-Res tags | `ui/components/FastScroller.kt`, `ui/components/Lists.kt` |
| Wide windows: a navigation rail, a two-pane player and pages kept to a readable width | `ui/BobbeeRoot.kt`, `ui/screens/NowPlayingScreen.kt` |
| First-run welcome: music access, a look to start with, restoring a backup | `ui/screens/WelcomeScreen.kt` |
| Startup profile and benchmark (test-only; runs on an emulator only) | `baselineprofile/` |
| Picking several tracks (long-press) to play next, queue, add to a playlist or vibe, or edit together | `ui/components/Selection.kt` |
| Backup: back up and restore listens, favourites, ratings, playlists, vibes, your lyrics and settings to a JSON file; relink history to songs that moved; M3U/M3U8 playlist import and export | `data/Keeping.kt` |
| Settings: an overview with each category's current state, one page per category (Appearance with its Effects page, Player, Playback, Lyrics, Library, Gestures, Backup, About), search by name or synonym that opens the page at the setting, and a "Changed" filter. Every setting is listed once in a registry, and a unit test fails if a new one isn't | `ui/screens/settings/` |
| Look: Performance, Balanced or Pretty, each effect adjustable (velvet finish, motion, warp, wave, playing bars, artwork motion, entrances), limited by Battery Saver and heat, and always following Android's Remove animations | `data/Look.kt`, `ui/theme/LookRuntime.kt` |
| Colour recipe: pastel light, vivid pure-black dark, seeded from artwork, wallpaper or a preset | `ui/theme/Scheme.kt` |
| Google Sans Flex type scale (weight, width and roundness axes) | `ui/theme/Type.kt` |
| Morphing artwork shapes, a thin seekbar that opens to its wavy, straight or thick style under a finger, connected button groups | `ui/components/` |
| Vibes: #tags on tracks (#happy, #late-night), each one a playlist, with suggestions as you type | `data/HistoryRepository.kt`, `ui/screens/PlaylistsScreen.kt` |
| Smart playlists: rules (vibe, favourite, rating, plays, last played, added, genre, artist, album, year, length, lossless) joined by "every" or "any", sorted and capped, kept up to date as you listen | `data/SmartPlaylists.kt`, `ui/screens/SmartPlaylistScreens.kt` |
| Vibes in song files (off unless turned on): kept in each file's MOOD tag and read back from it; star ratings written into files when asked | `data/FileTags.kt` |
| Gestures: swipe tracks to queue, swipe the mini player or artwork to skip, double-tap to favourite, pull the player down to close | `ui/components/Gestures.kt`, `MiniPlayer.kt`, `NowPlayingScreen.kt` |
| Spring motion helpers (press squish, directional track changes, staggered entrances) | `ui/components/Motion.kt` |

Source paths are under `app/src/main/java/app/bobbee/music/` unless they start with `baselineprofile/`.
