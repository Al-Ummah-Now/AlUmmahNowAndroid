# AlUmmahNowAndroid

تطبيقات الأمة الآن الأصلية لأندرويد، مكتوبة بـ Kotlin وJetpack Compose: تطبيق المشاهدة للهواتف والأجهزة اللوحية والقابلة للطي، وتطبيق TV لأندرويد تي في وFire TV (واجهته ما زالت مؤقتة)، وتطبيق الاستوديو، وتطبيق إداري للموظفين فقط. الإصدار الوحيد المنشور حتى الآن تجريبي وموقّع بمفتاح اختبار.

Al Ummah Now's native Android apps in Kotlin and Jetpack Compose, on Media3: the viewer for phones, tablets and foldables, a TV app for Android TV / Google TV and Fire TV, Studio for creators, and a staff-only Admin app. The logic shared with the other native apps (API client, sign-in, uploads, telemetry) comes from [AlUmmahNowCore](https://github.com/Al-Ummah-Now/AlUmmahNowCore) as an AAR.

- Site: [www.alummahnow.net](https://www.alummahnow.net) · Developer site: [alummahnow.dev](https://alummahnow.dev)
- Plan: [`docs/PLAN.md`](docs/PLAN.md) · Release and signing: [`docs/RELEASE.md`](docs/RELEASE.md) · Passkeys: [`docs/PASSKEYS.md`](docs/PASSKEYS.md) · Brands: [`docs/BRANDS.md`](docs/BRANDS.md) · Studio widgets: [`docs/STUDIO_WIDGETS.md`](docs/STUDIO_WIDGETS.md)

## What it builds

| App | Module | Application id | Where it goes |
|---|---|---|---|
| Al Ummah Now (viewer) | `viewer-mobile` | `net.alummahnow.app` | Google Play (internal testing once configured) |
| Al Ummah Now TV | `viewer-tv` | `net.alummahnow.tv` | Google Play and the Amazon Appstore (Fire TV) |
| Al Ummah Now Studio | `studio-mobile` | `net.alummahnow.studio` | GitHub Releases and Google Play |
| Al Ummah Now Admin (staff only) | `admin-mobile` | `net.alummahnow.admin` | Play internal testing only, never public |

Every app has `qa` and `prod` environment flavours; QA builds carry a `.qa` id suffix and install next to production. `viewer-tv` also has a `store` flavour, `google` or `amazon`. Minimum Android 8.0 (API 26); `compileSdk` and `targetSdk` 37.

The TV app's UI is still a placeholder: today it shows settings, support links and the diagnostics switch. It is built and packaged in CI like the other apps, and its Play listing stays off until the TV screens land.

## Downloads

Get Studio from the [releases page](https://github.com/Al-Ummah-Now/AlUmmahNowAndroid/releases). Every dated release is a full release pointing at production (`AlUmmahNowStudio-<v>.apk`; the `-qa.apk` beside it uses QA). Until the Play upload key exists, the APK is signed with the CI pre-release key: allow installs from that source. Google Play never accepts it, and it cannot update a copy installed from Play, or the other way round.

| File | What it is |
|---|---|
| `AlUmmahNowStudio-<v>.apk` | Studio against production |
| `AlUmmahNowStudio-<v>-qa.apk` | Studio against the QA environment |
| `AlUmmahNowStudio-<v>.aab` | the bundle for Play |
| `SHA256SUMS.txt` | checksums of the above |

There are no public APKs for the viewer, the TV app or Admin. The viewer and TV app reach testers through Play's internal testing track once the upload key and the Play service account exist; the Admin app is never published anywhere public. Every CI run also keeps QA debug and release-variant (R8) Studio APKs signed with that run's debug key as workflow artifacts, for quick testing.

## Features

**Viewer (phone, tablet, foldable)**. Browse as a guest or sign in to like, subscribe, save and comment.

- Home with rails of videos and a live rail, in English and Arabic with right-to-left layout, light and dark themes, and adaptive layouts for tablets and unfolded foldables.
- Watch page: Media3 HLS playback with quality selection, playback speed, subtitles, skip controls, picture in picture, playback that continues in the background with notification and lock-screen controls (`AunPlaybackService`), and Chromecast.
- Live: the list of live and upcoming streams, a live stream with the chat beside it, and premieres with a countdown. App Links for videos, Shorts and live streams open the matching page, once the server publishes the link file.
- Block a channel, with the blocked list in Settings. Settings for language, theme and the diagnostics switch (consent-gated crash and performance reports through Core). Help, contact, privacy and terms links.
- Eastern Arabic numerals (٠–٩) in every formatted number on Arabic screens, whatever the device region; English keeps 0–9.

**TV (Android TV / Google TV, Fire TV)**: the placeholder described above, with the same diagnostics switch and support links.

**Studio (phone, tablet)**

- Sign in through Al Ummah Now Auth in the browser (PKCE), or with a passkey (Android Credential Manager); several accounts with a switcher, a channel picker that lists only the channels you can upload to, and account deletion with a typed confirmation. A creator-terms gate pauses uploads until the terms are accepted.
- Upload: pick videos and set values for all (title pattern, description, category, language, visibility, playlists, tags); uploads run through Core's resumable engine in a background worker, with a foreground service on Android 13 and earlier and a user-initiated data transfer job on Android 14 and later, progress in a notification, and resume after a restart.
- Content: search over your videos, edit one, bulk edit, delete, and Recently deleted with restore. Held comments can be reviewed.
- Analytics: a daily chart and a table. The Upload tab and Analytics follow the account's tier features and are hidden when off.
- Editor: trim, concat and text overlays with Media3 Transformer, then send the export to upload.
- Play Integrity attestation on writes, once videos admin turns Android attestation on.
- Diagnostics, light and dark, right-to-left and large text throughout.

**Admin (staff only)**: sign in with SSO and a staff check, a device unlock on open, the review queue sorted by deadline, approve, reject, request changes and escalate with undo, and media that is only ever streamed, never stored, with `FLAG_SECURE` on every window. Play internal testing only.

## Build, run and test

Needs JDK 21 (CI uses Temurin 21) and an Android SDK. `aun-core` is resolved straight from the public AlUmmahNowCore GitHub release through an Ivy repository in `settings.gradle.kts`, so no GitHub Packages token is needed.

The commands CI runs (`.github/workflows/ci.yml`):

```sh
python3 scripts/check-display-format.py            # numbers go through :design format/ only
scripts/sync-fanous.sh --check                     # vendored theme registry matches fanous.lock
./gradlew ktlintCheck detekt lint checkStoreListings --continue
./gradlew -p build-logic :convention:test
./gradlew testDebugUnitTest testQaDebugUnitTest testQaGoogleDebugUnitTest -Proborazzi.test.verify=true --continue
./gradlew assembleDebug bundleRelease --max-workers=3 "-Dorg.gradle.jvmargs=-Xmx7g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8"
./gradlew :studio-mobile:assembleQaRelease :studio-mobile:assembleProdRelease -PaunDebugSignRelease=true
```

Unit tests run on the JVM with Robolectric, including the Roborazzi screenshot tests in English and Arabic, light and dark, phone, tablet and TV; goldens live in `*/src/test/screenshots` and were recorded on Linux (re-record with the **Record screenshots** workflow, not on macOS).

Instrumented tests run on an API 35 emulator in CI:

```sh
./gradlew :viewer-mobile:assembleQaDebug :viewer-mobile:assembleQaDebugAndroidTest :studio-mobile:assembleQaDebugAndroidTest :admin-mobile:assembleQaDebugAndroidTest :viewer-tv:assembleQaGoogleDebugAndroidTest
./scripts/ci-emulator.sh       # connected tests for viewer, Studio and Admin, then en/ar viewer screenshots
```

Locally:

```sh
./gradlew assembleDebug                          # every app × flavour
./gradlew :viewer-mobile:installQaDebug          # viewer against the QA API
./gradlew :viewer-mobile:connectedQaDebugAndroidTest   # needs a running emulator
```

The tests against the deployed QA environment (`scripts/qa-deployed-tests.sh`) are left out of PR and `main` CI. They run only as the release gate, `qa-e2e.yml`: Studio's sign-in, upload, bulk edit, delete and restore, sign-out flow and the viewer's playback.

The same gate runs `QaReadCheckTest`, which asks QA every read the apps' repositories make and fails when an answer cannot be read or a seeded list is empty. A new read must be added to it, or to `NOT_CHECKED` in `scripts/qa_reads.py` with the reason; CI fails a pull request that forgets.

## Layout

```
build-logic/                convention plugins (aun.android.library, aun.android.application, aun.compose), SDK levels
gradle/libs.versions.toml   versions, including aunCore
core-bridge/                Kotlin interfaces in front of every aun-core call; AunLog; support links
design/                     Fanous theme (vendored registry), components, format/ (AunFormat, aunString, aunPlural)
picture/                    PictureRenderers, which every ExoPlayer of the apps is built with
player/                     Media3: AunPlaybackService (MediaLibraryService), CastPlayer, controller helpers
integrity-play/             Play Integrity token source
push/                       E22 push (FCM token, foreground notifications) for the viewer and Studio
feature-home/, feature-watch/, feature-live/   viewer screens and view-models
feature-tv/                 TV screens (placeholder)
feature-collaborations/     channel collaborations in Studio: the Collaborators field, invitations, joined videos, settings
feature-tags/               the tag box of every Studio form, with its suggestions (its rules: core-bridge `TagRules`)
feature-studio/, feature-upload/, feature-editor/, feature-passkey/   Studio
viewer-mobile/, viewer-tv/, studio-mobile/, admin-mobile/   the four apps
store/play/                 Play listings (en-US, ar), data safety and content rating answers
scripts/                    check-display-format, sync-fanous, ci-emulator, emulator-ready, emulator-launcher-watch, qa-deployed-tests, amazon upload
docs/                       PLAN, RELEASE, PASSKEYS, security
```

Dependency direction: apps → `feature-*` → `player`, `design`, `core-bridge`. Features never call the backend directly and never depend on each other. Every string lives in `values/` and `values-ar/`.

## Releases

Releases come only from `.github/workflows/release.yml`, from a `vYYYY.MM.DD` tag (`.N` for a second release that day) on `main`. Never publish by hand. The **Daily release** workflow names the next tag once main is new and green; it pushes nothing (there is no tagger app). The daily repo check pushes that tag with `gh api repos/Al-Ummah-Now/AlUmmahNowAndroid/git/refs` (`docs/RELEASE.md`, "Daily release").

1. `verify`: the tag is on `main`. `versionName` is the tag without `v` (QA builds add `-qa`); `versionCode` is the days since 2026-01-01 × 100 + N, so it always rises.
2. `qa-e2e`: the release gate, instrumented tests against the deployed QA. A red gate publishes nothing.
3. `github-release` → `publish`: Studio's production APK, QA APK and AAB with `SHA256SUMS.txt` and the signed `app-release.json` (production APK only, for the videos site's app downloads). Signed with the upload key when its secrets exist, otherwise with the CI pre-release key; a normal release marked latest either way.
4. `play`: once the upload key exists, signed production bundles for the viewer, TV (Google) and Studio, and the Fire TV APK, kept as artifacts for each app's first manual upload. With the Play service account and an app's repository variable set, CI uploads that app's bundle and store listing (texts from `src/main/play/`, screenshots generated in the job) to the Play **internal** track. Admin goes to internal testing only, never as an artifact (`docs/RELEASE.md`, "Admin app").
5. `amazon`: the Fire TV APK into the open Amazon Appstore edit, not submitted for review.

Anything that is not configured is skipped with a notice and the run stays green. Promotion to closed or open testing and production is done in Play Console by the owner. Signing, Play, Amazon and the Admin app steps are all listed in `docs/RELEASE.md`.

## Connections

- **[AlUmmahNowCore](https://github.com/Al-Ummah-Now/AlUmmahNowCore)**: the Rust core as the `net.alummahnow:aun-core` AAR (`aunCore` in `libs.versions.toml`), behind `core-bridge`.
- **AlUmmahNow** (api-videos): the catalog, live, TUS upload and attestation endpoints.
- **AlUmmahNowAuth**: the OAuth 2 + PKCE issuer for Studio and Admin sign-in, and passkeys through Digital Asset Links (`docs/PASSKEYS.md`).
- **AlUmmahNowApple** and **AlUmmahNowDesktop**: the sibling native apps, built from the same spec in the AlUmmahNow monorepo and the same player behaviour rules in Core.
- The Fanous theme registry is vendored from AlUmmahNow at the commit in `fanous.lock`.

## Licence

There is no licence file in the repository, so the code is not licensed for reuse. Security reports go through GitHub's private vulnerability reporting; see [`SECURITY.md`](SECURITY.md).

## Links

- Al Ummah Now: [www.alummahnow.net](https://www.alummahnow.net) and [videos.alummahnow.net](https://videos.alummahnow.net)
- How it is built: [alummahnow.dev](https://alummahnow.dev)
- Documentation for every repository: [AlUmmahNowWiki](https://github.com/Al-Ummah-Now/AlUmmahNowWiki)
