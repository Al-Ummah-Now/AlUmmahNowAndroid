#!/usr/bin/env python3
"""Copies the widgets' picker pictures from the recorded screenshots into the apps.

`previewImage` is what the widget picker shows before Android 15. WidgetScreenshotTest.pickerPictures draws them with the
apps' own code and example numbers; run this after "Record screenshots" changed them. Needs Pillow.
"""
from pathlib import Path

from PIL import Image

REPO = Path(__file__).resolve().parent.parent
MODULES = {"feature-studio": "studio_widget_preview_", "admin-mobile": "admin_widget_preview_"}
FOLDERS = {
    "en_light": "drawable-nodpi",
    "en_dark": "drawable-night-nodpi",
    "ar_light": "drawable-ar-nodpi",
    "ar_dark": "drawable-ar-night-nodpi",
}

for module, prefix in MODULES.items():
    for picture in sorted((REPO / module / "src/test/screenshots/widgets/picker").glob("*.png")):
        for look, folder in FOLDERS.items():
            if picture.stem.endswith(look):
                target = REPO / module / "src/main/res" / folder / f"{prefix}{picture.stem.removesuffix('_' + look)}.webp"
                target.parent.mkdir(parents=True, exist_ok=True)
                Image.open(picture).save(target, "WEBP", quality=90, method=6)
                print(target.relative_to(REPO))
