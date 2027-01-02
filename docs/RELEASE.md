# Release & signing

**Rule:** production releases are built and uploaded **only by CI** (`.github/workflows/release.yml`) from a
`vYYYY.MM.DD` tag (optionally `.N` for a second release that day) on `main`. Never upload by hand, and never
run `publish*` tasks locally.

## What a release tag does today

A `vYYYY.MM.DD[.N]` tag on `main` runs `.github/workflows/release.yml`. versionName is the tag without `v`
(`2026.11.14`, QA builds add `-qa`); versionCode is derived from it (below). Required release credentials fail the release when missing. Optional store uploads are skipped with a notice.

| Job | Does | Needs (else skipped with a notice) |
|---|---|---|
| `qa-e2e` (gate) | instrumented tests against the deployed QA (`qa-e2e.yml`, list in `scripts/qa-deployed-tests.sh`): Studio's sign-in → upload → bulk edit → delete/restore → sign-out flow and the viewer's QA playback. Beside them, `QaReadCheckTest` (no emulator) asks QA every read the apps make. `studio-production` and `play` wait for it, so a red gate publishes nothing. PRs and `main` never run these tests (owner rule 2026-11-13: QA E2E only on releases); run it by hand from Actions → **QA E2E (release gate)**. Its results are cleaned and checked before they are uploaded (`scripts/stage-results.sh`); a workflow that uploads device results uploads only that folder | `QA_SEED_PASSWORD` (fails, not skipped, when missing) |
| `studio-production` | Upload-signed Studio production APK and AAB, with the APK signer verified before artifact upload | the four `AUN_UPLOAD_*` secrets in `play-release` |
| `github-release` → `publish` | GitHub Release with `AlUmmahNowStudio-<v>.apk` (prod), `-qa.apk`, `.aab`, `app-release.json` + `.sig`, `SHA256SUMS.txt` | the production artifact and the pre-release key secrets in `github-release` for QA |
| `manifest` → `sign` | `app-release.json` (wiki AUN-APP-UPDATES §3.1) listing only the production APK (`studio` / `android` / `apk`; channel `stable`), notes from `studio-mobile/src/main/play/release-notes/`. `sign` is the only job with the key, for a tag whose commit is on `main`, and checks the signature against the `update-keys` release's key list. The videos site's app downloads list the APK from it | secret `UPDATE_SIGNING_KEY` in the environment `update-signing` (set). Without it the tag **fails** and nothing is released |
| `play` → build | signed prod bundles for viewer, TV (Google), Studio as the `play-bundles` artifact (for each app's first manual upload), and the signed Fire TV APK as `fire-tv-apk` | the four `AUN_UPLOAD_*` secrets |
| `play` → upload | per app (`scripts/play-publish.sh`): bundle, then listing texts, then listing graphics, each its own Play edit (a listing failure never loses the bundle; a new language such as `ar` is created before its images) to the Play **internal** track. Re-running the job is safe: a bundle Play already has (same version code) is noted and skipped, and the listing steps still run. A 403 prints the Play Console permission the step needs (see below). Texts and checked-in graphics from `src/main/play/`, screenshots generated in the job | the above + `PLAY_SERVICE_ACCOUNT_JSON` + that app's repo variable `PLAY_VIEWER_READY` / `PLAY_TV_READY` / `PLAY_STUDIO_READY` = `true` |
| `play` → Admin | Admin bundle to internal testing (never an artifact) | the above + `ADMIN_PLAY_READY=true`; Firebase from `ADMIN_GOOGLE_SERVICES_JSON` |
| `amazon` | Fire TV APK into the app's open Amazon Appstore edit (not submitted for review) | the build step + `AMAZON_APPSTORE_CLIENT_ID`, `AMAZON_APPSTORE_CLIENT_SECRET`, `AMAZON_APPSTORE_APP_ID` |

Every dated tag is a **full release**: a normal GitHub release marked latest, whose `AlUmmahNowStudio-<v>.apk`
points at production. The production APK is signed with the Play upload key, and its manifest entry
sets `osSigned: true`. Publishing requires the verified upload-signed APK.

If you installed an older production APK signed with the CI pre-release key, uninstall it once before
installing the new APK. Android refuses an update signed with a different key. Google Play also uses a
separate app signing key, so switching between the Play and download builds requires an uninstall.

The QA APK uses the CI pre-release key (alias `aun-prerelease`, SHA-256
`5A:1B:3D:2B:57:6E:9A:2D:F0:BF:1B:E3:F1:8C:40:20:13:F9:5C:09:EA:EE:7C:F7:31:10:C4:2F:B5:69:DD:C0`).

Every CI run also uploads `studio-apks-debug-signed`: QA debug plus QA/prod **release** (R8) APKs
signed with that run's debug key, for quick testing.

## Daily release

`.github/workflows/daily-release.yml` ("Daily release") runs at 03:00 America/New_York, and by hand (Actions → **Daily
release** → Run workflow). When main has commits since the last release tag and every push run of main's head (CI,
CodeQL) finished green, it says the next tag and its commit, in the log, a notice and the run summary
(`Next release: v2026.12.04 on <sha>`): that day's US Eastern `vYYYY.MM.DD`, or `.2`, `.3` when the day already has one
(`scripts/next-release-tag.sh`). Otherwise it says why there is no tag today. The workflow itself pushes nothing (its
`dry_run` input is kept for callers and changes nothing).

