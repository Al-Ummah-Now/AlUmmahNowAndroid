#!/usr/bin/env python3
"""Generate the title-card thumbnails the screenshot fixtures load ("fixture:thumbs/<name>.jpg").

Each fixture video gets two cards, one per language, so a frame only ever shows its own language:
  <name>.jpg     Arabic title (right-aligned, the glow behind it)
  <name>.en.jpg  English title (left-aligned, mirrored)
The fixture image loaders pick <name>.en.jpg when the composition's locale is not Arabic.

A card is a 16:9 gradient with a warm glow, the title at the top start edge and a short gold rule under it. The bottom
of the card stays empty: the duration badge sits in a bottom corner (bottom-end, so bottom-right in English and
bottom-left in Arabic). Long titles shrink, then wrap to two lines; they never reach the bottom half.

Titles and colours come from TITLES below; keep them in step with the test fakes (StudioLibrary.kt, feature-home,
feature-watch and feature-studio Fakes.kt, DesignScreenshotTest.kt).

The Admin review frames ("frames, flagged first") use the same card style: FRAMES below gives each fixture review video
(FixtureReviewService) a card per frame time, its title with the scene under it, written to
admin-mobile/src/test/resources/frames/<subject>-<second>.jpg and .en.jpg. The glow moves from frame to frame.

The viewer's Play store screenshots (viewer-mobile StoreScreenshots.kt) use STORE below: the same card with original
artwork behind the title (a masjid, a lantern, an eight-point star pattern, a crescent, dunes or a row of arches, all
drawn here as SVG: no photos, no faces), at 4x so a 10" tablet's player stays sharp. They are written to
viewer-mobile/src/test/resources/thumbs/<name>.jpg and .en.jpg; keep the titles in step with StoreCatalog.kt.

Needs macOS: headless Google Chrome draws each card and `sips` encodes the JPEG.
Usage: scripts/title-cards.py [repo root]           (every card)
       scripts/title-cards.py --frames [repo root]  (only the Admin review frames)
       scripts/title-cards.py --store [repo root]   (only the viewer's store-screenshot cards)
"""
import html
import pathlib
import shutil
import subprocess
import sys
import tempfile

ARGS = [a for a in sys.argv[1:] if not a.startswith("--")]
ROOT = pathlib.Path(ARGS[0] if ARGS else pathlib.Path(__file__).resolve().parent.parent)
MODULES = ["design", "feature-home", "feature-watch", "feature-studio", "studio-mobile"]
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"

# Layout size in CSS px; the card is zoomed by SCALE so the JPEG is sharp on tablet-size cards.
WIDTH, HEIGHT, SCALE = 400, 225, 2
JPEG_QUALITY = 86

# name: (English title, Arabic title, top-start colour, bottom-end colour)
TITLES = {
    "fiqh": ("Fiqh of Prayer", "فقه الصلاة", "#251e18", "#6a532b"),
    "kahf": ("Surat Al-Kahf recitation", "تلاوة سورة الكهف", "#0b2546", "#235c6f"),
    "kahf1": ("Tafsir of Surah Al-Kahf, part 1", "تفسير سورة الكهف، الجزء الأول", "#102842", "#3a4f60"),
    "kahf2": ("Tafsir of Surah Al-Kahf, part 2", "تفسير سورة الكهف، الجزء الثاني", "#13233c", "#464267"),
    "khutbah": ("Friday khutbah: patience", "خطبة الجمعة: الصبر", "#0e322e", "#465a35"),
    "patience": ("Patience in hardship", "الصبر عند الشدائد", "#142d29", "#555f46"),
    "ramadan": ("Ramadan reminders", "تذكيرات رمضان", "#1f1633", "#774522"),
    "reminder": ("Ramadan reminder", "تذكير رمضان", "#2d1b29", "#805329"),
    "seerah": ("Seerah overview", "نظرة عامة على السيرة", "#191f39", "#5b3f29"),
    "tafsir": ("Introduction to Tafsir", "مقدمة في التفسير", "#0b2a3c", "#26403d"),
}

