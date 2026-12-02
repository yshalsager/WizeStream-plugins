# SPDX-License-Identifier: AGPL-3.0-only
"""Preserve the official mark's geometry; turn its white speech bubble into a cutout."""
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parent
source = Image.open(root / 'website-logo.png').convert('RGBA')
assert source.size == (218, 57), 'Review the crop if the upstream artwork changes'
mark = source.crop((160, 0, 218, 58))
mask = Image.new('L', mark.size)
# Recover antialias coverage against white for the original blue and orange fills.
mask.putdata([
    round(a * max(0, min(1, (255 - r) / 235 if b > r else (255 - b) / 180)))
    for r, g, b, a in mark.getdata()
])
icon = Image.new('RGBA', (256, 256))
alpha = Image.new('L', icon.size)
alpha.paste(mask.resize((216, 216), Image.Resampling.LANCZOS), (20, 20))
icon.putalpha(alpha)
assert alpha.getextrema() == (0, 255)
assert alpha.getpixel((128, 128)) == 255, 'Keep the actual play triangle'
assert alpha.getpixel((90, 128)) == 0, 'Keep the speech-bubble interior transparent'
icon.save(root.parent / 'src/main/resources/icon.png')
