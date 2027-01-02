# Our own ads in the viewer app

Quiet cards on Home and on the video page, placed by our team in the videos admin. No ad network, no advertising SDK, no
advertising ID. The contract is `docs/features/ads.md` in the AlUmmahNow repository; the spec is the wiki's
`epics/AUN-ADS-direct-ads-and-sponsorships.md`.

## Where the code is

| What | Where |
|---|---|
| Types, the strict reader, the pick | `core-bridge/.../ads/AdModels.kt` |
| The two requests, on a client of their own: no Authorization, cookie, redirect or second try | `core-bridge/.../ads/AdsApi.kt` |
| Who gets ads, the five minutes, hide, count | `core-bridge/.../ads/OwnAds.kt`, `HiddenAds.kt` |
| The card, "About this ad", one page opening | `viewer-mobile/.../ads/` |

The card exists in `:viewer-mobile` only. TV, Studio and Admin have no code that asks for an ad or draws one.

## Rules to keep

- Whatever is missing, unknown, slow or refused means no ad, and no message about it.
- A signed-in account without a valid token is not asked about as a guest, and gets no ads. The same when the accounts on
  the device can't be read.
- Nothing the person is looking at moves: the card is put in only while its place is out of view, or is there from the
  page's first frame when the answer of the last five minutes is still known. Without an ad there is no gap.
- The video page's place is in view from the start. Only for a person known to get ads, and a video that may have one, what
  stands below the place waits for the answer, one second at most, and comes with or without the card. Nobody else waits.
- The end of the link's domain is always visible. What does not fit in two lines is cut at the front, never at the end. The card
  keeps no height of its own: it is as high as its text in the font and size in use.
- Asked about only on a page that may show a card, and not in picture-in-picture. A "no" is remembered for five minutes, a
  "yes" is looked at on every page. Leaving the app, signing in or out forgets all of it, also what is still on its way.
- A card that was drawn stays until the page is left, unless the person hides it or no longer gets ads.
- Never on another screen, offline, or beside a downloaded video.
- **Our own web pages inside the app**: today the app opens none (sign-in is a Custom Tab of the Auth site; everything else
  goes to the browser). A screen that ever shows a page of our website inside the app must add `?inapp=1` to its address,
  so that the page shows no ads of its own.

## Before the first release that can show an ad

Not before all of these are live in production: the website's report page for ads (A7), the count endpoint (A8). The
server's switch stays off until the release with the changed store answers is out.

Change these **in that release**, not earlier, and for the viewer (`net.alummahnow.app`) only. Studio, TV and Admin keep
their answers.

| What | Now | Then |
|---|---|---|
| Play Console → App content → **Ads** (by hand) | No | **Yes, my app contains ads**. Play then shows "Contains ads" |
| `store/play/content-rating.json`, `ads` of the viewer | `no` | `yes` |
| `store/play/content-rating.md`, the row with "ads" | No for all | its own row: viewer Yes, TV and Studio No |
| Content rating questionnaire, if it asks about ads | No | read it again and answer for the viewer |
| `docs/RELEASE.md`, "Ads: no" | all apps | viewer yes, the others no |
| `store/play/data-safety.md`, "No advertising ID and no ads" | any app | still no advertising ID and no ads SDK; the viewer shows our own ads |
| `store/play/data-safety.csv`, viewer, **App interactions** | optional; App functionality, Personalization | read it again, see below |

**Data safety.** When a card was seen or its link opened, the app sends which ad, the place, the language, the platform and
which of the two. No account, no device or installation ID, no video. The server keeps totals per day only. Play counts data
as collected once it leaves the device, also without an ID, and this is sent for guests too. So the careful answer for App
interactions is: collected, not shared, **required**, with the purpose **Advertising or marketing** added (Play lists
measuring ads under it). The sponsor gets totals, which are not user data. Check Play's wording on the day, change the CSV
and the page, and run `scripts/play-data-safety.py`.

The target audience starts at 13, so Play's rules for ads in apps used by teenagers apply to what the team approves.