# subject: (English title, Arabic title, top-start colour, bottom-end colour, [(second, English scene, Arabic scene)])
FRAMES = {
    "v-nsfw": ("Evening market walk", "جولة في سوق المساء", "#1d1a2e", "#6b4a2a", [
        (0, "Market gate", "بوابة السوق"), (90, "Spice stalls", "أكشاك التوابل"), (195, "Crowded lane", "زقاق مزدحم"),
        (285, "Lantern shop", "محل الفوانيس"),
    ]),
    "v-risk": ("Charity drive update", "آخر أخبار حملة التبرعات", "#10283a", "#3f5a3a", [
        (0, "This month's work", "عمل هذا الشهر"), (60, "Food parcels", "السلال الغذائية"), (128, "How to donate", "طريقة التبرع"),
        (190, "Winter appeal", "حملة الشتاء"),
    ]),
    "v-conflict": ("Ramadan recipes", "وصفات رمضان", "#2a1a1c", "#7a4a24", [
        (0, "Ingredients", "المكونات"), (180, "Lentil soup", "شوربة العدس"), (444, "Giveaway", "مسابقة"),
        (600, "Stuffed dates", "تمر محشو"),
    ]),
    "v-appeal": ("Debate night", "ليلة المناظرة", "#161c33", "#4b3a5e", [
        (0, "Opening", "الافتتاح"), (600, "First speaker", "المتحدث الأول"), (1297, "Heckling", "مقاطعة"),
        (2100, "Questions", "الأسئلة"),
    ]),
    "v-minor": ("Swimming for beginners", "تعلّم السباحة", "#0b2a3f", "#1f6070", [
        (0, "Warm-up", "الإحماء"), (72, "In the pool", "في المسبح"), (150, "Floating", "الطفو"),
        (240, "Breathing", "التنفس"),
    ]),
}

PAGE = """<!doctype html>
<html lang="{lang}" dir="{dir}"><head><meta charset="utf-8"><style>
  html, body {{ margin: 0; overflow: hidden; background: #000; }}
  .card {{
    position: absolute; left: 0; top: 0; width: {w}px; height: {h}px; zoom: {scale}; overflow: hidden;
    background:
      radial-gradient(circle at {glow_x}% 31%, rgba(214, 170, 88, 0.62) 0, rgba(214, 170, 88, 0.30) 22%, rgba(214, 170, 88, 0) 52%),
      linear-gradient({angle}deg, {c0} 0%, {c1} 100%);
  }}
  .title {{
    position: absolute; top: 14px; inset-inline: 30px;
    font-family: {font}; font-weight: 700; color: #f6e8c9; line-height: 1.28;
    text-shadow: 0 1px 2px rgba(0, 0, 0, 0.35);
    white-space: nowrap;
  }}
  .rule {{ display: block; width: 56px; height: 3px; margin-top: 12px; background: #e6a744; border-radius: 1.5px; }}
  .scene {{ display: block; margin-top: 14px; font-size: 20px; font-weight: 600; color: #f2dcae; }}
</style></head>
<body><div class="card">{art}<div class="title"><span id="t">{title}</span><span class="rule"></span>{scene}</div></div>
<script>
  // Shrink a long title to fit one line; below MIN it wraps to two lines instead.
  const box = document.querySelector('.title'), t = document.getElementById('t'), MAX = 29, MIN = 22, WRAP = 25;
  let size = MAX;
  t.style.fontSize = size + 'px';
  while (t.offsetWidth > box.clientWidth && size > MIN) {{ size -= 0.5; t.style.fontSize = size + 'px'; }}
  if (t.offsetWidth > box.clientWidth) {{ box.style.whiteSpace = 'normal'; t.style.fontSize = WRAP + 'px'; }}
</script></body></html>
"""

FONTS = {
    "ar": '"SF Arabic Rounded", "SF Arabic", "Geeza Pro", sans-serif',
    "en": '"Helvetica Neue", Arial, sans-serif',
}


def page(lang: str, title: str, c0: str, c1: str, scene: str = "", glow: int | None = None, art: str = "") -> str:
    arabic = lang == "ar"
    return PAGE.format(
        art=art,
        lang=lang,
        dir="rtl" if arabic else "ltr",
        w=WIDTH,
        h=HEIGHT,
        scale=SCALE,
        # The glow sits behind the title's start edge: right in Arabic, left in English.
        glow_x=glow if glow is not None else (72 if arabic else 28),
        angle=135 if arabic else 225,
        c0=c0,
        c1=c1,
        font=FONTS[lang],
        title=html.escape(title),
        scene=f'<span class="scene">{html.escape(scene)}</span>' if scene else "",
    )


def render(html_path: pathlib.Path, png: pathlib.Path, scale: int = SCALE) -> None:
    subprocess.run(
        [
            CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--force-color-profile=srgb",
            "--force-device-scale-factor=1", f"--window-size={WIDTH * scale},{HEIGHT * scale}",
            "--virtual-time-budget=2000", f"--screenshot={png}", html_path.as_uri(),
        ],
        check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )


