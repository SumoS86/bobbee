<p align="center">
  <img src="docs/images/icon.png" width="80" alt="Bobbee's smiling bee in headphones">
</p>

<h1 align="center">Bobbee</h1>

<p align="center">
  <strong>A music player for the songs on your phone.</strong><br>
  No account, no ads, no tracking.
</p>

<p align="center">
  <a href="https://github.com/SumoS86/bobbee/releases/latest/download/bobbee.apk"><strong>Download Bobbee (APK)</strong></a> ·
  <a href="#download">How to install</a> ·
  <a href="https://github.com/SumoS86/bobbee/issues/new">Report a bug</a><br>
  <sub>Android 10 or newer · Free and open source</sub>
</p>

<p align="center">Want YouTube and downloads too? <a href="https://github.com/SumoS86/bobbee-plus">Try Bobbee+</a></p>

<p align="center">
  <img src="docs/images/home.jpg" width="31%" alt="Honey-coloured Home with a grid of covers and the week's listening while Flight of the Bumblebee plays">
  <img src="docs/images/player.jpg" width="31%" alt="Clair de lune playing in midnight blue, with a moonlit cover and a wavy seekbar">
  <img src="docs/images/lyrics.jpg" width="31%" alt="The words of Down by the Salley Gardens light up in time with the singing">
</p>

<p align="center"><sub>The sample library uses public-domain music, covers drawn for the occasion and nobody's real listening.</sub></p>

<p align="center">
  <a href="#what-its-like-to-use">Player</a> ·
  <a href="#it-takes-care-with-your-files">Library</a> ·
  <a href="#and-with-the-sound">Sound</a> ·
  <a href="#as-pretty-as-you-like">Appearance</a> ·
  <a href="#this-is-01">First release</a> ·
  <a href="#permissions">Privacy</a>
</p>

I wanted a music player with a lot in it that was still lovely to look at, so I made Bobbee. It plays the files you keep on your phone, takes its colours from the cover of whatever's playing, and remembers what you listen to without telling anyone.

## What it's like to use

**It changes colour with the music.** Put on something with a night-sky cover and the whole app goes midnight blue. Put on something with a bee on it and it turns honey. If you'd rather it stayed put, choose one colour, or use your wallpaper's.

**The player moves with your thumb.** Pull up from the player and the queue comes with you, as far as you pull it. Drag the player down and the cover shrinks back into the little bar at the bottom. The lyrics open out of the button you tapped and fold back into it.

**Lyrics fill in as they're sung.** When a song has timed words, each one lights up as it arrives, and three dots breathe through the instrumental bits so you know when to come back in. Bobbee looks in your own files first: the song's tags, or an `.lrc` file beside it.

**You can tag a song with a mood.** Add `#rainy-day` to a song and there's a #rainy-day playlist with that song in it. Keep adding and it keeps growing. Bobbee calls these vibes.

**It finds songs you'd forgotten about.** Forgotten gems is a smart playlist you can start with: songs you've played at least five times, but not in the last 90 days. You can change its rules or write your own, using plays, ratings, vibes, genre, year and more. The list keeps itself up to date.

**It keeps your history, for you.** Home shows your week. Further in there's a chart of your days, the hours you listen most, and a Recap of the year with a song for every month. You can share a Recap as a picture if you like. Bobbee never sends any of it anywhere by itself.

<p align="center">
  <img src="docs/images/queue.jpg" width="31%" alt="The queue pulled halfway up over the player">
  <img src="docs/images/forgotten-gems.jpg" width="31%" alt="Forgotten gems collects songs played at least five times but not in the last 90 days">
  <img src="docs/images/recap.jpg" width="31%" alt="A year in twelve covers on the Recap page A song for every month">
</p>

## It takes care with your files

If you've spent years collecting music, some of it is probably a bit of a mess. Bobbee tries to sort that out without touching the files.

- A song by two artists is listed under both. The same goes for genres.
- An album split over two folders shows up as one album, and two copies of a song show up once.
- Search forgives a typo. Type "debusy" and you'll still get Debussy.
- When you do want to change the files, you can edit the tags of one song or a whole batch, and undo it if you change your mind. Only what you edit is changed, so a song with two artists keeps both.

## And with the sound

- **Crossfade** blends one song into the next, but leaves albums alone: tracks that follow each other on a record still run on without a gap.
- **ReplayGain** evens out loud and quiet songs, using the values in your files.
- **The equalizer** has five sliders driving ten bands, with a limiter to keep a boost from distorting. Speed, pitch and a sleep timer live on the same page.
- Songs fade gently when you pause and play.

Crossfade, ReplayGain and the equalizer are off until you want them.

## As pretty as you like

<img src="docs/images/look.jpg" width="31%" align="right" alt="The Effects page, with Performance, Balanced and Pretty, and a setting for the velvet finish">

Bobbee has a velvet finish, springy movement, covers that change shape and a seekbar with a wave in it. All of that takes some work from your phone, so you choose how much of it you want.

- **Pretty** has everything on.
- **Balanced** keeps the movement and drops the fine grain.
- **Performance** stops everything that moves by itself, and leaves the finish off.

You can also set each effect yourself.

Battery Saver switches Bobbee to Performance on its own, and so does a phone that's running hot. If you've turned animations off in Android, Bobbee follows that too.

