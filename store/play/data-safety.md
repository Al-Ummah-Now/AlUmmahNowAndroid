# Play data safety answers

Drawn from what the code really sends off the device (audited 2026-11-25; TV 2027-01-01). The machine-readable copy is
[`data-safety.csv`](data-safety.csv): one row per data type, with the source file for each answer.
`./gradlew checkStoreListings` fails if a cited source file disappears, so a refactor flags this page for review.

Play Console asks these per app under **Policy → App content → Data safety**. The release job sends them for each app
(`applications.dataSafety`): `scripts/play-data-safety.py` turns `data-safety.csv` into Play's own CSV, the whole form
with Play's question ids, in `store/play/data-safety/<package>.csv` (CI checks those files match). Edit
`data-safety.csv` and this page, then run the script; the Console import ("Import from CSV") takes the same files.

## Answers shared by every app

| Question | Answer | Why (source) |
|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** for every app | tables below |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | every base URL is `https://` (`build-logic/convention/src/main/kotlin/AndroidApplicationConventionPlugin.kt`); Admin traffic refuses plain HTTP on every hop (`core-bridge/.../admin/PrivateHttp.kt`) |
| Do you provide a way for users to request that their data is deleted? | **Yes**: `https://profile.auth.alummahnow.net/delete-account` (AlUmmahNowAuth#532) and, in Studio and the viewer, Account sheet → Delete account (`DELETE /api/privacy/data`, then `DELETE /account`, #62; the viewer runs the same flow from `:feature-account`). TV has no Delete account of its own: the person uses either web page | `core-bridge/.../studio/deletion/`, `feature-account/.../deletion/` |
| Account creation (Studio, viewer) | **Username and password** and **Username and other authentication** (passkeys, sign-in links: the Auth web page the app opens) | `CoreAccountSession.kt` |
| Account creation (TV) | **My app does not allow users to create an account**, and people sign in with an account made outside the app (out of app identification) | the TV shows a code and an address to open on a phone or computer (`TvDeviceSignIn.kt`); there is no sign-up in the app |
| Delete account URL | `https://profile.auth.alummahnow.net/delete-account`. Not asked for TV, where no account is made in the app | AlUmmahNowAuth |
| Delete data without deleting the account (URL) | `https://videos.alummahnow.net/en/settings/privacy` (export, erase data, consent; the same page the viewer's Privacy & data links to) | AlUmmahNow `apps/web` settings/privacy |
| Data shared with third parties? | **No** for every type. Bunny / Cloudflare store and deliver media for us (service providers, which Play does not count as sharing) | — |
| Crash logs, diagnostics, analytics, advertising ID | Crash logs and diagnostics **only after the person opts in**, in every app (Diagnostics & crash reports, off by default; the rows in each table). No advertising ID and no ads or third-party analytics SDK in any app | `CoreTelemetryService.kt` |
| Location, contacts, messages, audio, calendar, health, financial info | **Not collected** | no such permissions in any `AndroidManifest.xml` |

## TV (`net.alummahnow.tv`)

Signing in is optional and nothing is shared. A guest sends only the opt-in crash logs and diagnostics. Signing in came
with the TV app's device sign-in (December 18, 2026), and the full-screen Shorts player added likes, saves and reports:

| Category → type | Collected | Shared | Ephemeral | Required? | Purposes | When / what (source) |
|---|---|---|---|---|---|---|
| Personal info → User IDs | Yes | No | No | Optional | App functionality, Account management | only after the person signs in: signed-in calls carry the account's access token (`TvViewerAccount.kt`, `CoreAccountSession.kt`). The TV shows a code and an address (`TvDeviceSignIn.kt`); the email and password are typed on the phone or computer, never on the TV |
| Personal info → Name | Yes | No | No | Optional | App functionality, Account management | signed in only, when the account has no profile yet: the display name typed when the app asks for one (`ProfilePrompt.kt`) |
| App activity → App interactions | Yes | No | No | Optional | App functionality, Personalization | signed in only: likes of Shorts, subscriptions, Watch later and playlist saves, and removing duplicates from playlists (`TvShortButtons.kt`, `TvCredit.kt`, `TvManagePlaylists.kt`) |
| App activity → Other user-generated content | Yes | No | No | Optional | App functionality | signed in only: reports about a Short, a reason picked from a list with no free text (`TvShortButtons.kt`, `VideoReport.kt`). A guest gets the address of the website's report page instead |
| App info and performance → Crash logs | Yes | No | No | Optional | Analytics | only after the person turns on Diagnostics & crash reports (in TV Settings; off by default): a scrubbed crash report, kept on the device until sent; turning it off deletes what is waiting (`viewer-tv/.../MainActivity.kt`, `CoreTelemetryService.kt`) |
| App info and performance → Diagnostics | Yes | No | No | Optional | Analytics | the same switch: basic usage and playback metrics with no personal data or viewing history (`CoreTelemetryService.kt`) |

Not on TV today: watch history, comments, live chat, the live viewer ID, notifications, profile photos and Play
Integrity. The list of blocked channels stays on the TV (`ViewerBlockStore.kt`). A feature that adds one of these adds
its row here first.

## Viewer (`net.alummahnow.app`)

| Category → type | Collected | Shared | Ephemeral | Required? | Purposes | When / what (source) |
|---|---|---|---|---|---|---|
| Personal info → User IDs | Yes | No | No | Optional | App functionality, Account management | only after the person signs in (optional; the app works without an account): signed-in calls carry the account's access token, the account-deletion calls included (`CoreAccountSession.kt`, `SessionAuthBridge.kt`, `DeletionApi.kt`). The email and password are typed into the Auth web page in a browser tab, not into the app |
| Device or other IDs | Yes | No | No | Optional | App functionality | signed in, with notifications allowed: the FCM registration token, a random install id, locale and app version (`PushRegistration`, `HttpAppPushRegistrar`); removed at sign-out |
| Device or other IDs (live viewer ID) | Yes | No | Yes | Required | App functionality | only while a live stream plays: the live viewer ID below (`LiveWatchViewModel.kt`, `HttpLiveRepository.kt`) |
| App info and performance → Other app performance data | Yes | No | Yes | Required | Fraud prevention, security, and compliance | only when the videos admin turns Android attestation on: a Play Integrity verdict (no device id) is exchanged for a short-lived proof before account deletion and viewer writes (likes, votes, subscriptions, saves, comments, chat) (`PlayIntegrityProofProvider.kt`) |
| Personal info → Name | Yes | No | No | Optional | App functionality, Account management | signed in only: the first, last and display name and the bio the person types in Account → Edit profile, in English, Arabic or both (`PUT /api/profile`, as the website's profile editor), shown on their comments, posts and profile (`ProfileViewModel.kt`, `CoreViewerRepository.kt`) |
| Photos and videos → Photos | Yes | No | No | Optional | App functionality, Account management | signed in only, when the person picks one in Edit profile: the profile photo and the cover photo, cropped on the device (800×800 and 2560×640 JPEG, at most 5 MB) and uploaded to `/api/profile/avatar` or `/api/profile/cover`; Remove deletes it from the profile. Only the picture picked through the system photo picker, no photo permission (`ImageCrop.kt`, `HttpAvatarUploader`) |
| App info and performance → Crash logs | Yes | No | No | Optional | Analytics | only after the person turns on Diagnostics & crash reports (off by default; in the settings sheet and in Privacy & data): a scrubbed crash report, kept on the device until sent; turning it off deletes what is waiting (`CoreTelemetryService.kt`, `AunViewerApp.kt`) |
| App info and performance → Diagnostics | Yes | No | No | Optional | Analytics | the same switch: basic usage and playback metrics with no personal data or viewing history (`CoreTelemetryService.kt`) |
| App activity → App interactions | Yes | No | No | Optional | App functionality, Personalization | signed in only: likes (of videos, comments and community posts), poll votes in posts, subscriptions and the bell, Watch later and playlist saves, and watch history (how far each video was watched; the person can pause it, remove entries or clear it in You → History, and the site uses it for recommendations, as on the website) (`CoreViewerRepository.kt`, `ViewerEngagement.kt`) |
| App activity → Other user-generated content | Yes | No | No | Optional | App functionality | signed in only: comments and replies the person writes (public on the video or community post, as on the website; edit or delete them in the app), live chat messages they send (public in the stream's chat and its replay), reports they send (reason and optional details), and the titles of playlists they create from Save (`CoreViewerRepository.kt`, `CommentsSheet.kt`, `ChatComposer.kt`). Posting in public is the person's own act, so it is not *shared* in Play's sense |

The Console has one entry per data type: **Device or other IDs** is answered once, as *Collected, not shared, not ephemeral, optional, App functionality* (the push row; the live viewer ID alone would be ephemeral and required). Signing in is optional: a guest reads the
public catalog (`TemporaryCatalogRepository.kt`) and public live streams and their chat (`HttpLiveRepository.kt`). Sign-in
is the Auth web page in a Custom Tab with PKCE (the "Viewer (iOS / Android)" public client), so the app never sees the
password. Theme and language choices (`DisplayPrefsStore.kt`) and the list of blocked channels and chat users
(`ViewerBlockStore.kt`, which Block user on a comment adds to) stay on the device, as does which account accepted the Terms
(`ViewerTermsStore.kt`). Report on a video or channel opens the public report page in the browser (`ViewerReportUrls`);
Report on a comment sends the website's report from the app.
Account → Delete account erases the account and its data (the same flow as Studio). Account → Privacy & data downloads
the account's data (`GET /api/privacy/export`, saved where the person picks) and erases it without closing the account
(`DELETE /api/privacy/data`, after typing the confirm word), as the website's Settings → Privacy & data does; it also holds
the Diagnostics & crash reports switch.

The **live viewer ID**: while a live stream plays, a random ID
(`LiveWatchViewModel.kt`, `HttpLiveRepository.beat`), so that the people watching can be counted. It is new for each live
screen, is never stored on the device, and belongs to no account, device or installation. The server keeps it in memory
only, with the time of the last heartbeat and a hash of the network address and the stream, and it stops counting 75
seconds after the last heartbeat, or at once when the screen closes; nothing is written to a database or a log
(AlUmmahNow `apps/websocket-server/src/live-viewers.ts`, `apps/api-videos/src/lib/live/viewers.ts`). So it is
**processed ephemerally**, for app functionality only. If it is ever stored, kept longer, or made the same across
screens, **Ephemeral** becomes No here, in the CSV and in the Console, and the listing then shows it.

## Studio (`net.alummahnow.studio`)

| Category → type | Collected | Shared | Ephemeral | Required? | Purposes | When / what (source) |
|---|---|---|---|---|---|---|
| Personal info → User IDs | Yes | No | No | Required | App functionality, Account management | signed-in calls carry the account's access token, the two account-deletion calls included (`CoreAccountSession.kt`, `DeletionApi.kt`). The email and password are typed into the Auth web page in a browser tab, not into the app |
| Personal info → Other info | Yes | No | No | Optional | Account management | only when adding or using a passkey: the WebAuthn response goes to the Auth server (`PasskeyApi.kt`) |
| Device or other IDs | Yes | No | No | Optional | App functionality | signed in, with notifications allowed, in a build with Firebase configured: the FCM registration token, a random install id, locale and app version (`StudioPush.kt`, `AppContainer.kt`); removed at sign-out. Release builds ship without Firebase today, but the answer is declared so turning push on needs no new form |
| Photos and videos → Videos | Yes | No | No | Optional | App functionality | only the files the person picks to upload (`UploadScreen.kt`, `CoreUploadQueue.kt`) |
| App activity → Other user-generated content | Yes | No | No | Optional | App functionality | titles, descriptions, tags, category, language, playlists, schedules (`CoreStudioRepository.kt`) |
| App info and performance → Other app performance data | Yes | No | Yes | Required | Fraud prevention, security, and compliance | only when the videos admin turns Android attestation on: a Play Integrity verdict (no device id) is exchanged for a short-lived proof (`PlayIntegrityProofProvider.kt`) |
| App info and performance → Crash logs | Yes | No | No | Optional | Analytics | only after the person turns on Diagnostics & crash reports (in the account sheet; off by default): a scrubbed crash report, kept on the device until sent; turning it off deletes what is waiting (`studio-mobile/.../AppContainer.kt`, `AccountSheet.kt`) |
| App info and performance → Diagnostics | Yes | No | No | Optional | Analytics | the same switch: basic usage and playback metrics with no personal data or viewing history (`CoreTelemetryService.kt`) |

## Admin (`net.alummahnow.admin`, staff only)

Play does not ask for the data safety form while an app is only on internal testing. If that changes:

| Category → type | Collected | Shared | Ephemeral | Required? | Purposes | When / what (source) |
|---|---|---|---|---|---|---|
| Personal info → User IDs | Yes | No | No | Required | App functionality, Account management | the reviewer's access token (`HttpReviewService.kt`) |
| Device or other IDs | Yes | No | No | Optional | App functionality | review alerts: FCM token, a random install id, locale, app version; removed on sign-out (`AdminPush.kt`, `AdminPrefs.kt`) |
| App activity → Other actions | Yes | No | No | Required | App functionality | review decisions, notes, reveals, screenshot audit events (`HttpReviewService.kt`) |
| App info and performance → Other app performance data | Yes | No | Yes | Required | Fraud prevention, security, and compliance | only when Android attestation is on |
| App info and performance → Crash logs | Yes | No | No | Optional | Analytics | only after the person turns on Diagnostics & crash reports (in the app's settings; off by default): a scrubbed crash report, kept on the device until sent; turning it off deletes what is waiting (`AdminContainer.kt`, `AdminPrefs.kt`) |
| App info and performance → Diagnostics | Yes | No | No | Optional | Analytics | the same switch: basic usage and playback metrics with no personal data or viewing history (`CoreTelemetryService.kt`) |

## Keep it true

Adding analytics, crash reporting, a new signed-in viewer feature, or any new upload type changes these answers: update
the CSV and this page in the same PR and run `scripts/play-data-safety.py`; the next release sends the form.