def main() -> None:
    out = ROOT / MODULES[0] / "src/test/resources/thumbs"
    out.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        work = pathlib.Path(tmp)
        for name, (en, ar, c0, c1) in TITLES.items():
            for lang, title, suffix in (("ar", ar, ".jpg"), ("en", en, ".en.jpg")):
                src, png = work / f"{name}-{lang}.html", work / f"{name}-{lang}.png"
                src.write_text(page(lang, title, c0, c1), encoding="utf-8")
                render(src, png)
                subprocess.run(
                    ["sips", "-s", "format", "jpeg", "-s", "formatOptions", str(JPEG_QUALITY), str(png), "--out", str(out / f"{name}{suffix}")],
                    check=True, stdout=subprocess.DEVNULL,
                )
    for module in MODULES[1:]:
        dest = ROOT / module / "src/test/resources/thumbs"
        dest.mkdir(parents=True, exist_ok=True)
        for jpg in sorted(out.glob("*.jpg")):
            shutil.copyfile(jpg, dest / jpg.name)
    print(f"{len(TITLES) * 2} cards in {len(MODULES)} modules")
    frames()


def frames() -> None:
    out = ROOT / "admin-mobile/src/test/resources/frames"
    out.mkdir(parents=True, exist_ok=True)
    count = 0
    with tempfile.TemporaryDirectory() as tmp:
        work = pathlib.Path(tmp)
        for subject, (en, ar, c0, c1, scenes) in FRAMES.items():
            for i, (second, scene_en, scene_ar) in enumerate(scenes):
                for lang, title, scene, suffix in (("ar", ar, scene_ar, ".jpg"), ("en", en, scene_en, ".en.jpg")):
                    # The glow drifts across the frames of one video, so no two frames look the same.
                    glow = (80 - i * 15) if lang == "ar" else (20 + i * 15)
                    src, png = work / f"{subject}-{second}-{lang}.html", work / f"{subject}-{second}-{lang}.png"
                    src.write_text(page(lang, title, c0, c1, scene, glow), encoding="utf-8")
                    render(src, png)
                    subprocess.run(
                        ["sips", "-s", "format", "jpeg", "-s", "formatOptions", str(JPEG_QUALITY), str(png),
                         "--out", str(out / f"{subject}-{second}{suffix}")],
                        check=True, stdout=subprocess.DEVNULL,
                    )
                    count += 1
    print(f"{count} review frames in admin-mobile")



# The viewer's store screenshots: name: (English title, Arabic title, top-start colour, bottom-end colour, motif)
STORE = {
    "kahf": ("Surat Al-Kahf, full recitation", "سورة الكهف كاملة", "#0b2546", "#1f5a6b", "star"),
    "kinship": ("Friday khutbah: ties of kinship", "خطبة الجمعة: صلة الرحم", "#0e322e", "#3f5a33", "masjid"),
    "lanterns": ("Old Cairo's lantern market", "سوق الفوانيس في القاهرة القديمة", "#2a1730", "#8a4f22", "lantern"),
    "ramadan": ("Getting ready for Ramadan", "الاستعداد لرمضان", "#161a3a", "#4b3b6e", "crescent"),
    "hijrah": ("The story of the Hijrah", "قصة الهجرة", "#2b1d16", "#8c5a2b", "dunes"),
    "asr": ("Reflections on Surat Al-Asr", "تأملات في سورة العصر", "#10283a", "#2f5560", "arches"),
    "juzamma": ("Juz Amma, calm recitation", "جزء عمّ بتلاوة هادئة", "#0d2230", "#2d4b5e", "crescent"),
    "townmasjid": ("Building a masjid in a small town", "بناء مسجد في بلدة صغيرة", "#13283a", "#5c4a2c", "masjid"),
    "maghrib": ("Questions after Maghrib", "أسئلة بعد المغرب", "#1d1a2e", "#6b4a2a", "lantern"),
    "jumuah": ("Jumu'ah from Masjid Al-Huda", "الجمعة من مسجد الهدى", "#0f2c2a", "#4d5d36", "arches"),
    "hijrah2": ("The story of the Hijrah, part 2", "قصة الهجرة، الجزء الثاني", "#291a1a", "#7d4a2a", "dunes"),
}
STORE_SCALE = 4
# Posters for the players in the store screenshots: the card's artwork without the title, as a paused video frame shows.
STORE_FRAMES = ["kahf", "lanterns", "maghrib"]
GOLD = "#e6a744"


