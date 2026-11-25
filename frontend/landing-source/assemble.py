"""Cut the landing page film and prepare the stills (Sprint LA, Decision 159).

Reads the picks in jobs.json and the clips in generated/, and writes the finished files into frontend/public/landing/:
  demo.mp4 (H.264) and demo.webm (VP9), silent, 1280 x 720, at most about 6 MB each, with demo-poster.jpg/.webp;
  the stills as .avif (with a .webp fallback) at the sizes the page needs; og.jpg at 1200 x 630.

Each screen shot is the chosen Higgsfield clip, sped up a little; its last moment cross-fades into the real end frame
(frames/<id>-end.png) and holds there, so what a viewer reads at rest is always the platform's own screen. A shot with
no passing clip is built from the two real frames instead (a plain eased push-in). Captions come from copy.js.

Run: python assemble.py  (from frontend/landing-source; needs ffmpeg 8 and Pillow; fonts/inter-latin-wght.ttf, see README)
"""

import json
import re
import subprocess
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).parent
GEN = HERE / 'generated'
FRAMES = HERE / 'frames'
WORK = HERE / 'work'
OUT = HERE.parent / 'public' / 'landing'
COPY = HERE.parent / 'src' / 'pages' / 'landing' / 'copy.js'
FONT = HERE / 'fonts' / 'inter-latin-wght.ttf'
W, H, FPS = 1280, 720, 30

SHOTS = ['s01-matatu', 's02-written', 's03-sayback', 's04-careers', 's05-enter', 's06-beyond',
         's07-cv-setup', 's08-cv-shows', 's09-cv-project', 's10-question', 's11-feedback']
SPEED = 1.4        # a 5 s clip plays in about 3.6 s
HOLD = 0.85        # the real end frame, including the fade into it
INTO_REAL = 0.25   # the fade from the clip into the real end frame
JOIN = 0.3         # the fade between shots
# Where a clip stops being used, in its own seconds, when it pushes past the real end frame before its last second.
CLIP_END = {'s11-feedback': 3.5}

# Which caption (index into DEMO_CAPTIONS) sits over which segments; segment 0 is the opening, 12 the end card.
CAPTION_SPANS = [(0, [0]), (1, [1, 2]), (2, [3]), (3, [4]), (4, [5]), (5, [6]), (6, [7]), (7, [8, 9]),
                 (8, [10]), (9, [11]), (10, [12])]

# Where each crop-type end frame sits inside the start frame's card (build_frames.py), for the fallback push-in.
CARD_X, CARD_W, CAP_W, CAP_H = 50, 1180, 1275, 615


def run(args: list) -> None:
    subprocess.run(['ffmpeg', '-v', 'error', '-y', *map(str, args)], check=True)


def duration(path: Path) -> float:
    out = subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', str(path)],
                         capture_output=True, text=True, check=True).stdout
    return float(out.strip())


def captions() -> list:
    """DEMO_CAPTIONS from copy.js, so the film and the page's text can never disagree."""
    src = COPY.read_text(encoding='utf-8')
    block = re.search(r'DEMO_CAPTIONS = \[(.*?)\n\]', src, re.S).group(1)
    return [s.replace('\\u2019', '’') for s in re.findall(r"^\s*'(.*)',\s*$", block, re.M)]


def caption_png(text: str, path: Path) -> None:
    """Ink on a paper pill in the lower third: the Warm look's paper and ink, Inter at weight 600."""
    img = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    font = ImageFont.truetype(str(FONT), 34)
    font.set_variation_by_axes([600])
    d = ImageDraw.Draw(img)
    l, t, r, b = d.textbbox((0, 0), text, font=font)
    tw, th = r - l, b - t
    px, py = 28, 16
    x0 = (W - tw) // 2 - px
    y0 = H - 72 - th - 2 * py
    d.rounded_rectangle((x0, y0, x0 + tw + 2 * px, y0 + th + 2 * py), 22, fill=(250, 248, 244, 236),
                        outline=(221, 213, 198, 255), width=1)
    d.text((x0 + px - l, y0 + py - t), text, font=font, fill=(31, 28, 23, 255))
    img.save(path)


def pick(picks: dict, sid: str) -> Path | None:
    """The approved clip for a shot, or None when the shot has to be built from its two real frames."""
    letter = picks['clips'].get(sid)
    if letter and len(letter) == 1:
        return GEN / f'{sid}-{letter}.mp4'
    return None


def screen_segment(sid: str, clip: Path | None, out: Path) -> None:
    end = FRAMES / f'{sid}-end.png'
    if clip is None:
        clip = WORK / f'{sid}-push.mp4'
        fallback_push(sid, clip)
        speed = 1.0
    else:
        speed = SPEED
    used = min(duration(clip), CLIP_END.get(sid, 99.0))
    played = used / speed
    run(['-t', used, '-i', clip, '-loop', 1, '-t', HOLD + 0.1, '-i', end, '-filter_complex',
         f'[0:v]scale={W}:{H},fps={FPS},setpts=(PTS-STARTPTS)/{speed},format=yuv420p,settb=1/{FPS}[c];'
         f'[1:v]scale={W}:{H},fps={FPS},format=yuv420p,trim=duration={HOLD},setpts=PTS-STARTPTS,settb=1/{FPS}[e];'
         f'[c][e]xfade=transition=fade:duration={INTO_REAL}:offset={played - INTO_REAL:.3f}[v]',
         '-map', '[v]', '-c:v', 'libx264', '-crf', 10, '-preset', 'fast', '-pix_fmt', 'yuv420p', out])


