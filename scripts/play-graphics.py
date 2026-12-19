#!/usr/bin/env python3
"""Play store graphics for the viewer, TV and Studio apps, in Gradle Play Publisher's layout.

For each app and each listing language (en-US, ar) it writes, under <module>/src/main/play/listings/<locale>/graphics/:
  icon/icon.png                       512 x 512: the app's launcher art, the same crop as its launcher icon
  feature-graphic/feature-graphic.png 1024 x 500: the app's name and one neutral line beside the lantern art
  tv-banner/tv-banner.png            1280 x 720 (TV only): the same layout at the TV banner's size

One visual system for the three apps: the Fanous lantern theme's dark colours (read from the vendored registry
design/.../fanous/FanousThemes.kt, never typed here), the owner's lantern art (art/app-icons/videos.png, the master
scripts/make-app-icons.swift crops the launcher icons from, with the same framings), and the app's name in the listing's
language: English for en-US, Arabic for ar (dir="rtl", so the text sits on the start side and the art on the end side).
Each app's name comes from its listing's title.txt. Chrome shapes the Arabic text (joining, lam-alef, marks).

Every output is an opaque RGB PNG: Play refuses a feature graphic or TV banner with an alpha channel.
./gradlew checkStoreListings checks each app has them at Play's sizes.

Needs macOS with Google Chrome (headless Chrome draws each graphic), like scripts/title-cards.py.
Usage: scripts/play-graphics.py [repo root]
"""
import base64
import html
import pathlib
import re
import struct
import subprocess
import sys
import tempfile
import zlib

ARGS = [a for a in sys.argv[1:] if not a.startswith("--")]
ROOT = pathlib.Path(ARGS[0] if ARGS else pathlib.Path(__file__).resolve().parent.parent)
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
ART = ROOT / "art/app-icons/videos.png"
LOCALES = {"en-US": "en", "ar": "ar"}

# Framings of art/app-icons/videos.png on its 512 grid (left, top, side), as `apps` in scripts/make-app-icons.swift:
# the viewer and TV launchers show the lit windows with the play button, Studio the whole lantern.
VIEWER_FRAME, STUDIO_FRAME = (115, 180, 300), (0, 0, 512)

# The feature graphic and TV banner show the whole lantern for every app (as the viewer's first feature graphic did);
# the 512 icon is the app's own launcher crop, so the listing icon and the installed icon match.
SHOWCASE = STUDIO_FRAME

# module: (launcher framing, English line, Arabic line). Neutral copy (CLAUDE.md "UI copy tone").
APPS = {
    "viewer-mobile": (VIEWER_FRAME, "Watch and share what matters to the Ummah", "شاهد وشارك ما يهمّ الأمة"),
    "viewer-tv": (VIEWER_FRAME, "Watch videos from channels on your TV", "شاهد مرئيات القنوات على شاشة التلفاز"),
    "studio-mobile": (STUDIO_FRAME, "Upload videos and manage your channel", "ارفع المرئيات وأدِر قناتك"),
}
TV_APPS = {"viewer-tv"}

FONTS = {
    "ar": '"SF Arabic", "Geeza Pro", sans-serif',
    "en": '"Helvetica Neue", Arial, sans-serif',
}


def fanous() -> dict[str, str]:
    """The lantern theme's dark palette from the vendored Fanous registry, as CSS hex colours."""
    source = (ROOT / "design/src/main/kotlin/net/alummahnow/fanous/FanousThemes.kt").read_text(encoding="utf-8")
    block = source.split("private fun lanternDark()", 1)[1].split("parts =", 1)[0]
    return {name: f"#{value.lower()}" for name, value in re.findall(r"(\w+) = rgba\(0x([0-9A-Fa-f]{6})\)", block)}