**The daily repo check pushes the tag.** There is no tagger app (owner): a tag pushed with the workflow's
`GITHUB_TOKEN` would start no workflow. The daily repo check, an agent or the orchestrator with the admin role, reads
the tag and commit the workflow named, or runs `bash scripts/next-release-tag.sh <sha>` itself after checking main's
push runs are green, and pushes it:

```
gh api repos/Al-Ummah-Now/AlUmmahNowAndroid/git/refs -f ref=refs/tags/v2026.12.04 -f sha=<main's green head>
```

That starts `release.yml` exactly like any tag: the QA E2E gate first, then the GitHub release (full, marked Latest),
and the Play internal track for each app whose `PLAY_*_READY` is set. Never move or delete a tag: a release whose run
fails is fixed on main and released with the next tag.

## Store listing files

Gradle Play Publisher's layout, checked in, en-US and ar with the same files (`./gradlew checkStoreListings` enforces
Play's limits, en/ar parity, the checked-in graphics' sizes and the copy-tone words; CI runs it). Play language codes
are `en-US` and `ar`:

```
<viewer-mobile|viewer-tv|studio-mobile>/src/main/play/
  listings/{en-US,ar}/title.txt               ≤ 30
  listings/{en-US,ar}/short-description.txt   ≤ 80
  listings/{en-US,ar}/full-description.txt    ≤ 4000
  listings/{en-US,ar}/video-url.txt           optional (https)
  listings/{en-US,ar}/graphics/icon/            512×512 PNG, every app (scripts/play-graphics.py)
  listings/{en-US,ar}/graphics/feature-graphic/ 1024×500 PNG, no alpha, one per language, every app
  listings/{en-US,ar}/graphics/tv-banner/       1280×720 PNG, no alpha, one per language (TV)
  listings/{en-US,ar}/graphics/*-screenshots/ generated, gitignored
  release-notes/{en-US,ar}/internal.txt       ≤ 500, written by the release job (below)
```

