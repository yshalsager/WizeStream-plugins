# SPDX-License-Identifier: AGPL-3.0-only
from pathlib import Path

from PIL import Image

root = Path(__file__).resolve().parent
wordmark = Image.open(root / 'official-header.png').convert('RGB').crop((816, 26, 1148, 163))
alpha = Image.new('L', wordmark.size)
# Isolate the blue calligraphy from the pale header background.
alpha.putdata([max(0, min(255, (145 - g) * 9)) if b > r + 22 else 0 for r, g, b in wordmark.getdata()])
alpha.thumbnail((232, 232), Image.Resampling.LANCZOS)
mask = Image.new('L', (256, 256))
mask.paste(alpha, ((256 - alpha.width) // 2, (256 - alpha.height) // 2))
icon = Image.new('RGBA', mask.size)
icon.putalpha(mask)
icon.save(root.parent / 'src/main/resources/icon.png')