<br clear="right">

## Want YouTube too?

Bobbee doesn't have any YouTube in it, and that's on purpose. I wanted to keep it separate, for people who'd rather have none at all.

If you do want it, [Bobbee+](https://github.com/SumoS86/bobbee-plus) adds a YouTube page and downloads. The page stays off until you turn it on.

You can keep both apps on your phone. Each has its own history, playlists and settings. To move them across, make a backup in **Settings → Backup** and restore it in the other app.

If you edit the same song in both apps at once, you can lose a tag change. Finish in one app before switching.

## Download

**[Download Bobbee for Android](https://github.com/SumoS86/bobbee/releases/latest/download/bobbee.apk)** · Android 10 or newer

1. Tap the download link on your phone.
2. Open the downloaded `bobbee.apk`. If Android asks, allow your browser to install unknown apps.
3. To update later, download from the same link and install over the old version. Your history, favourites, vibes and playlists stay.

All versions are on the [Releases](https://github.com/SumoS86/bobbee/releases) page.

Every release is signed with the same key. Its certificate's SHA-256 fingerprint is:

```
51:03:A5:6D:78:FF:53:74:20:D4:C6:08:7C:34:BB:F5:C2:85:BB:86:9F:34:D6:D3:C6:08:91:15:E0:C0:19:F7
```

To check a download, run `apksigner verify --print-certs bobbee.apk`, or compare the APK's SHA-256 with the one in the release notes.

## This is 0.1

It's the first release, so here's what to know before you install it.

- It plays files that are on your phone. It doesn't stream, and it can't cast to a speaker or TV.
- It's in English only.
- It plays Opus files, but it can't edit their tags yet.
- It won't tell you about updates, because it doesn't go online to look. New versions appear on the Releases page.
- It has Android Auto support, but Android Auto can hide apps that didn't come from Google Play. If Bobbee doesn't show up in the car, turn on "Unknown sources" in Android Auto's developer settings.

Fixing what's broken comes before adding anything new. If something goes wrong, please [open an issue](https://github.com/SumoS86/bobbee/issues) and say what you were doing and which phone you have. If Bobbee crashed, it offers you a note about it the next time you open it. Nothing is sent by itself, so paste that in too if you're happy to.

## Everything else in it

- **Around your phone:** a home-screen widget with three layouts depending on its size, controls in the notification and on the lock screen (with Favourite, Shuffle or Repeat), Android Auto, voice search, and a two-pane layout for wide screens.
- **Playlists:** your own, plus M3U import and export. Pick several songs at once to queue them, tag them or add them to a list.
- **Queue:** play next, play last, or play after the songs you've already slotted in. Save a queue to come back to.
- **Lyrics:** paste or correct them yourself. Songs in Korean, Chinese, Russian, Greek and some other scripts can show a reading in Latin letters, worked out on the phone, and translations in an `.lrc` file show under each line.
- **Library:** browse by album, track, artist, genre or folder, leave folders out, hide songs you don't want shuffled, shuffle by album, and see which files are lossless.
- **Gestures:** swipe a song to queue it, swipe the cover to skip, double-tap it to favourite.
- **Backup:** one file with your history, favourites, ratings, playlists, vibes, lyrics and settings, kept wherever you choose. Restoring adds to what's there and deletes nothing. If you move your music to another folder, Bobbee can link your history back up to it.
- **Settings** you can search, with a filter that shows only what you've changed.

## Permissions

- **Music and audio**: to read the library. On Android 10 this is the storage permission, and it covers saving tag edits too.
- **Notifications**: for the playback notification.
- **All-files access (optional)**: only needed to read `.lrc` files and `cover.jpg` next to tracks, and to edit tags. Turn it on from Settings → Library.
- **Internet**: only used by Fetch lyrics online, which is off until you turn it on.
- **Vibrate**: for press feedback, at the strength set in Settings → Gestures.
- **Foreground service and wake lock**: to keep playing in the background with the screen off.
- Android's app info also lists **network state** and **run at startup**. The media and widget libraries Bobbee uses add those.

Listening history stays on the device. The app makes no network requests unless you turn on **Fetch lyrics online** (Settings → Lyrics, off by default). Then Bobbee asks [LRCLIB](https://lrclib.net), sending only the song's title, artist, album and length (or what you typed).

Bobbee also keeps itself out of Android's Google backup, so your history isn't copied to your Google account. That means it's worth saving a backup file now and then (Settings → Backup), in case you lose your phone.

## For developers

How to build Bobbee, how it's signed and which file does what are in [docs/CODE.md](docs/CODE.md).

## Licences

Bobbee is free software under the GNU General Public License, version 3 or any later version (see `LICENSE` and `NOTICE`).

Third-party software and its licences are listed in `app/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt`, with the full texts beside it. That includes Google Sans Flex (SIL Open Font License).

Tag reading uses [TagLib](https://taglib.org) (LGPL 2.1 / MPL 1.1) through [Kyant0/taglib](https://github.com/Kyant0/taglib) (Apache 2.0). For writing tags, jaudiotagger (LGPL 2.1) works out what each tag looks like in the file, and Bobbee's own code saves it there. Both libraries are unmodified Maven artifacts, so you can swap in your own build in `gradle/libs.versions.toml`.