**What's new** comes from the pull requests. Each one has `Release note: …` and `Release note (ar): …` in its
description, or only `Release note: none` (checked by `release-note-check.yml`). `scripts/release-notes.py` gives an app
the notes that concern it: `Release note apps: studio, viewer` when the description has that line, else the title's scope
(`fix(studio): …`), else every app built from a changed module. Without that line or scope, a note that names Studio stays
in Studio, and `fix(admin): …` reaches no other app. An app without a note of its own says "Fixes and improvements."
When a change matters to more than one app, leave the app's name out of the note, or list both on `Release note apps:`.
When the apps need different notes, write several, one after the other, each with its own apps line after it.
Newest first, whole notes only, 500 characters per language. The same text goes to Play, to `app-release.json` and to the GitHub release; the checked-in files are only the
fallback. To correct a note before a release, edit the pull request's description.

**Screenshots** come from the real Compose screens with fixture data (`*/src/test/.../StoreScreenshots.kt`,
Roborazzi): phone 1080×1920, 7" tablet 1200×1920, 10" tablet 2560×1600, TV 1920×1080, en + ar, dark (+ light on
phones). The viewer's set is six screens per form factor, best first, dark and light mixed (home, watch with chapters,
live with chat, watch, live list, home), from `StoreCatalog.kt`: a few creator channels whose thumbnails are original
title cards drawn by `scripts/title-cards.py --store` (no photos, no faces), and a loaded player paused partway in. Actions → **Store screenshots** → Run gives them as an artifact; the release job regenerates them before it
uploads a listing. Locally: `./gradlew -PaunStoreScreenshots=true
:viewer-mobile:testProdDebugUnitTest --tests '*StoreScreenshots*' :studio-mobile:testProdDebugUnitTest --tests '*StoreScreenshots*'
:viewer-tv:testProdGoogleDebugUnitTest --tests '*StoreScreenshots*'` (`--tests` filters the task before it).
The TV app's UI is still a placeholder (feature-tv), so its three screenshots (home, Settings, support links with the QR
code) show that until the TV screens land: keep `PLAY_TV_READY` off until then.

**Icon, feature graphic and TV banner** are drawn by `scripts/play-graphics.py` (macOS with Google Chrome, like
`title-cards.py`) and checked in: the 512 icon is the app's own launcher crop of `art/app-icons/videos.png` (the
framings of `scripts/make-app-icons.swift`), and the feature graphic and TV banner set the app's name (from its
`title.txt`) and one neutral line beside the lantern, in the Fanous lantern theme's dark colours, in English for en-US
and Arabic for ar. Re-run it after a title, the art or the theme changes. `checkStoreListings` fails if an app lacks
them, if a size is wrong, or if a feature graphic or banner has an alpha channel.

**Data safety** answers, drawn from the code with a source file per answer: [`store/play/data-safety.md`](../store/play/data-safety.md)
(and `.csv`). `scripts/play-data-safety.py` turns the CSV into Play's own form CSV per app (`store/play/data-safety/`;
CI checks they match), and the release job sends each ready app's form after its listing (`applications.dataSafety`).

**Contact details** (website; the email is copied from the viewer app when an app has none) come from
[`store/play/contact.json`](../store/play/contact.json) and are set by the release job before the uploads
(`scripts/play-contact.py`, only fields that differ).

