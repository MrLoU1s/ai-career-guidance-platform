"""Build the film's source frames (Sprint LA, Decision 159).

Each shot of the film starts and ends on a real screen of the demo account:
  - the start frame is the whole capture as a window card on a sand canvas (1280 x 720);
  - the end frame is where the push-in lands: a sharp close capture (the page itself drawn at 1.7-2x in Chrome) where one exists,
    else a 16:9 crop of the capture, scaled to 1280 x 720.
Higgsfield animates between the two real frames, so the interface text it shows is the platform's own.

Run: python build_frames.py   (from frontend/landing-source; writes frames/)
"""

from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

HERE = Path(__file__).parent
SCREENS = HERE / 'screens'
OUT = HERE / 'frames'
W, H = 1280, 720

# The Warm look's light values (palettes.css, warm-light).
FILL = (0xE6, 0xE0, 0xD4)  # --theme-fill
GROUPED = (0xF2, 0xEE, 0xE6)  # --theme-grouped
SEPARATOR = (0xDD, 0xD5, 0xC6)  # --theme-separator

# shot id: (capture, close capture or None, crop box in capture pixels for the end frame when there is no close capture)
SHOTS = {
    's01-matatu': ('d02-interest-matatu.jpg', 'd02-interest-matatu-close.jpg', None),
    's02-written': ('d04-interest-written.jpg', None, (160, 140, 969)),
    's03-sayback': ('d05-interest-sayback.jpg', None, (190, 138, 954)),
    's04-careers': ('d06-careers-list.jpg', None, (190, 100, 930)),
    's05-enter': ('d08-career-enter-kenya.jpg', None, (575, 302, 1060)),
    's06-beyond': ('d09-careers-beyond.jpg', None, (195, 60, 935)),
    's07-cv-setup': ('d10-cv-setup.jpg', None, (210, 218, 915)),
    's08-cv-shows': ('d11-cv-shows.jpg', None, (205, 75, 925)),
    's09-cv-project': ('d12-cv-project.jpg', None, (205, 80, 925)),
    's10-question': ('d14-interview-question.jpg', None, (195, 70, 940)),
    's11-feedback': ('d15-interview-feedback.jpg', None, (200, 80, 930)),
}


def canvas() -> Image.Image:
    """Sand, a touch lighter in the middle so the card sits in light."""
    base = Image.new('RGB', (W, H), FILL)
    glow = Image.new('L', (W, H), 0)
    ImageDraw.Draw(glow).ellipse((-200, -260, W + 200, H + 140), fill=150)
    glow = glow.filter(ImageFilter.GaussianBlur(160))
    return Image.composite(Image.new('RGB', (W, H), GROUPED), base, glow)


def card(capture: Image.Image) -> Image.Image:
    """The capture as a window card: rounded, a hairline edge, a soft shadow (the float shadow's spirit, on the canvas only)."""
    cw = 1180
    ch = round(capture.height * cw / capture.width)
    shot = capture.resize((cw, ch), Image.LANCZOS)
    x, y = (W - cw) // 2, (H - ch) // 2
    out = canvas()
    shadow = Image.new('L', (W, H), 0)
    ImageDraw.Draw(shadow).rounded_rectangle((x, y + 14, x + cw, y + ch + 14), 18, fill=70)
    shadow = shadow.filter(ImageFilter.GaussianBlur(22))
    out = Image.composite(Image.new('RGB', (W, H), (60, 48, 30)), out, shadow)
    mask = Image.new('L', (cw, ch), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, cw - 1, ch - 1), 16, fill=255)
    out.paste(shot, (x, y), mask)
    ImageDraw.Draw(out).rounded_rectangle((x, y, x + cw - 1, y + ch - 1), 16, outline=SEPARATOR, width=1)
    return out


def close_from_capture(close: Image.Image) -> Image.Image:
    """A close capture (1275 x 615, already drawn large by the browser) cut to 16:9 from its left, where the content starts,
    below the clipped heading and above the stray horizontal scrollbar."""
    top, bottom = 40, 580
    cw = round((bottom - top) * 16 / 9)
    return close.crop((0, top, cw, bottom)).resize((W, H), Image.LANCZOS)


def clean(capture: Image.Image) -> Image.Image:
    """Paint the browser's scrollbar column (and any pointer parked on it) with the page's own margin beside it."""
    out = capture.copy()
    edge = out.crop((1250, 0, 1256, out.height)).resize((out.width - 1256, out.height))
    out.paste(edge, (1256, 0))
    return out


def close_from_crop(capture: Image.Image, box: tuple) -> Image.Image:
    x0, y0, x1 = box
    h = round((x1 - x0) * 9 / 16)
    y0 = min(y0, capture.height - h)
    return capture.crop((x0, y0, x1, y0 + h)).resize((W, H), Image.LANCZOS)


def main() -> None:
    OUT.mkdir(exist_ok=True)
    for sid, (cap, close, box) in SHOTS.items():
        capture = clean(Image.open(SCREENS / cap).convert('RGB'))
        card(capture).save(OUT / f'{sid}-start.png')
        end = close_from_capture(Image.open(SCREENS / close).convert('RGB')) if close else close_from_crop(capture, box)
        end.save(OUT / f'{sid}-end.png')
        print(sid, 'ok')


if __name__ == '__main__':
    main()
