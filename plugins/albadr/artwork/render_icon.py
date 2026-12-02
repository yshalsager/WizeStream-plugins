# SPDX-License-Identifier: AGPL-3.0-only
"""Extract the original البدر calligraphy, without redrawing or stretching its letters."""
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parent
source = Image.open(root / 'website-logo.png').convert('RGBA')
assert source.size == (445, 132), 'Review the crop if the official wordmark changes'
mark = source.crop((8, 40, 101, 113))
alpha = Image.new('L', mark.size)
# The source has white lettering and a dark shadow; do not turn the shadow opaque.
alpha.putdata([round(a * max(r, g, b) / 255) for r, g, b, a in mark.getdata()])
bounds = alpha.getbbox()
assert bounds is not None and 75 <= bounds[2] - bounds[0] <= 90
alpha = alpha.crop(bounds)
scale = min(216 / alpha.width, 216 / alpha.height)
alpha = alpha.resize((round(alpha.width * scale), round(alpha.height * scale)), Image.Resampling.LANCZOS)
canvas = Image.new('L', (256, 256))
canvas.paste(alpha, ((256 - alpha.width) // 2, (256 - alpha.height) // 2))
assert canvas.getextrema() == (0, 255)
assert 2000 < sum(v > 200 for v in canvas.getdata()) < 16000, 'Preserve lettering, not a solid rectangle'
icon = Image.new('RGBA', canvas.size)
icon.putalpha(canvas)
icon.save(root.parent / 'src/main/resources/icon.png')
