#!/usr/bin/env python3
"""Makes a synthetic music library for testing Bobbee with big libraries.

    scripts/synthetic-library.py OUT_DIR [--tracks 20000] [--seed 1]

Each file is a 31-second silent MP3, just over the 30-second short-file cut. Its ID3 tags have a realistic spread:
- a few artists with many albums and many with one, plus compilations;
- songs credited to several artists, and multi-value genres;
- accents and other scripts, disc numbers and years;
- a few files with missing tags;
- embedded cover art on about a quarter of the albums.

It needs ffmpeg and the mutagen Python package. Push the result to an emulator, never to a phone someone uses:

    adb push OUT_DIR /sdcard/Music/Synthetic
    adb shell content call --uri content://media --method scan_volume --arg external_primary
"""
import argparse
import os
import random
import subprocess
import sys
import tempfile

from mutagen.id3 import APIC, ID3, TALB, TCON, TDRC, TIT2, TPE1, TPE2, TPOS, TRCK

WORDS = (
    "amber ash autumn bay bell birch blue bright cedar cinder city clear cloud coast copper coral crane dawn deep "
    "drift dune dust echo ember fern field fire flint fog fox frost gale garden glass gold grace harbour haze heart "
    "hollow honey iron ivory jade june kite lake larch leaf light lime linen low lunar maple marble meadow mercury "
    "mist moon moss night north oak ocean olive opal orchard paper pearl pine plain quiet rain raven reed ridge river "
    "road rose rust sage salt sand shadow silver sky slate smoke snow solar south spark spring star stone storm summer "
    "sun swift thistle thunder tide timber velvet violet wave west willow wind winter wren"
).split()
FOREIGN = [
    "Beyoncé", "Sigur Rós", "Mötley Ünd", "Ólafur Arnalds", "Zoë Keating", "Björk Guðmundsdóttir", "Café Tacvba",
    "坂本龍一", "宇多田ヒカル", "久石譲", "Кино", "Звери", "아이유", "방탄소년단", "王菲", "Ελένη Καραΐνδρου",
    "Hành Lang", "Mũi Né", "Ñu Rojo", "Ça Va Bien",
]
GENRES = [
    "Rock", "Pop", "Indie", "Electronic", "Hip-Hop", "Jazz", "Classical", "Folk", "Country", "R&B", "Soul", "Metal",
    "Punk", "Ambient", "House", "Techno", "Blues", "Reggae", "Funk", "Soundtrack", "Alternative", "Dream Pop",
    "Shoegaze", "Post-Rock", "Lo-Fi", "Synthwave", "Drum & Bass", "Dubstep", "Trip-Hop", "Disco", "Gospel", "Latin",
    "K-Pop", "J-Pop", "Afrobeat", "Bossa Nova", "Chillout", "Grunge", "Emo", "World",
]


def name(rng, words=2):
    return " ".join(rng.choice(WORDS).capitalize() for _ in range(words))


def artist_name(rng, i):
    roll = rng.random()
    if roll < 0.08:
        return rng.choice(FOREIGN) + ("" if rng.random() < 0.7 else f" {i}")
    if roll < 0.2:
        return "The " + name(rng, rng.choice((1, 2))) + "s"
    if roll < 0.25:
        return name(rng, 1) + " & " + name(rng, 1)  # a band name with "&" in it, not two artists
    return name(rng, rng.choice((1, 2, 2, 3)))


def safe(s):
    return "".join("_" if c in '/\\:*?"<>|' else c for c in s).strip() or "_"


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("out")
    p.add_argument("--tracks", type=int, default=20000)
    p.add_argument("--seed", type=int, default=1)
    a = p.parse_args()
    rng = random.Random(a.seed)
    os.makedirs(a.out, exist_ok=True)

    with tempfile.TemporaryDirectory() as tmp:
        base = os.path.join(tmp, "base.mp3")
        subprocess.run(
            ["ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i", "anullsrc=r=8000:cl=mono", "-t", "31",
             "-c:a", "libmp3lame", "-b:a", "8k", base],
            check=True,
        )
        audio = open(base, "rb").read()
        arts = []
        for i in range(24):
            path = os.path.join(tmp, f"art{i}.jpg")
            subprocess.run(
                ["ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i", f"testsrc2=s=500x500:r=1,hue=h={i * 15}",
                 "-frames:v", "1", "-q:v", "4", path],
                check=True,
            )
            arts.append(open(path, "rb").read())

    n_artists = max(10, a.tracks // 14)
    artists = [artist_name(rng, i) for i in range(n_artists)]
    # Zipf-like: a few artists have many albums.
    weights = [1.0 / (i + 1) ** 0.8 for i in range(n_artists)]

    made = 0
    album_no = 0
    while made < a.tracks:
        album_no += 1
        compilation = rng.random() < 0.04
        album_artist = "Various Artists" if compilation else rng.choices(artists, weights)[0]
        album = name(rng, rng.choice((1, 2, 3))) if rng.random() > 0.02 else ""
        year = str(rng.randint(1960, 2025))
        genre = rng.choice(GENRES) if rng.random() > 0.1 else rng.choice(GENRES) + "; " + rng.choice(GENRES)
        art = rng.choice(arts) if rng.random() < 0.25 else None
        discs = 2 if rng.random() < 0.05 else 1
        size = min(rng.randint(5, 18), a.tracks - made)
        folder = os.path.join(a.out, safe(album_artist), safe(album or f"Loose {album_no}"))
        os.makedirs(folder, exist_ok=True)
        for n in range(1, size + 1):
            title = name(rng, rng.choice((1, 2, 3, 4)))
            artist = rng.choice(artists) if compilation else album_artist
            roll = rng.random()
            if roll < 0.08:
                artist = f"{artist} feat. {rng.choice(artists)}"
            elif roll < 0.12:
                artist = f"{artist}; {rng.choice(artists)}"
            disc = 1 + (n - 1) * discs // size
            path = os.path.join(folder, f"{disc}-{n:02d} {safe(title)}.mp3" if discs > 1 else f"{n:02d} {safe(title)}.mp3")
            with open(path, "wb") as f:
                f.write(audio)
            if rng.random() < 0.005:
                made += 1
                continue  # no tags at all
            tags = ID3()
            tags.add(TIT2(encoding=3, text=title))
            if rng.random() > 0.01:
                tags.add(TPE1(encoding=3, text=artist))
            if album:
                tags.add(TALB(encoding=3, text=album))
            tags.add(TPE2(encoding=3, text=album_artist))
            tags.add(TRCK(encoding=3, text=f"{n}/{size}"))
            if discs > 1:
                tags.add(TPOS(encoding=3, text=f"{disc}/{discs}"))
            tags.add(TDRC(encoding=3, text=year))
            tags.add(TCON(encoding=3, text=genre))
            if art:
                tags.add(APIC(encoding=3, mime="image/jpeg", type=3, desc="Cover", data=art))
            tags.save(path, v2_version=rng.choice((3, 4)))
            made += 1
    print(f"{made} tracks in {album_no} albums by {n_artists} artists in {a.out}", file=sys.stderr)


if __name__ == "__main__":
    main()
