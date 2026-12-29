"""Draw the launcher icon from simple shapes.

Run from the project folder:  python tools/make_icons.py

The mark: a deep green tile, the white strokes of a lens on a page, one amber
dot. The same shapes are in static/icons/logo.svg and in the Android vector
drawable, so the artwork is owned by the project.
"""

from pathlib import Path

from PIL import Image, ImageDraw

OUT = Path(__file__).parent.parent / "static" / "icons"
GREEN = (18, 59, 51, 255)
PAPER = (244, 239, 230, 255)
AMBER = (208, 138, 44, 255)

SS = 4  # supersample, then shrink for smooth edges


def draw_mark(size: int, inset: float = 0.0, background: bool = True) -> Image.Image:
    """Draw the mark at `size` pixels. inset is the free border for maskable."""
    canvas = size * SS
    image = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)

    pad = int(canvas * inset)
    box = [pad, pad, canvas - pad, canvas - pad]

    if background:
        radius = int((box[2] - box[0]) * 0.22)
        draw.rounded_rectangle(box, radius=radius, fill=GREEN)

    span = box[2] - box[0]

    def x(value: float) -> float:
        return box[0] + value / 40 * span

    def y(value: float) -> float:
        return box[1] + value / 40 * span

    stroke = max(2, int(3 / 40 * span))
    cap = stroke / 2

    draw.rounded_rectangle([x(16) - cap, y(12), x(16) + cap, y(28)], radius=cap, fill=PAPER)
    draw.rounded_rectangle([x(11) - cap, y(12) - cap, x(20.5), y(12) + cap], radius=cap, fill=PAPER)
    draw.arc([x(15.5), y(12), x(25.5), y(22)], start=270, end=90, fill=PAPER, width=stroke)
    draw.rounded_rectangle([x(16), y(22) - cap, x(20.5) + cap, y(22) + cap], radius=cap, fill=PAPER)
    r = 3.4 / 40 * span
    draw.ellipse([x(27) - r, y(27) - r, x(27) + r, y(27) + r], fill=AMBER)

    return image.resize((size, size), Image.LANCZOS)


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    draw_mark(512).save(OUT / "icon-512.png")
    draw_mark(192).save(OUT / "icon-192.png")
    draw_mark(512, inset=0.14).save(OUT / "icon-maskable-512.png")
    draw_mark(180, inset=0.06).save(OUT / "apple-touch-icon.png")
    draw_mark(32, inset=0.0).save(OUT / "favicon.png")
    print("Wrote PNG icons to", OUT)

    # Android raster launcher icons, only needed if the vector is replaced.
    res = Path(__file__).parent.parent / "android" / "app" / "src" / "main" / "res"
    if res.exists():
        densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
        for name, px in densities.items():
            folder = res / f"mipmap-{name}"
            folder.mkdir(parents=True, exist_ok=True)
            draw_mark(px).save(folder / "ic_launcher.png")
            draw_mark(px).save(folder / "ic_launcher_round.png")
        print("Wrote Android launcher icons to", res)


if __name__ == "__main__":
    main()
