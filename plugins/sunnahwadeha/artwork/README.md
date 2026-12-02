# Sunnah Wadeha service mark

Source: **https://sunnahwadeha.com/icons/apple-touch-icon.png**, declared by the official website's `apple-touch-icon` link. `website-icon.png` is the unchanged downloaded image, SHA-256 `eea27eaaa9cb387164ce3004e91d2a2438a6d4520901591825c2673989a8fc8a`.

The packaged icon preserves the official Arabic calligraphy and ornamental frame. The square cream matte is excluded; the black circular field becomes transparent and the original white/gold foreground becomes one tintable color with antialias coverage. No new calligraphy or substitute symbol is drawn. This prevents the opaque source from turning into a solid square under WizeStream's service-icon tinting.

Regenerate from the repository root with Python/Pillow:

```sh
python3 plugins/sunnahwadeha/artwork/render_icon.py
```

The renderer includes source-size and alpha/shape assertions. The PNG is checked in; normal Gradle builds need neither Pillow nor network access.

Artwork/branding remains owned by the website's respective rights holders. The site states that all rights are reserved; no redistribution grant is inferred from this public asset. It is not relabeled as original AGPL artwork. Review redistribution/branding permission before public release; the conversion script is separate AGPL provider code.
