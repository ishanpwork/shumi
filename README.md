<div align="center">

<a href="https://github.com/ishanpwork/shumi">
    <img src="./.github/assets/logo.png" alt="Shumi logo" title="Shumi logo" width="96"/>
</a>

# Shumi

### Smart, personal manga & webtoon reader for Android

[![GitHub release](https://img.shields.io/github/v/release/ishanpwork/shumi?label=Latest%20Release&labelColor=202644&color=E56A3C)](https://github.com/ishanpwork/shumi/releases/latest)
[![GitHub downloads](https://img.shields.io/github/downloads/ishanpwork/shumi/total?label=Downloads&labelColor=27303D&color=0D1117&logo=github&logoColor=FFFFFF)](https://github.com/ishanpwork/shumi/releases)
[![Build & Test](https://img.shields.io/github/actions/workflow/status/ishanpwork/shumi/build.yml?label=CI&labelColor=27303D)](https://github.com/ishanpwork/shumi/actions/workflows/build.yml)
[![License: Apache-2.0](https://img.shields.io/github/license/ishanpwork/shumi?labelColor=27303D&color=0877d2)](/LICENSE)

</div>

Shumi is an open-source Android manga and webtoon reader forked from [Mihon](https://github.com/mihonapp/mihon). It installs alongside Mihon (`app.mihon.shumiapp`) with its own in-app updater and adds personal discovery, automated library queue prioritization, gap-aware source migration, and privacy controls.

## Download

- **Latest Release APK:** [GitHub Releases](https://github.com/ishanpwork/shumi/releases/latest)
- **Side-by-side install:** Uses `app.mihon.shumiapp`, so you can install and run Shumi independently alongside Mihon.
- **In-app updates:** Notifies you when new releases are published on `ishanpwork/shumi`.

*Requires Android 8.0 (API 26) or higher.*

## What Shumi Adds

* **For You Discovery (AniList + Optional Gemini AI):** Taste-matched recommendations built from your library, reading history, and explicit likes/dislikes—with library, completed, and disliked entries filtered out. Optionally bring your own free Google AI Studio Gemini API key in **For You → Settings** for AI-assisted picks.
* **Smart Reading Queue & Priority Sort:** Organizes your library into `Now`, `Next`, `Later`, and `Caught Up` from the Library toolbar (`🕒`), lets you set `Now` (or any bucket) as your default Library view, and sorts queues by Smart Priority so active reads stay on top.
* **Gap-Aware Automated Migration:** Scores replacement sources by chapter completeness (penalizing missing chapter gaps), latest chapter recency, and title similarity, with 1-tap **Auto-migrate** and reliable batch migration.
* **Self-Maintaining Extensions & Streamlined Browse:** Tracks consecutive source failures (`SourceHealthTracker`), groups broken or orphaned extensions into a collapsible drawer, and guards against uninstalling extensions that still hold library titles.
* **Hidden / Locked Comics:** Hide individual titles from Library selection or the Manga menu to blur covers, mask titles after the first 3 characters, and require biometric/PIN app-lock authentication to open or unhide.
* **Mood-Switchable App Icons:** Choose between **Hamsa** and **Surya** icon presets in Dark, Light, and Duochrome styles under **Settings → Appearance → App icon**.
* **Smoother Webtoon Scrolling:** Cached page heights, expanded lookahead, eased strip decoding, and touch/fling stability improvements.

## Core Reader & Library Features

Inherited from [Mihon](https://github.com/mihonapp/mihon) and synced regularly with upstream:

* Local reading (`CBZ`, `CBR`, `EPUB`, folders) and configurable readers (pager, webtoon/long strip, dual page, experimental high-quality renderer).
* Tracker sync for [MangaBaka](https://mangabaka.org), [MyAnimeList](https://myanimelist.net/), [AniList](https://anilist.co/), [Kitsu](https://kitsu.app/), [MangaUpdates](https://mangaupdates.com), [Shikimori](https://shikimori.one), [Bangumi](https://bgm.tv/), and [Hikka](https://hikka.io/).
* Categories, scheduled library updates, local backups, and Material You / dynamic themes.

## Privacy

* Release builds disable Firebase Analytics/Crashlytics telemetry (`-Pinclude-telemetry=false`).
* Your optional Gemini API key is stored as a private preference on-device and excluded from backups.

## Contributing & Verification

Pull requests and bug reports are welcome via [GitHub Issues](https://github.com/ishanpwork/shumi/issues).
Before opening a PR, run `./gradlew check` (Spotless, ktlint, lint, unit tests, and SQLDelight migration checks) on JDK 21.

## Credits

Built on top of [Mihon](https://github.com/mihonapp/mihon) and the work of Tachiyomi & Mihon contributors.

## Disclaimer

The developer(s) of this application do not have any affiliation with the content providers available, and this application hosts zero content.

## License

<pre>
Copyright © 2015 Javier Tomás
Copyright © 2024 Mihon Open Source Project

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
</pre>