def motif(kind: str, full: bool = False) -> str:
    """The artwork behind a store card, drawn on the end half of a 400x225 card (English: right; mirrored for Arabic)."""
    shade, line, glow = "rgba(4, 10, 18, 0.42)", "rgba(240, 200, 120, 0.55)", "rgba(255, 196, 92, 0.85)"
    if kind == "masjid":
        return f"""
          <circle cx="300" cy="62" r="5" fill="none" stroke="{line}" stroke-width="2"/>
          <path d="M300 70 v10" stroke="{line}" stroke-width="2"/>
          <path d="M248 160 C248 110 300 92 300 80 C300 92 352 110 352 160 Z" fill="{shade}" stroke="{line}" stroke-width="1.5"/>
          <rect x="226" y="158" width="148" height="70" fill="{shade}" stroke="{line}" stroke-width="1.5"/>
          <path d="M214 228 V112 l6 -16 l6 16 V228 Z M374 228 V112 l6 -16 l6 16 V228 Z" fill="{shade}" stroke="{line}" stroke-width="1.5"/>
          <path d="M284 228 V196 a16 16 0 0 1 32 0 V228 Z" fill="{glow}" opacity="0.75"/>
          <path d="M244 192 a8 8 0 0 1 16 0 v14 h-16 Z M340 192 a8 8 0 0 1 16 0 v14 h-16 Z" fill="{glow}" opacity="0.55"/>"""
    if kind == "lantern":
        # Hung below the title line, so the cord never crosses a long title.
        return f"""<g transform="translate(66 52) scale(0.8)">
          <path d="M318 0 V34" stroke="{line}" stroke-width="1.5"/>
          <circle cx="318" cy="38" r="4" fill="none" stroke="{line}" stroke-width="1.5"/>
          <path d="M290 72 L318 42 L346 72 Z" fill="{shade}" stroke="{line}" stroke-width="1.5"/>
          <rect x="284" y="72" width="68" height="8" rx="2" fill="{shade}" stroke="{line}" stroke-width="1.5"/>
          <path d="M290 80 H346 L340 162 H296 Z" fill="{shade}" stroke="{line}" stroke-width="1.5"/>
          <path d="M306 150 V104 a12 14 0 0 1 24 0 V150 Z" fill="{glow}"/>
          <path d="M294 92 h6 v50 h-4 Z M342 92 h-6 v50 h4 Z" fill="{glow}" opacity="0.5"/>
          <path d="M296 162 H340 L330 178 H306 Z" fill="{shade}" stroke="{line}" stroke-width="1.5"/>
          <circle cx="318" cy="127" r="60" fill="url(#halo)"/></g>"""
    if kind == "star":
        star = "M0 -26 L7 -7 L26 0 L7 7 L0 26 L-7 7 L-26 0 L-7 -7 Z"
        square = "M-18 -18 H18 V18 H-18 Z"
        cells = []
        # A card tiles the end half below the title; a frame tiles the whole picture, fading out from the centre.
        rows, cols, x0, y0 = (6, 9, -26, -10) if full else (3, 4, 236, 100)
        for row in range(rows):
            for col in range(cols):
                x, y = x0 + col * 52 + (26 if row % 2 else 0), y0 + row * 52
                cells.append(f'<g transform="translate({x} {y})"><path d="{square}" transform="rotate(45)" fill="none" '
                             f'stroke="{line}" stroke-width="1.2"/><path d="{square}" fill="none" stroke="{line}" '
                             f'stroke-width="1.2"/><path d="{star}" fill="{glow}" opacity="0.18"/></g>')
        return f'<g mask="url(#{"spot" if full else "fade"})">{"".join(cells)}</g>'
    if kind == "crescent":
        stars = "".join(f'<circle cx="{x}" cy="{y}" r="{r}" fill="#f6e8c9" opacity="{o}"/>' for x, y, r, o in
                        [(236, 120, 1.6, 0.8), (262, 178, 1.2, 0.6), (372, 150, 1.8, 0.8), (380, 44, 1.2, 0.6), (250, 70, 1, 0.5),
                         (352, 200, 1.4, 0.7)])
        return f"""
          <circle cx="310" cy="112" r="70" fill="url(#halo)"/>
          <path d="M330 58 A56 56 0 1 0 330 166 A44 44 0 1 1 330 58 Z" fill="{glow}" opacity="0.9"/>
          <path d="M352 88 l3 8 l8 3 l-8 3 l-3 8 l-3 -8 l-8 -3 l8 -3 Z" fill="#f6e8c9"/>{stars}"""
    if kind == "dunes":
        return f"""
          <circle cx="320" cy="118" r="30" fill="{glow}" opacity="0.85"/>
          <circle cx="320" cy="118" r="70" fill="url(#halo)"/>
          <path d="M180 170 C240 140 290 150 330 160 C360 168 380 158 400 150 V225 H180 Z" fill="rgba(60, 32, 14, 0.55)"/>
          <path d="M200 196 C250 172 300 178 340 190 C370 198 390 190 400 186 V225 H200 Z" fill="rgba(30, 16, 8, 0.6)"/>
          <path d="M262 150 l4 -10 l4 10 M274 152 l3 -7 l3 7" stroke="{line}" stroke-width="1.5" fill="none"/>"""
    if kind == "arches":
        arches = "".join(f'<path d="M{x} 225 V150 Q{x} 112 {x + 24} 100 Q{x + 48} 112 {x + 48} 150 V225" fill="{shade}" '
                         f'stroke="{line}" stroke-width="1.5"/><path d="M{x + 14} 225 V160 Q{x + 14} 136 {x + 24} 128 '
                         f'Q{x + 34} 136 {x + 34} 160 V225 Z" fill="{glow}" opacity="0.35"/>' for x in (206, 254, 302, 350))
        return f'<circle cx="300" cy="150" r="90" fill="url(#halo)"/>{arches}'
    raise ValueError(kind)