def fallback_push(sid: str, out: Path) -> None:
    """An eased push-in from the start frame to where the end frame sits on it, ending on the real end frame."""
    import build_frames as bf  # the same table of crops the frames were built from
    cap, _close, box = bf.SHOTS[sid]
    capture = Image.open(HERE / 'screens' / cap)
    sc = CARD_W / CAP_W
    card_y = (H - round(CAP_H * sc)) // 2
    x0, y0, x1 = box
    h = round((x1 - x0) * 9 / 16)
    y0 = min(y0, capture.height - h)
    tx, ty, tw = CARD_X + x0 * sc, card_y + y0 * sc, (x1 - x0) * sc
    start = Image.open(FRAMES / f'{sid}-start.png').convert('RGB')
    end = Image.open(FRAMES / f'{sid}-end.png').convert('RGB')
    big = start.resize((W * 3, H * 3), Image.LANCZOS)
    seq = WORK / f'{sid}-seq'
    seq.mkdir(parents=True, exist_ok=True)
    n = int(3.6 * FPS)
    for i in range(n):
        u = i / (n - 1)
        e = u * u * (3 - 2 * u)
        cx, cy, cw = e * tx, e * ty, W + e * (tw - W)
        ch = cw * 9 / 16
        frame = big.crop((round(cx * 3), round(cy * 3), round((cx + cw) * 3), round((cy + ch) * 3))).resize((W, H), Image.LANCZOS)
        if e > 0.7:
            frame = Image.blend(frame, end, (e - 0.7) / 0.3)
        frame.save(seq / f'{i:04d}.png')
    run(['-framerate', FPS, '-i', seq / '%04d.png', '-c:v', 'libx264', '-crf', 10, '-pix_fmt', 'yuv420p', out])


def still_segment(still: Path, out: Path, seconds: float, clip: Path | None) -> None:
    """The opening or the end card: its round 2 clip if there is one, else the still with a slow drift."""
    if clip is not None and clip.exists():
        run(['-i', clip, '-t', seconds, '-vf', f'scale={W}:{H}:force_original_aspect_ratio=increase,crop={W}:{H},fps={FPS},format=yuv420p',
             '-c:v', 'libx264', '-crf', 10, '-preset', 'fast', out])
        return
    n = int(seconds * FPS)
    run(['-loop', 1, '-i', still, '-vf',
         f'scale={W * 2}:{H * 2}:force_original_aspect_ratio=increase,crop={W * 2}:{H * 2},'
         f"zoompan=z='1+0.04*on/{n}':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d={n}:s={W}x{H}:fps={FPS},format=yuv420p",
         '-frames:v', n, '-c:v', 'libx264', '-crf', 10, '-preset', 'fast', out])


def film(picks: dict, round2: dict) -> Path:
    WORK.mkdir(exist_ok=True)
    segs = []
    opening = WORK / 'seg00.mp4'
    still_segment(HERE / round2['chosen']['opening'], opening, 3.8, pick_round2('i01-opening', picks))
    segs.append(opening)
    for i, sid in enumerate(SHOTS, start=1):
        seg = WORK / f'seg{i:02d}.mp4'
        screen_segment(sid, pick(picks, sid), seg)
        segs.append(seg)
    endcard = WORK / 'seg12.mp4'
    still_segment(HERE / round2['chosen']['endcard'], endcard, 4.5, pick_round2('i02-endcard', picks))
    segs.append(endcard)

    # Join with short fades; note where each segment starts on the joined timeline.
    durs = [duration(s) for s in segs]
    starts, t = [], 0.0
    for d in durs:
        starts.append(t)
        t += d - JOIN
    total = t + JOIN
    inputs, chain, last = [], [], '0:v'
    for s in segs:
        inputs += ['-i', s]
    for i in range(1, len(segs)):
        label = f'x{i}'
        chain.append(f'[{last}][{i}:v]xfade=transition=fade:duration={JOIN}:offset={starts[i]:.3f}[{label}]')
        last = label

    # Captions over their segments, fading in and out.
    caps = captions()
    n_seg = len(segs)
    for k, (ci, span) in enumerate(CAPTION_SPANS):
        png = WORK / f'cap{ci:02d}.png'
        caption_png(caps[ci], png)
        a = starts[span[0]] + (0.15 if span[0] else 0.4)
        b = starts[span[-1]] + durs[span[-1]] - (JOIN + 0.1 if span[-1] < n_seg - 1 else 0.0)
        idx = n_seg + k
        inputs += ['-loop', 1, '-t', f'{total:.3f}', '-i', png]
        chain.append(f'[{idx}:v]format=rgba,fade=in:st={a:.3f}:d=0.3:alpha=1,fade=out:st={b - 0.3:.3f}:d=0.3:alpha=1[c{k}]')
        chain.append(f"[{last}][c{k}]overlay=0:0:enable='between(t,{a:.3f},{b:.3f})'[o{k}]")
        last = f'o{k}'
    master = WORK / 'film-master.mp4'
    run([*inputs, '-filter_complex', ';'.join(chain), '-map', f'[{last}]', '-t', f'{total:.3f}',
         '-c:v', 'libx264', '-crf', 8, '-preset', 'medium', '-pix_fmt', 'yuv420p', master])
    return master