def art_box(frame: tuple[int, int, int], width: int, height: int, data_url: str) -> str:
    """CSS for a box of width x height showing the square framing (left, top, side on the 512 grid) of the art."""
    left, top, side = frame
    scale = width / side * 512
    return (f"background-image: url({data_url}); background-size: {scale:.2f}px {scale:.2f}px; "
            f"background-position: {-left * width / side:.2f}px {-top * height / side:.2f}px;")


PAGE = """<!doctype html>
<html lang="{lang}" dir="{dir}"><head><meta charset="utf-8"><style>
  html, body {{ margin: 0; width: {w}px; height: {h}px; overflow: hidden; background: {bg}; }}
  .canvas {{
    position: absolute; inset: 0; overflow: hidden;
    background:
      radial-gradient(circle at {glow_x}% 50%, {glow} 0, rgba(0, 0, 0, 0) {glow_r}%),
      linear-gradient({angle}deg, {hero} 0%, {bg} 70%);
  }}
  .text {{
    position: absolute; top: 0; bottom: 0; inset-inline-start: {pad}px; width: {text_w}px;
    display: flex; flex-direction: column; justify-content: center;
    font-family: {font}; color: {ink};
  }}
  .name {{ font-weight: 700; font-size: {name_px}px; line-height: 1.25; white-space: nowrap; }}
  .line {{ margin-top: {gap}px; font-size: {line_px}px; line-height: 1.45; color: {gold}; font-weight: 500; text-wrap: balance; }}
  .rule {{ margin-top: {gap}px; width: {rule_w}px; height: {rule_h}px; border-radius: 2px; background: {accent}; }}
  .art {{
    position: absolute; top: {art_top}px; inset-inline-end: {pad}px; width: {art}px; height: {art}px;
    border-radius: {radius}px; {art_css}
    box-shadow: 0 0 {halo}px rgba(255, 196, 107, 0.28);
  }}
</style></head>
<body><div class="canvas"><div class="art"></div>
<div class="text"><div class="name" id="n">{name}</div><div class="line">{line}</div><div class="rule"></div></div></div>
<script>
  // A long name shrinks to fit its column on one line.
  const box = document.querySelector('.text'), n = document.getElementById('n');
  let size = {name_px};
  while (n.scrollWidth > box.clientWidth && size > 20) {{ size -= 1; n.style.fontSize = size + 'px'; }}
</script></body></html>
"""


def graphic(width: int, height: int, lang: str, name: str, line: str, frame, colours, data_url: str) -> str:
    arabic = lang == "ar"
    unit = height / 500  # the feature graphic is the reference size; the TV banner scales it up
    pad, art = round(56 * unit), round(400 * unit)
    return PAGE.format(
        lang=lang, dir="rtl" if arabic else "ltr", w=width, h=height, font=FONTS[lang],
        bg=colours["background"], hero=colours["heroStart"], ink=colours["textPrimary"], gold=colours["primary"],
        accent=colours["link"],
        # The art's glow sits behind it, on the end side: right in English, left in Arabic.
        glow="rgba(255, 196, 107, 0.22)", glow_x=22 if arabic else 78, glow_r=45, angle=225 if arabic else 135,
        pad=pad, text_w=width - art - 3 * pad, art=art, art_top=(height - art) // 2, radius=round(36 * unit),
        halo=round(60 * unit), art_css=art_box(frame, art, art, data_url),
        # Arabic glyphs read smaller than Latin ones at the same size.
        name_px=round(54 * unit), line_px=round((28 if arabic else 25) * unit), gap=round(22 * unit), rule_w=round(90 * unit),
        rule_h=max(4, round(4 * unit)), name=html.escape(name), line=html.escape(line),
    )


def icon_page(frame, data_url: str) -> str:
    return (f'<!doctype html><html><head><style>html, body {{ margin: 0; width: 512px; height: 512px; overflow: hidden; }}'
            f'div {{ width: 512px; height: 512px; {art_box(frame, 512, 512, data_url)} }}</style></head>'
            f'<body><div></div></body></html>')


