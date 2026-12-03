# WizeStream plugin catalog

This repository provides a signed catalog of independent plugins for [WizeStream](https://github.com/wizdom13/WizeStream). Add the catalog once, then install or update only the plugins you want.

## Install

1. In WizeStream, add this repository:

   ```text
   https://github.com/yshalsager/WizeStream-plugins/releases/latest/download/index.json
   ```
2. Install the plugins you want from the catalog.
3. Restart WizeStream after installing or updating plugins.

Requires **WizeStream 1.56.0 or newer** and **Android 7.0 / API 24 or newer**. The catalog is public; no account or API key is needed to add it. Each plugin is packaged and updated independently. The release tag (currently [`v0.2.1`](https://github.com/yshalsager/WizeStream-plugins/releases/tag/v0.2.1)) identifies a catalog snapshot, not a shared plugin version.

## Available plugins

The latest catalog contains these 14 plugins:

| Plugin | Content |
| --- | --- |
| [QuranicAudio](plugins/quranicaudio/README.md) | Quran recitations, reciter channels, surah feeds and playlists. |
| Faqieh | Islamic talks and lessons, including audio, video, topic feeds and transcript search. |
| [Tilawat Al Haramain](plugins/tilawatalharamain/README.md) | Makkah and Madinah recitations, collections and mosque recordings. |
| [Shawared](plugins/shawared/README.md) | Arabic poetry recordings, poets, reciters and timed text. |
| [MP3Quran](plugins/mp3quran/README.md) | Recitations, radios, tafsir, videos and live-TV listings. |
| [Sunnah Wadeha](plugins/sunnahwadeha/README.md) | Public archived lessons, series and lecture playlists. |
| [AlBadr](plugins/albadr/README.md) | Sheikh Abdulrazzaq Al-Badr's audio library, lessons and series. |
| [Ibn Uthaymeen](plugins/binothaimeen/README.md) | Lessons, lectures, fatwas and browsable audio collections. |
| [Bin Baz](plugins/binbaz/README.md) | Lessons, fatwas, books and audio series. |
| [Kalelm (كنوز العلم)](plugins/kalelm/README.md) | Lectures and archive content from Kalelm and DrosUAE. |
| [Quranpedia (الموسوعة القرآنية)](plugins/quranpedia/README.md) | Whole-surah recitations by Quranpedia reciters. |
| [DrosQ8 (دروس الكويت)](plugins/drosq8/README.md) | Lessons, nested audio collections and playlists. |
| [Saleh Al Sheikh (صالح آل الشيخ)](plugins/salehaf/README.md) | Lectures, sermons and recorded fatwas. |
| [Al-Khudheir (عبد الكريم الخضير)](plugins/shkhudheir/README.md) | Series, lessons and recorded fatwas. |

**Alukah is an experimental prototype and is not included in the catalog.** Some streams or listings may be unavailable when the source website is unavailable or changes.

## Source and licenses

Plugins are open source under **AGPL-3.0-only**. Attribution, notices, and corresponding-source information are in [`NOTICE.md`](NOTICE.md). Provider content and artwork may have separate terms; consult the provider documentation and original sources before redistribution.

## Contributing

This repository also contains the plugin source and build tooling. See [`DEVELOPMENT.md`](DEVELOPMENT.md) for build and test instructions, and [`PORTING_PLAN.md`](PORTING_PLAN.md) for project status and remaining provider work. Please report issues through the repository's [issue tracker](https://github.com/yshalsager/WizeStream-plugins/issues).
