# AlBadr service mark

Source: **https://www.al-badr.net/assets/images/logo-albadr.png**, referenced by the official website's header. `website-logo.png` is the unchanged downloaded wordmark, SHA-256 `e35576199e19d928a8220f85ab3fd91003e651aedb9393556608f3c4d912d08d`. It is byte-identical to the existing Grayjay plugin's source logo. The website's declared `/favicon.ico` returned 404 during this correction, so it was not used.

The full header reads **الموقع الرسمي — عبد الرزاق بن عبد المحسن البدر** and is too wide for a small square service selector. The packaged icon extracts the existing **البدر** word from that original calligraphy; no letters or substitute mark are redrawn. The dark shadow is removed, letter proportions are preserved, and the foreground is centered on a transparent 256 × 256 canvas with padding. WizeStream applies the final light/dark theme tint.

Regenerate from the repository root with Python/Pillow:

```sh
python3 plugins/albadr/artwork/render_icon.py
```

The renderer includes source-size and alpha/shape assertions. The PNG is checked in; normal Gradle builds need neither Pillow nor network access.

Artwork/branding remains owned by the website's respective rights holders. No redistribution grant was supplied with this asset, and it is not relabeled as original AGPL artwork. Review redistribution/branding permission before public release; the conversion script is separate AGPL provider code.
