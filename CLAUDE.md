# CLAUDE.md

Native Android apps for Al Ummah Now (viewer: phone, tablet, foldable, Android TV / Fire TV, Android Auto;
Studio mobile). Kotlin + Jetpack Compose + Media3. **Public repo.** Plan: `docs/PLAN.md`.
Spec: `docs/native-apps/EPICS.md` in the AlUmmahNow monorepo.

## Commands

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@21   # macOS (brew install openjdk@21); CI uses Temurin 21
./gradlew assembleDebug                          # every app × flavour
./gradlew ktlintCheck detekt lint                # static checks (ktlintFormat to auto-fix)
./gradlew testDebugUnitTest testQaDebugUnitTest testQaGoogleDebugUnitTest   # JVM tests incl. Robolectric
./gradlew recordRoborazziDebug recordRoborazziQaDebug recordRoborazziQaGoogleDebug   # re-record goldens (on Linux)
./gradlew :viewer-mobile:installQaDebug          # run against the QA API
./gradlew :viewer-mobile:connectedQaDebugAndroidTest   # needs a running emulator
```

## Layout

`build-logic/` convention plugins · `gradle/libs.versions.toml` versions · `core-bridge` (interfaces in front
of aun-core) · `design` (Fanous theme) · `picture` (the picture of every ExoPlayer: build each one with `PictureRenderers`) · `player` (Media3) · `widget-parts` (home screen widgets, shared by Studio and Admin) · `feature-*` · apps `viewer-mobile`,
`viewer-tv` (store flavours google/amazon), `studio-mobile`, `admin-mobile` (staff-only Admin app: Play internal
testing only, never a public APK; owner media rule: nothing cached or downloaded, FLAG_SECURE everywhere). Every app has `env` flavours `qa` / `prod`.
`brands/`: what each brand (tenant) changes. Al Ummah Now is the default; `-Paun.brand=<id>` builds another (`docs/BRANDS.md`).
Our own ads: viewer app only, rules and the store answers to change before the first release with them in `docs/ADS.md`.

## Rules

- **Never commit secrets:** keystores, `google-services.json`, service-account JSON, API keys, `.env`.
  Push protection is on; `.gitignore` covers the usual names.
- **Never publish to Play or Amazon by hand.** Releases come only from `release.yml` on a `vYYYY.MM.DD` tag on `main`.
- **Every string goes in resources, in both English and Arabic** (`values/` and `values-ar/`). No hardcoded
  UI text. Use `start`/`end`, never `left`/`right`. Every UI change needs screenshot tests in both `en` and
  `ar` (RTL), plus light and dark.
- **Numbers, dates, times, durations, percentages, sizes and money go through `:design` `format/`** (`AunFormat`,
  `aunString`, `aunPlural`, `numberLabel` …). Arabic shows Eastern Arabic (Hindi) numerals ٠–٩ everywhere, whatever the
  device region; English keeps Arabic numerals 0–9. No digits typed into localized strings: use placeholders.
  `scripts/check-display-format.py` (CI) rejects platform formatters and `stringResource(id, args)` elsewhere.
- **No brand is hard-coded.** Text that names the brand goes in `src/main/brand/values*/` with `{brand}` (`{brand_li}` for
  Arabic «لـ»); hosts, schemes and IDs come from `brands/` through `BuildConfig` or `BuildBrand`. CI runs
  `scripts/check-brand-names.py`, and builds the made-up test brand. See `docs/BRANDS.md`.
- **No TODO comments.** Implement it now, or open a GitHub issue labelled `queue` and reference it.
- **Never call the backend directly from features.** Go through `:core-bridge` interfaces; they will be
  backed by the Rust core (UniFFI AAR).
- **Logging:** use `AunLog` from `:core-bridge` (tagged, stripped of PII). No `println`. Use `Log.*` only inside `AunLog`.
- Small PRs into `main`, CI green, then a rebase merge (`gh pr merge --rebase`). Never squash: a squash commit carries the merging account's email.
- Fanous colours come from the generated registry (`design/.../net/alummahnow/fanous/FanousThemes.kt`, vendored by
  `scripts/sync-fanous.sh` at the commit in `fanous.lock`; CI checks it). Screens read `LocalFanous` / Material roles;
  never hand-tune colours. The theme is the site theme the admin picks, the one the websites show: `SiteThemeStore`
  reads admin-api `GET /public/site-theme`, keeps the last answer and falls back to Fawanees; apps pass it to
  `AunTheme(site = rememberSiteTheme(store))`. `fanous.lock` pins AlUmmahNow branch `feat/native-theme-generators`:
  merge main into it and regenerate when web's themes change. The app header is the web header (`FanousHeaderBar`).
- Screenshot tests set the layout direction explicitly (`ar-ldrtl`, `en-ldltr`): Robolectric does not derive it
  from the locale the way a device does.
- Golden screenshots are recorded on Linux. Re-record them with the "Record screenshots" workflow, not on macOS.
- **UI copy tone (en + ar):** Al Ummah Now is a content-sharing site, not a lectures library. Use YouTube's neutral
  words (videos, Shorts, live streams, posts, playlists, channels, creators, the community; watch, upload, share,
  subscribe, save, explore). Never describe the platform as lessons, lectures, courses, a library or "beneficial
  knowledge" («دروس، محاضرات، مكتبة، العلم النافع»), and no entertainment or hype words. Content categories keep
  their names. Arabic "video" is «مرئي / مرئيات». Full guide: wiki page "Copy Tone Guide".
