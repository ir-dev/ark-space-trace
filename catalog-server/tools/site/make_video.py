#!/usr/bin/env python3
"""Makes the one-minute introduction video (for YouTube and the site) from the app's screen recordings.

    python3 catalog-server/tools/site/make_video.py

  wwwroot/video/ark-space-trace.mp4         1920 x 1080, 30 fps, H.264 + AAC, about one minute (site and YouTube)
  wwwroot/video/ark-space-trace-poster.jpg  the still the page shows before the video plays
  catalog-server/tools/site/youtube/youtube-thumbnail.jpg  1280 x 720, for YouTube's custom thumbnail (not on the site)
(wwwroot is the server's web root, catalog-server/src/ArkSpaceTrace.CatalogServer/wwwroot.)

Inputs: catalog-server/tools/site/clips/*.mp4 (screen recordings of the release build on the emulator, 720 x 1600;
gitignored, see catalog-server/tools/site/README.md, "New video") and catalog-server/tools/site/captures/*.webp. The music is made
here from sine tones, so nothing in the video needs a licence. Needs ffmpeg, Pillow and numpy.
"""
import json
import math
import os
import shutil
import subprocess
import wave

import numpy as np
from PIL import Image, ImageDraw

import artkit as k

CLIPS = os.path.join(k.TOOLS, "clips")
WORK = os.path.join(k.TOOLS, "work", "video")
OUT = os.path.join(k.SITE, "video")
W, H, FPS = 1920, 1080, 30
XF = 0.6  # crossfade between scenes, seconds

# The phone on the right: a 405 x 900 screen (the recordings' 0.45 aspect).
SW, SH = 405, 900
FRAME, (BX, BY) = k.phone_frame(SW, SH)
PX, PY = 1440 - FRAME.width // 2, (H - FRAME.height) // 2

# (kind, seconds, source, start, title, text). kind: clip | still | card.
# A clip with a status bar gets the notification icon blurred out ("bar").
SCENES = [
    ("card", 5.0, "intro", 0, None, None),
    ("clip", 5.5, "welcome.mp4:bar", 2.0, "Hello, explorer!",
     "An Android app for curious children, roughly 6 to 12, and the grown-ups who explore with them."),
    ("clip", 9.0, "sky.mp4", 0.5, "Find real satellites in your own sky",
     "Pick your town, hold up the phone and see what is passing overhead right now. The camera is optional."),
    ("clip", 9.5, "explore.mp4", 1.0, "Fly around Earth in 3D",
     "Spin a day-and-night globe with every object in the app's catalogue. Speed up time to watch whole orbits."),
    ("clip", 8.5, "lesson.mp4:bar", 1.5, "18 short lessons",
     "Pictures, simple words, a voice that reads aloud, and More detail for older explorers."),
    ("clip", 5.0, "lab-too-slow.mp4:bar", 0.5, "Six hands-on labs",
     "Too slow, and the satellite falls back to Earth."),
    ("clip", 5.0, "lab-just-right.mp4:bar", 0.6, "Six hands-on labs",
     "Just right, and it keeps falling around Earth. That is an orbit."),
    ("clip", 5.0, "lab-very-fast.mp4:bar", 0.6, "Six hands-on labs",
     "Faster still, and it escapes Earth's pull."),
    ("still", 7.5, "04-safety", 0, "Made with families in mind",
     "No account, no ads, no tracking.\nNever asks for location.\nWorks offline.\nLook up with a grown-up, and never at the Sun."),
    ("card", 6.5, "outro", 0, None, None),
]


def run(cmd):
    subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)


def backdrop(i, title, text):
    bg = k.space(W, H, seed=300 + i)
    d = ImageDraw.Draw(bg)
    lock = k.fit(k.brand("lockup"), 300, 126)
    bg.alpha_composite(lock, (140, 92))
    y = k.text_block(d, (140, 330), title, k.font("display", 78, "SemiBold"), k.GOLD, 900, spacing=1.12)
    k.text_block(d, (144, y + 26), text, k.font("text", 42, "Medium"), k.TEXT, 860, spacing=1.32)
    return bg


