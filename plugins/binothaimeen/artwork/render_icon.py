# SPDX-License-Identifier: AGPL-3.0-only
"""Preserve the official book mark and lettering cutouts without its white matte."""
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parent
source = Image.open(root / 'website-icon.png').convert('RGBA')
assert source.size == (192, 192), 'Review the extraction if the official icon changes'
alpha = Image.new('L', source.size)
alpha.putdata([round(a * max(0, min(1, (255 - max(r, g, b)) / 158))) for r, g, b, a in source.getdata()])
assert alpha.getextrema() == (0, 255)
assert 5000 < sum(v > 200 for v in alpha.getdata()) < 15000
mark = alpha.crop(alpha.getbbox())
scale = min(216 / mark.width, 216 / mark.height)
mark = mark.resize((round(mark.width * scale), round(mark.height * scale)), Image.Resampling.LANCZOS)
canvas = Image.new('L', (256, 256))
canvas.paste(mark, ((256 - mark.width) // 2, (256 - mark.height) // 2))
icon = Image.new('RGBA', canvas.size)
icon.putalpha(canvas)
icon.save(root.parent / 'src/main/resources/icon.png')