def render(page: str, width: int, height: int, out: pathlib.Path, work: pathlib.Path) -> None:
    src, png = work / "page.html", work / "shot.png"
    src.write_text(page, encoding="utf-8")
    subprocess.run(
        [
            CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--force-color-profile=srgb",
            "--force-device-scale-factor=1", f"--window-size={width},{height}", "--virtual-time-budget=2000",
            f"--screenshot={png}", src.as_uri(),
        ],
        check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(opaque_png(png.read_bytes(), width, height))


def opaque_png(data: bytes, width: int, height: int) -> bytes:
    """Re-encodes an 8-bit RGB or RGBA PNG as RGB without alpha (Play refuses alpha in a feature graphic)."""
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a PNG")
    pos, idat, header = 8, b"", None
    while pos < len(data):
        length, kind = struct.unpack(">I4s", data[pos:pos + 8])
        body = data[pos + 8:pos + 8 + length]
        if kind == b"IHDR":
            header = struct.unpack(">IIBBBBB", body)
        elif kind == b"IDAT":
            idat += body
        pos += 12 + length
    w, h, depth, colour, _, _, interlace = header
    if (w, h) != (width, height) or depth != 8 or colour not in (2, 6) or interlace:
        raise ValueError(f"unexpected PNG {w}x{h} depth {depth} colour {colour} interlace {interlace}")
    bpp = 4 if colour == 6 else 3
    raw, stride = zlib.decompress(idat), w * bpp
    rows, prev, i = [], bytearray(stride), 0
    for _ in range(h):
        kind, line = raw[i], bytearray(raw[i + 1:i + 1 + stride])
        i += 1 + stride
        for x in range(stride):
            a = line[x - bpp] if x >= bpp else 0
            b, c = prev[x], prev[x - bpp] if x >= bpp else 0
            if kind == 1:
                line[x] = (line[x] + a) & 0xFF
            elif kind == 2:
                line[x] = (line[x] + b) & 0xFF
            elif kind == 3:
                line[x] = (line[x] + (a + b) // 2) & 0xFF
            elif kind == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 0xFF
        rows.append(line)
        prev = line
    out = bytearray()
    prev_rgb = bytearray(w * 3)
    for line in rows:
        rgb = bytearray(line) if bpp == 3 else bytearray(b for j, b in enumerate(line) if j % 4 != 3)
        # Filter "up": smaller files than none for these gradients.
        out.append(2)
        out += bytes((rgb[x] - prev_rgb[x]) & 0xFF for x in range(len(rgb)))
        prev_rgb = rgb

    def chunk(kind: bytes, body: bytes) -> bytes:
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body) & 0xFFFFFFFF)

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(bytes(out), 9)) + chunk(b"IEND", b""))


def main() -> None:
    colours = fanous()
    data_url = "data:image/png;base64," + base64.b64encode(ART.read_bytes()).decode()
    count = 0
    with tempfile.TemporaryDirectory() as tmp:
        work = pathlib.Path(tmp)
        for module, (frame, line_en, line_ar) in APPS.items():
            listings = ROOT / module / "src/main/play/listings"
            for locale, lang in LOCALES.items():
                graphics = listings / locale / "graphics"
                name = (listings / locale / "title.txt").read_text(encoding="utf-8").strip()
                line = line_ar if lang == "ar" else line_en
                render(icon_page(frame, data_url), 512, 512, graphics / "icon/icon.png", work)
                render(graphic(1024, 500, lang, name, line, SHOWCASE, colours, data_url), 1024, 500,
                       graphics / "feature-graphic/feature-graphic.png", work)
                count += 2
                if module in TV_APPS:
                    render(graphic(1280, 720, lang, name, line, SHOWCASE, colours, data_url), 1280, 720,
                           graphics / "tv-banner/tv-banner.png", work)
                    count += 1
    print(f"{count} Play graphics for {', '.join(APPS)}")


if __name__ == "__main__":
    main()