**What Play's API cannot set**, so it stays in Play Console: the content rating questionnaire, target audience, app
category, ads declaration, privacy policy URL, app access, data deletion URL and the other App content declarations.
The API's app details have only `defaultLanguage`, `contactWebsite`, `contactEmail` and `contactPhone`
([edits.details](https://developers.google.com/android-publisher/api-ref/rest/v3/edits.details)), a listing has only
texts and a video URL ([edits.listings](https://developers.google.com/android-publisher/api-ref/rest/v3/edits.listings)),
and the only declaration the API takes is the Data safety form
([applications.dataSafety](https://developers.google.com/android-publisher/api-ref/rest/v3/applications/dataSafety);
[resource list](https://developers.google.com/android-publisher/api-ref/rest)).

## Application IDs

| App | Play / Amazon id | QA build id |
|---|---|---|
| Viewer (phone, tablet, foldable, Android Auto) | `net.alummahnow.app` | `net.alummahnow.app.qa` |
| Viewer TV (Android TV / Google TV) | `net.alummahnow.tv` | `net.alummahnow.tv.qa` |
| Viewer TV (Fire TV, Amazon Appstore) | `net.alummahnow.tv` (amazon flavour) | `net.alummahnow.tv.qa` |
| Studio | `net.alummahnow.studio` | `net.alummahnow.studio.qa` |
| Admin (staff only, Play internal testing only) | `net.alummahnow.admin` | `net.alummahnow.admin.qa` |

## Owner checklist

Everything is built; these are the only things to paste or click. Each one unlocks its step on the next tag.

### 1. Upload key (unlocks signed bundles + the GitHub release on the upload key)

```bash
keytool -genkeypair -v -keystore upload.jks -alias aun-upload -keyalg RSA -keysize 4096 -validity 10000
base64 -i upload.jks | pbcopy                                  # → AUN_UPLOAD_KEYSTORE_BASE64
keytool -list -v -keystore upload.jks -alias aun-upload | grep SHA256   # → "upload key SHA-256" below
```

GitHub → repo Settings → Environments → **`play-release`** (or repository secrets):

| Secret | Value |
|---|---|
| `AUN_UPLOAD_KEYSTORE_BASE64` | base64 of `upload.jks` |
| `AUN_UPLOAD_KEYSTORE_PASSWORD` | keystore password |
| `AUN_UPLOAD_KEY_ALIAS` | `aun-upload` |
| `AUN_UPLOAD_KEY_PASSWORD` | key password |

Protect both environments: deployment tags `v*` only, a required reviewer, and a tag ruleset so only admins create `v*`.

### 2. Google Play (unlocks uploads to the internal track)

1. Play Console (organisation account) → **Create app** for `net.alummahnow.app` (Al Ummah Now),
   `net.alummahnow.tv` (Al Ummah Now TV) and `net.alummahnow.studio` (Al Ummah Now Studio). Accept **Play App Signing**.
2. Google Cloud → enable the **Google Play Android Developer API** → create a service account → JSON key.
   Play Console → Users and permissions → invite the service account email → **Release manager** on the three apps
   (and Admin), or at least these app permissions: **Release to testing tracks** (bundle upload) and **Manage store
   presence** (store listing texts and graphics). Without the second the job uploads the bundle, then Play accepts the
   listing texts but refuses to commit them (403 PERMISSION_DENIED); the job names the service account. Check that
   permission on that exact account (the one whose key is `PLAY_SERVICE_ACCOUNT_JSON`) and press Apply; a change can
   take up to 24 hours to reach the API. **Actions → Play diagnose** (read-only, `scripts/play-diagnose.py`) checks it
   without a release: it opens edits, stages a no-op track update, the repo's listing texts and a no-op app-details
   update, asks Play to validate each and deletes every edit (nothing is committed). It ends with
   "All checks validate" when the next release's listing upload will commit, then re-run the `play` job.
   Give it the developer account ID (the number after `/developers/` in the Play Console URL) and it also prints
   this service account's grants as Play's API records them (`users.list`), plus a SHA-256 fingerprint of its address
   to compare with the account shown in Console (`printf %s '<address>' | shasum -a 256`).
   Secret **`PLAY_SERVICE_ACCOUNT_JSON`** = the whole JSON (environment `play-release`).
3. Push a tag. Download the `play-bundles` artifact from the run. For each app: Testing → Internal testing → Create
   release → upload its `.aab` (Play requires the first upload by hand) → add testers.
4. Repo Settings → Variables → set `PLAY_VIEWER_READY=true`, `PLAY_STUDIO_READY=true` (and `PLAY_TV_READY=true` once
   the TV UI ships). From the next tag CI uploads bundles, listings and screenshots.
5. Per app, Policy → App content: **Privacy policy** URL, **App access** (Studio and Admin need sign-in: give Google's reviewers a
   dedicated reviewer account, never the owner's), **Ads: no** (the viewer changes to yes in the first release that can show one: [`ADS.md`](ADS.md)), **Content rating** questionnaire and **Target audience** from [`store/play/content-rating.md`](../store/play/content-rating.md) (re-check them at every release), **Data safety** (sent by CI from `store/play/data-safety/`; if Play refuses it, the job shows the error and it can be
   imported by hand from the same file), **Data deletion** URL (the account deletion page). Store settings: app category (Console only).
   Contact details are set by CI from `store/play/contact.json` (scripts/play-contact.py).
   The other App content declarations, which Play asks of every app:
   - **Foreground service permissions** (targetSdk 34+): one entry per type, each with a short screen recording of the
     user action that starts it.
     - **When a type is new**, App content does not ask about it and an internal testing draft shows no error, while
       the API refuses the release with "You must let us know whether your app uses any Foreground Service
       permissions". To open the questions: Testing → Closed testing → Create new release → Add from library (upload
       the bundle from the `play-bundles` artifact first if it is not there) → **Next** → **Go to declaration**. Fill
       it in, **Save**, then Publishing overview → **Send for review**. Discard the draft and release with a new tag.
     - **Viewer** (`net.alummahnow.app`) — under `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, tick **Media Playback** and
       **Show Picture in Picture**. Paste the following description.

       > When someone opens a video, the app starts playback. Pressing Home while the video plays opens a
       > picture-in-picture window. If the viewer leaves the video page and switches away from the app, audio
       > continues in the background. The foreground service keeps playback running and lets the viewer pause
       > and resume it from Android’s media controls.

       In Actions → **Play FGS declaration video** → **Run workflow**, choose **viewer**. The upload settings only
       apply to Studio uploads. The API 35 emulator opens a public QA video as a guest. Download the **viewer-mediaPlayback**
       artifact within three days and review `viewer-mediaPlayback.mp4` before supplying its video link for both uses.
     - **Studio live streams** (`net.alummahnow.studio`). Use the same video link for both entries.
       [Google’s list of foreground service use cases](https://support.google.com/googleplay/android-developer/answer/13392821?hl=en)
       gives the names below.
       - Under `FOREGROUND_SERVICE_CAMERA`, tick **Background Camera Streaming**.

         > When a creator taps Go live, Studio streams video from the camera. The foreground service keeps
         > the picture live when the creator switches apps. A delay would cut off the opening, and an
         > interruption would freeze the picture. The creator can tap End stream in Studio or in the notification.

       - Under `FOREGROUND_SERVICE_MICROPHONE`, tick **Background audio input** (Google's help page calls it Background Audio Access).

         > When a creator taps Go live, Studio sends microphone audio with the live video. The foreground
         > service keeps the audio flowing when the creator switches apps. A delay or interruption would
         > cause viewers to miss speech. The creator can mute in Studio or end the stream from the notification.

       In Actions → **Play FGS declaration video** → **Run workflow**, choose **studio-live**.
       The API 35 emulator signs in before recording, grants camera and microphone access on screen and
       broadcasts privately on QA. While Studio is in the background, the test checks that QA is receiving
       the stream and decodes two new segments. It deletes the demo stream even if the take fails.
       Download **studio-go-live** within three days and review `studio-go-live.mp4` before sharing the link.
     - **Studio uploads** declare `dataSync` for its WorkManager upload on Android
       13 and earlier. Record that flow on an API 33 device for the declaration. On Android 14 and later, Studio
       uses a user-initiated data transfer job and shows progress in the job notification. Admin and TV declare none.
   - **Financial features**: "My app doesn't provide any financial features" (creator support is a web checkout and is
     not in the apps). **Health apps**: none. **Government apps**, **News apps**: no.
   - **Privacy policy** URL: every app (viewer, TV, Studio) uses `https://www.alummahnow.net/en/privacy/` (Arabic: `https://www.alummahnow.net/ar/privacy/`; AlUmmahNow#1929). **Data deletion** URL: Studio, the app with accounts, uses `https://profile.auth.alummahnow.net/delete-account` (AlUmmahNowAuth#532).
6. Graphics: every app's 512 icon and feature graphic (en, ar), and the TV banner, are checked in under
   `<app>/src/main/play/listings/*/graphics/` (drawn by `scripts/play-graphics.py`) and go up with each listing.

### 3. Fingerprints to send (unlock App Links + passkeys)

After the first upload: Play Console → each app → Test and release → **App integrity → App signing** → copy the
**App signing key SHA-256** (and the upload key SHA-256 from step 1). Enter them in **videos admin → Mobile apps**
(it serves `https://videos.alummahnow.net/.well-known/assetlinks.json`):

| Package | Relations the server publishes | Fingerprints |
|---|---|---|
| `net.alummahnow.app` | `handle_all_urls` (App Links) | Play App Signing SHA-256 of the viewer, upload key SHA-256 |
| `net.alummahnow.studio` | `handle_all_urls` + `get_login_creds` | Play App Signing SHA-256 of Studio, upload key SHA-256 |
| `net.alummahnow.admin` | `get_login_creds` | Play App Signing SHA-256 of Admin, upload key SHA-256 |

QA (`videos.qa.alummahnow.net`): `net.alummahnow.studio.qa` with the pre-release key SHA-256 above (and any
developer debug key); `net.alummahnow.app.qa` with a developer debug key if wanted. Never a debug key on prod.
The same Studio/Admin fingerprints also go to `alummahnow.net` for passkeys ([PASSKEYS.md](PASSKEYS.md)).
The apps already claim the links: viewer `/app/auth/callback`, `/{en,ar}/{video,shorts,playlist,post}/…`, `/@…`
(also without the locale); Studio `/app/studio/…`, `/{en,ar}/studio/…`. Verify on a device with
`adb shell pm get-app-links net.alummahnow.app` (state `verified`).

### 4. Play Integrity (optional; attestation stays off until this is done)

Play Console → each of Studio and Admin → Test and release → **App integrity → Play Integrity API** → link the Google
Cloud project (same project as step 2 is fine) and enable the API there. Then **videos admin → Mobile apps →
Attestation**: Android **on**, **Cloud project number** = that project's number (Cloud console → project info).
Studio and Admin then send `X-AUN-Native-Proof` on writes; with it off they send nothing. Amazon / TV builds never
attest.

### 5. Amazon Appstore (unlocks the Fire TV upload)

1. Amazon Developer Console → Apps → **Add new app** (Android, Fire TV) → package `net.alummahnow.tv`. Note the
   **App ID** (`amzn1.devportal.mobileapp.…`).
2. Developer Console → Apps & Services → **API Access** → create a security profile for the **App Submission API** →
   copy its **Client ID** and **Client secret**.
3. Secrets in `play-release`: `AMAZON_APPSTORE_CLIENT_ID`, `AMAZON_APPSTORE_CLIENT_SECRET`, `AMAZON_APPSTORE_APP_ID`.
4. The first APK can be uploaded by hand from the `fire-tv-apk` artifact, or let CI put it in the edit. CI never
   submits: open the edit in the Developer Console and **Submit** when ready. Amazon re-signs with its own key.

### 6. Admin app and Firebase

See "Admin app (staff only)" below; `ADMIN_GOOGLE_SERVICES_JSON` = the whole `google-services.json` for
`net.alummahnow.admin`. Chromecast uses the default media receiver (`CC1AD845`); a branded receiver needs a Cast
Developer Console registration and an app id.

## Admin app (staff only)

The native Admin app (wiki AUN-ADMIN-NATIVE, AD10) ships **only** to Play internal testing. It is never
attached to a GitHub Release, and CI never uploads its APK as an artifact: this repo is public.

### Set up once

1. Create `net.alummahnow.admin` in Play Console (Play App Signing on, internal testing track, testers = staff
   Google accounts). Play needs the very first bundle uploaded in Console, and CI never exposes an Admin bundle, so
   build that one on your own machine with the upload key:
   `AUN_UPLOAD_KEYSTORE_PATH="$PWD/upload.jks" AUN_UPLOAD_KEYSTORE_PASSWORD=… AUN_UPLOAD_KEY_ALIAS=aun-upload AUN_UPLOAD_KEY_PASSWORD=… ./gradlew :admin-mobile:bundleProdRelease -PversionCode=1`
   → `admin-mobile/build/outputs/bundle/prodRelease/admin-mobile-prod-release.aab`. After that CI publishes.
2. Give the Play service account "Release manager" on it, too.
3. Set the repository variable `ADMIN_PLAY_READY` to `true`. From then on every release tag publishes it in the
   `play` job (same upload key and service account as the other apps).
4. For alerts, add the secret `ADMIN_GOOGLE_SERVICES_JSON` ("Alerts" below). For passkeys, enter the fingerprints
   ("Fingerprints to send" above).

### Each release

- The last step of the `play` job uploads the production bundle to the internal track, with the tag's version. There is
  no listing, screenshot or release note to keep: only testers see the app. `play-promote.yml` never moves it to another track.
- That step runs after the other apps' uploads. **If Play refuses one of them, the step is skipped** and the staff keep
  the version they have. Fix the refusal and re-run the `play` job: bundles Play already has are noted and passed over.
- Play may take a while to offer the update. A tester who does not want to wait opens the app's Play page and taps Update.

### Who can install it

- A tester needs both: their Google account in the internal testing list (Play Console → Admin → Testing → Internal
  testing → Testers), and the list's opt-in link opened once with that account. Internal testing takes up to 100 testers.
- Being a tester gives no access to anything. The app asks for the staff sign-in, and the server decides by role what
  each person sees. When someone leaves the staff, remove both the role and the tester.
- The app a tester gets talks to production. The QA build (`net.alummahnow.admin.qa`) is not on Play: build it with
  `./gradlew :admin-mobile:installQaDebug`. Both can be installed side by side.

### What Play asks

While the app is on internal testing only, Play asks for no data safety form, and it has no public content rating. The
answers are kept ready in `store/play/data-safety/net.alummahnow.admin.csv` and
[`data-safety.md`](../store/play/data-safety.md); CI does not send Admin's. It declares no foreground service. Moving it
to closed or open testing or to production would need all of this, a listing and a reviewer account, and is against AD10.

### Alerts

Alerts reach the app through Firebase Cloud Messaging. In the Firebase project of the other apps add an Android app
`net.alummahnow.admin`, download its `google-services.json` and put the whole file in the secret
`ADMIN_GOOGLE_SERVICES_JSON` (environment `play-release`). Without it the release still goes out, with the notice "Admin
alerts off", and the app says under Settings that alerts are not set up. Never commit the file. The server must send with
the same Firebase project.

## versionCode

Derived from the tag: `(days since 2026-01-01) × 100 + N`. It always increases, and allows up to 100 releases a day.

## Tracks

A release uploads to **internal** testing, then the `promote` job (`play-promote.yml`, `scripts/play-promote.py`) moves
the viewer and Studio to their **closed** tests, named in `store/play/closed-tracks.json`. Google reviews each one before
testers get it. The notes there cover everything since the version the testers have. A draft started by hand on the closed
track is replaced; an older version never replaces a newer one. TV has no closed test yet: add it to that file when it does.

Actions → **Play promote** → Run does the same for the newest internal release, as a dry run unless `dry_run` is off.

Open testing, production and staged rollout percentages stay with the owner in Play Console (Epic 23.3–23.4).
