"""
The four real screens of the platform that the landing page lays over its drawings (Decision 159, the second landing release).

Each is the content column of one of Sprint LA's captures in `screens/` (the Warm look, light, 1275 px wide, on the demo account "Demo Debby", which is
Muiyuro's own account used with his permission): the sidebar and the account's initials are cropped out, so no name is in any of them. They are written
as AVIF with a WebP of the same name for the page's <picture>, into ../public/landing/.

    python make_screens.py

Needs Pillow with AVIF and WebP (`pip install pillow`). Run it from this folder.
"""
from pathlib import Path

from PIL import Image

HERE = Path(__file__).parent
SCREENS = HERE / "screens"
OUT = HERE.parent / "public" / "landing"

# name on the page -> (capture, crop box left, top, right, bottom)
CROPS = {
    "direction": ("d05-interest-sayback.jpg", (190, 60, 940, 615)),
    "careers": ("d06-careers-list.jpg", (190, 80, 940, 615)),
    "cv": ("d11-cv-shows.jpg", (190, 60, 940, 615)),
    "interview": ("d15-interview-feedback.jpg", (190, 78, 940, 615)),
}


def main() -> None:
    for name, (capture, box) in CROPS.items():
        image = Image.open(SCREENS / capture).convert("RGB").crop(box)
        width, height = image.size
        stem = OUT / f"screen-{name}-{width}"
        image.save(f"{stem}.webp", "WEBP", quality=80, method=6)
        image.save(f"{stem}.avif", "AVIF", quality=58, speed=4)
        print(f"screen-{name}-{width}: {width} x {height}, webp {Path(f'{stem}.webp').stat().st_size // 1024} KB, avif {Path(f'{stem}.avif').stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
