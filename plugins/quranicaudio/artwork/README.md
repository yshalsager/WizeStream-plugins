# QuranicAudio website icon

Source: **https://quranicaudio.com/favicon.svg**, also used as the website's header logo. `website-favicon.svg` is the unchanged downloaded source (SHA-256 `afa83662e89d6d15878cc0eb6d9fa8b9eadea3304cf1aa68e1f5fe87cac72e48`). Artwork/branding ownership remains with the website's respective rights holders; no upstream license notice was supplied, and these assets are not relabeled as original AGPL artwork. Review applicable redistribution/branding terms before public distribution.

`service-icon.svg` preserves the website's original paths. It removes the solid brown background, makes the orange ornament monochrome, and uses the original lettering paths as transparent cutouts. This avoids WizeStream's service-icon tint turning the original opaque favicon into a solid block.

From `plugins/quranicaudio`, regenerate the packaged PNG with:

```sh
rsvg-convert -w 256 -h 256 -o src/main/resources/icon.png artwork/service-icon.svg
```

The PNG is checked in; normal builds need no SVG renderer. Content thumbnails/avatars use the website's native-decodable `https://quranicaudio.com/apple-touch-icon.png` rather than ICO. No custom book/audio logo is used.