def art(kind: str, arabic: bool, frame: bool = False) -> str:
    # A frame centres the artwork a little larger; a card keeps it on the end side, away from the title.
    # A lantern hangs near the end edge of a frame, clear of the player's play and skip buttons.
    centred = ' transform="translate(34 -10)"' if kind == "lantern" else ' transform="translate(-145 -49) scale(1.15)"'
    mirror = centred if frame else ' transform="translate(400 0) scale(-1 1)"' if arabic else ""
    body = motif(kind, full=True) if frame and kind == "star" else f"<g{mirror}>{motif(kind)}</g>"
    return f"""<svg viewBox="0 0 400 225" width="400" height="225" style="position:absolute;left:0;top:0">
      <defs>
        <radialGradient id="halo"><stop offset="0" stop-color="rgba(255, 196, 92, 0.45)"/>
          <stop offset="1" stop-color="rgba(255, 196, 92, 0)"/></radialGradient>
        <linearGradient id="fadeg" x1="0" x2="1"><stop offset="0.45" stop-color="#000"/><stop offset="0.85" stop-color="#fff"/></linearGradient>
        <mask id="fade"><rect width="400" height="225" fill="url(#fadeg)"/></mask>
        <radialGradient id="spotg"><stop offset="0.2" stop-color="#fff"/><stop offset="1" stop-color="#000"/></radialGradient>
        <mask id="spot"><rect width="400" height="225" fill="url(#spotg)"/></mask>
      </defs>
      {body}</svg>"""


def store() -> None:
    out = ROOT / "viewer-mobile/src/test/resources/thumbs"
    out.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        work = pathlib.Path(tmp)
        for name, (en, ar, c0, c1, kind) in STORE.items():
            for lang, title, suffix in (("ar", ar, ".jpg"), ("en", en, ".en.jpg")):
                src, png = work / f"{name}-{lang}.html", work / f"{name}-{lang}.png"
                html_text = page(lang, title, c0, c1, art=art(kind, lang == "ar")).replace(f"zoom: {SCALE}", f"zoom: {STORE_SCALE}")
                src.write_text(html_text, encoding="utf-8")
                render(src, png, STORE_SCALE)
                subprocess.run(
                    ["sips", "-s", "format", "jpeg", "-s", "formatOptions", "82", str(png), "--out", str(out / f"{name}{suffix}")],
                    check=True, stdout=subprocess.DEVNULL,
                )
        for name in STORE_FRAMES:
            en, ar, c0, c1, kind = STORE[name]
            for lang, suffix in (("ar", ".jpg"), ("en", ".en.jpg")):
                src, png = work / f"{name}-frame-{lang}.html", work / f"{name}-frame-{lang}.png"
                html_text = page(lang, "", c0, c1, glow=50, art=art(kind, False, frame=True))
                html_text = html_text.replace(f"zoom: {SCALE}", f"zoom: {STORE_SCALE}").replace("</style>", ".title { display: none; }</style>")
                src.write_text(html_text, encoding="utf-8")
                render(src, png, STORE_SCALE)
                subprocess.run(
                    ["sips", "-s", "format", "jpeg", "-s", "formatOptions", "82", str(png), "--out", str(out / f"{name}-frame{suffix}")],
                    check=True, stdout=subprocess.DEVNULL,
                )
    print(f"{(len(STORE) + len(STORE_FRAMES)) * 2} store cards and frames in viewer-mobile")


if __name__ == "__main__":
    if "--frames" in sys.argv:
        frames()
    elif "--store" in sys.argv:
        store()
    else:
        main()