def card(name, i):
    bg = k.space(W, H, seed=300 + i)
    d = ImageDraw.Draw(bg)
    if name == "intro":
        crew = k.fit(k.brand("hero"), 820, 640)
        bg.alpha_composite(crew, ((W - crew.width) // 2, 60))
        k.text_block(d, (160, 735), "Look up. Find the satellites.", k.font("display", 80, "SemiBold"), k.GOLD, W - 320, align="center")
        k.text_block(d, (160, 850), "Understand the sky that runs our world.", k.font("text", 46, "Medium"), k.TEXT, W - 320, align="center")
        k.text_block(d, (160, 950), "Inspired by a young explorer's ideas.", k.font("text", 32, "Medium"), k.MUTED, W - 320, align="center")
    else:
        lock = k.fit(k.brand("lockup"), 760, 320)
        bg.alpha_composite(lock, ((W - lock.width) // 2, 130))
        k.text_block(d, (160, 520), "Ark Space Trace", k.font("display", 84, "SemiBold"), k.TEXT, W - 320, align="center")
        k.text_block(d, (160, 640), "Coming soon to Google Play", k.font("display", 58, "Medium"), k.GOLD, W - 320, align="center")
        k.text_block(d, (160, 840), "Real orbit data from public satellite catalogues such as CelesTrak. Earth imagery: NASA.\n"
                     "Every lab is a simplified model, and every prediction says it is one.",
                     k.font("text", 30, "Medium"), k.MUTED, W - 320, align="center", spacing=1.4)
    return bg


def render_scene(i, scene):
    kind, dur, source, start, title, text = scene
    out = os.path.join(WORK, f"scene-{i:02d}.mp4")
    enc = ["-c:v", "libx264", "-preset", "slow", "-crf", "16", "-pix_fmt", "yuv420p", "-r", str(FPS), "-t", f"{dur}", out]
    if kind == "card":
        png = os.path.join(WORK, f"scene-{i:02d}.png")
        card(source, i).convert("RGB").save(png)
        run(["ffmpeg", "-y", "-loop", "1", "-i", png, "-vf", f"fps={FPS},format=yuv420p", *enc])
        return out
    bg_png = os.path.join(WORK, f"scene-{i:02d}-bg.png")
    frame_png = os.path.join(WORK, "phone-frame.png")
    canvas = backdrop(i, title, text)
    canvas.convert("RGB").save(bg_png)
    full = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    full.alpha_composite(FRAME, (PX, PY))
    full.save(frame_png)
    if kind == "still":
        src = os.path.join(WORK, f"scene-{i:02d}-still.png")
        k.capture(source).resize((SW, SH), Image.LANCZOS).save(src)
        screen_in = ["-loop", "1", "-i", src]
        screen = f"[1:v]fps={FPS},setsar=1[s]"
    else:
        name, _, flag = source.partition(":")
        # screenrecord writes a frame only when the screen changes, so a still screen leaves gaps of
        # seconds: make the clip a steady frame rate first (repeating held frames), then cut it.
        screen_in = ["-i", os.path.join(CLIPS, name)]
        # 720 x 1600 recording: the notification icon sits at about x 65-92, y 9-32.
        fix = "delogo=x=62:y=4:w=36:h=34," if flag == "bar" else ""
        screen = (f"[1:v]{fix}fps={FPS},trim=start={start},setpts=PTS-STARTPTS,scale={SW}:{SH}:flags=lanczos,setsar=1,"
                  f"tpad=stop_mode=clone:stop_duration={dur},trim=duration={dur}[s]")
    graph = f"{screen};[0:v][s]overlay={PX + BX}:{PY + BY}[b];[b][2:v]overlay=0:0,format=yuv420p"
    run(["ffmpeg", "-y", "-loop", "1", "-i", bg_png, *screen_in, "-loop", "1", "-i", frame_png,
         "-filter_complex", graph, *enc])
    return out


def music(seconds, path, rate=44100):
    """A slow, soft pad (A, F#m, D, E) with a few bell notes: sine tones only."""
    t = np.arange(int(seconds * rate)) / rate
    chords = [(110.0, 164.81, 220.0, 277.18, 329.63), (92.5, 138.59, 185.0, 220.0, 277.18),
              (146.83, 220.0, 293.66, 369.99, 440.0), (82.41, 123.47, 164.81, 207.65, 246.94)]
    span = 8.0
    left, right = np.zeros_like(t), np.zeros_like(t)
    for n in range(int(math.ceil(seconds / span)) + 1):
        c0 = n * span - 2.0
        env = np.clip((t - c0) / 2.5, 0, 1) * np.clip((c0 + span + 4.0 - t) / 2.5, 0, 1)
        env = 0.5 - 0.5 * np.cos(np.pi * env)
        for j, f in enumerate(chords[n % 4]):
            amp = 0.11 / (1 + 0.35 * j)
            trem = 1 + 0.08 * np.sin(2 * np.pi * (0.13 + 0.03 * j) * t + j)
            left += env * amp * trem * (np.sin(2 * np.pi * f * t) + 0.18 * np.sin(4 * np.pi * f * t))
            right += env * amp * trem * (np.sin(2 * np.pi * f * 1.003 * t) + 0.18 * np.sin(4 * np.pi * f * 1.003 * t))
    rng = np.random.default_rng(5)
    for start in np.arange(3.0, seconds - 4, 2.7):
        chord = chords[int(start // span) % 4]
        f = chord[rng.integers(2, 5)] * 2
        idx = t >= start
        tt = t[idx] - start
        bell = 0.05 * np.exp(-tt * 1.6) * np.sin(2 * np.pi * f * tt) * (1 - np.exp(-tt * 60))
        pan = rng.uniform(0.3, 0.7)
        left[idx] += bell * (1 - pan)
        right[idx] += bell * pan
    fade = np.clip(t / 2.0, 0, 1) * np.clip((seconds - t) / 3.0, 0, 1)
    stereo = np.stack([left, right], axis=1) * fade[:, None]
    stereo = stereo / np.abs(stereo).max() * 0.5
    with wave.open(path, "wb") as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes((stereo * 32767).astype("<i2").tobytes())


def thumbnail(path):
    th = k.space(1280, 720, seed=909)
    d = ImageDraw.Draw(th)
    lock = k.fit(k.brand("lockup"), 470, 200)
    th.alpha_composite(lock, (60, 50))
    y = k.text_block(d, (64, 290), "Find the satellites in your sky!", k.font("display", 82, "Bold"), k.GOLD, 690, spacing=1.08)
    k.text_block(d, (68, y + 18), "A space app for curious kids", k.font("text", 40, "Bold"), k.TEXT, 690)
    ph = k.phone(k.capture("11-tour-iss"), 330)
    th.alpha_composite(ph, (1280 - ph.width - 10, 720 - ph.height + 150))
    th.convert("RGB").save(path, quality=92)


def main():
    if not shutil.which("ffmpeg"):
        raise SystemExit("ffmpeg is needed")
    os.makedirs(WORK, exist_ok=True)
    os.makedirs(OUT, exist_ok=True)
    parts = [render_scene(i, s) for i, s in enumerate(SCENES)]
    durs = [s[1] for s in SCENES]
    total = sum(durs) - XF * (len(durs) - 1)
    # Crossfade the scenes in one chain; fade in from and out to black.
    inputs, chain, offset, last = [], [], 0.0, "[0:v]"
    for p in parts:
        inputs += ["-i", p]
    for i in range(1, len(parts)):
        offset += durs[i - 1] - XF
        label = f"[x{i}]"
        chain.append(f"{last}[{i}:v]xfade=transition=fade:duration={XF}:offset={offset:.3f}{label}")
        last = label
    chain.append(f"{last}fade=t=in:st=0:d=0.8,fade=t=out:st={total - 1.2:.3f}:d=1.2,format=yuv420p[v]")
    wav = os.path.join(WORK, "music.wav")
    music(total, wav)
    out = os.path.join(OUT, "ark-space-trace.mp4")
    run(["ffmpeg", "-y", *inputs, "-i", wav, "-filter_complex", ";".join(chain), "-map", "[v]", "-map", f"{len(parts)}:a",
         "-c:v", "libx264", "-preset", "slow", "-crf", "21", "-profile:v", "high", "-pix_fmt", "yuv420p", "-r", str(FPS),
         "-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart", "-t", f"{total:.3f}", out])
    poster = os.path.join(OUT, "ark-space-trace-poster.jpg")
    run(["ffmpeg", "-y", "-ss", f"{durs[0] + durs[1] + durs[2] / 2:.2f}", "-i", out, "-frames:v", "1", "-q:v", "3", poster])
    os.makedirs(k.YOUTUBE, exist_ok=True)
    thumbnail(os.path.join(k.YOUTUBE, "youtube-thumbnail.jpg"))
    probe = json.loads(subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration,size", "-of", "json", out],
                                      capture_output=True, text=True).stdout)["format"]
    print(f"{out}: {float(probe['duration']):.1f} s, {int(probe['size']) // 1024} KB")


if __name__ == "__main__":
    main()