def pick_round2(rid: str, picks: dict) -> Path | None:
    letter = picks.get('round2', {}).get(rid)
    return GEN / f'{rid}-{letter}.mp4' if letter else None


def encode(master: Path) -> None:
    """Two-pass to about 5.5 MB for a film of about 50 s; no audio track at all."""
    OUT.mkdir(parents=True, exist_ok=True)
    secs = duration(master)
    kbps = int(5.5 * 8 * 1024 / secs) - 10
    log = WORK / 'pass'
    x264 = ['-c:v', 'libx264', '-preset', 'veryslow', '-tune', 'stillimage', '-b:v', f'{kbps}k', '-pix_fmt', 'yuv420p',
            '-profile:v', 'high', '-movflags', '+faststart', '-an', '-passlogfile', log]
    run(['-i', master, *x264, '-pass', 1, '-f', 'mp4', 'NUL' if Path('C:/').exists() else '/dev/null'])
    run(['-i', master, *x264, '-pass', 2, OUT / 'demo.mp4'])
    vp9 = ['-c:v', 'libvpx-vp9', '-b:v', f'{kbps}k', '-row-mt', 1, '-deadline', 'good', '-cpu-used', 2, '-an',
           '-passlogfile', log]
    run(['-i', master, *vp9, '-pass', 1, '-f', 'webm', 'NUL' if Path('C:/').exists() else '/dev/null'])
    run(['-i', master, *vp9, '-pass', 2, OUT / 'demo.webm'])
    # The poster is the film's first frame.
    run(['-i', master, '-frames:v', 1, '-q:v', 3, OUT / 'demo-poster.jpg'])
    run(['-i', OUT / 'demo-poster.jpg', '-c:v', 'libwebp', '-quality', 78, OUT / 'demo-poster.webp'])


def stills(picks: dict) -> None:
    """Each chosen still as AVIF with a WebP fallback, at the widths the page uses."""
    OUT.mkdir(parents=True, exist_ok=True)
    # the wide hero (hero-wide) is the film's opening frame and no longer a still of the page: the first screen is split (Sprint LC), so its files left public/landing
    plan = {'hero-tall': [900], 'feature-direction': [800],
            'feature-careers': [800], 'feature-cv': [800], 'feature-interview': [800]}
    for sid, widths in plan.items():
        src = GEN / f'{sid}-{picks[sid]}.png'
        if not src.exists():
            print('skip', sid, '(no pick yet)')
            continue
        crop = 'crop=iw*0.94:ih*0.94' if sid == 'hero-tall' else 'null'   # trims the thin frame line round hero-tall B
        for w in widths:
            name = f'{sid}-{w}'
            vf = f'{crop},scale={w}:-2:flags=lanczos'
            run(['-i', src, '-vf', vf, '-c:v', 'libaom-av1', '-still-picture', 1, '-crf', 28, '-cpu-used', 4,
                 '-pix_fmt', 'yuv420p', OUT / f'{name}.avif'])
            run(['-i', src, '-vf', vf, '-c:v', 'libwebp', '-quality', 74, OUT / f'{name}.webp'])


def og_image(picks: dict) -> None:
    """1200 x 630: the chosen background, the product name and the page title in its empty left half."""
    bg = Image.open(GEN / f"og-base-{picks['og-base']}.png").convert('RGB')
    r = max(1200 / bg.width, 630 / bg.height)
    bg = bg.resize((round(bg.width * r), round(bg.height * r)), Image.LANCZOS)
    left = (bg.width - 1200) // 2
    top = (bg.height - 630) // 2
    img = bg.crop((left, top, left + 1200, top + 630))
    d = ImageDraw.Draw(img)
    name = ImageFont.truetype(str(FONT), 76)
    name.set_variation_by_axes([700])
    line = ImageFont.truetype(str(FONT), 36)
    line.set_variation_by_axes([500])
    d.text((72, 220), 'TunzaCV', font=name, fill=(31, 28, 23))
    y = 320
    for words in ('Career guidance for', 'Kenyan university students'):
        d.text((74, y), words, font=line, fill=(93, 85, 73))
        y += 48
    img.save(OUT / 'og.jpg', quality=86, optimize=True, progressive=True)


def main() -> None:
    jobs = json.loads((HERE / 'jobs.json').read_text(encoding='utf-8'))
    picks = jobs['picks']
    master = film(picks, jobs['round_2'])
    encode(master)
    stills(picks)
    og_image(picks)
    for f in sorted(OUT.iterdir()):
        print(f'{f.name:32} {f.stat().st_size / 1024:8.0f} KB')


if __name__ == '__main__':
    main()
