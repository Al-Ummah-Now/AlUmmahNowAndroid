# Studio home screen widgets

Eight widgets of the Android Studio app: Channel overview, Views, Subscribers, Watch time, Latest video, Top videos, Live now
and Audience. They look and read like the ones of Studio for Windows and for iPhone, iPad and Mac.

## Where things are

| Part | Place |
| --- | --- |
| What is read, how often, and the saved snapshot | `core-bridge/.../studio/widgets/` (`WidgetReader`, `WidgetStore`), `studio/core/CoreWidgetSource.kt` |
| Words and figures of a widget (`WidgetFaces` → `WidgetFace`) | `feature-studio/.../studio/widgets/` |
| Drawing (`WidgetViews`: RemoteViews; `WidgetDrawing`: charts and grounds as bitmaps), pattern, sizes, times, common words | `widget-parts`, shared with Admin (`docs/ADMIN_WIDGETS.md`) |
| Saving a snapshot safely (`SavedNumbers`) | `core-bridge/.../widgets/`, shared |
| Coordinator (`StudioWidgets`), work (`WidgetSchedule`), providers, pages | `feature-studio/.../studio/widgets/` |
| Receivers and activities | `studio-mobile/src/main/AndroidManifest.xml` |

RemoteViews and not Glance: a widget follows the app's language, not the launcher's, mirrors for Arabic, keeps the site theme
in dark and light, and chooses the fullest layout that fits by measuring its own text. Glance has no way to do those.

## Rules

- **The numbers are the Analytics page's.** Both ask with `AnalyticsWindow`: calendar days in the person's own time zone.
- **One session.** The widgets use the app's session and client in the app's process. Nothing else signs in or keeps a token.
- **The snapshot** (`noBackupFilesDir/studio-widgets`) has numbers, channel names, public titles and small pictures. It has no
  token, e-mail or account id (a salted hash tells accounts apart). A private video or stream, and one whose visibility the
  server did not say, has neither title nor picture in it.
- **Signing out or changing the account** empties the snapshot and every widget at once. A ticket drops answers that arrive
  late. The app checks this again at each start, before anything is drawn.
- **A widget belongs to a channel** (or to "The one open in Studio") and has its own period. Widgets that need the same thing
  share one request; a channel no widget shows is not asked for. One channel failing touches only its own widgets.

## Updates

"Update widgets" (Studio → account → Home screen widgets) is one choice for all widgets on the device: near real time, 15 or
30 minutes, an hour (default), 3 hours, or only by hand.

- Background: one periodic WorkManager task. It needs a network and a battery that is not low, and Doze may hold it. The
  system runs periodic work every 15 minutes at the most, so "near real time" is that in the background.
- While a Studio page is in front: up to date on opening; each minute with "near real time".
- By hand: at once, whatever the choice. Expedited work from Android 12 on; before that ordinary work, because expedited work
  would be a foreground service there. The widgets add no permission, foreground service or exact alarm.
- After a failure a channel waits 1, 2, 4 … 60 minutes; a refresh by hand does not wait.

What one update of a channel asks for, only where a widget needs it: the days (Channel overview, Views, Subscribers, Watch
time: one request together), top videos and audience (one each per period), the latest video (two), live streams (one, two on
air). The list of channels is read once an hour.

## The ornament

`WidgetPattern` draws the background's ornament: eight-pointed stars held by interlaced bands, built from polygons in contact
(octagons and squares, contact angle 67.5 degrees). `BANDS` and `STAR` are one period of the grid; the period, the widths and
the fade are constants beside them, in dp. The middle of a band is taken out after all bands are drawn as one stroke: the
bands open into each other where they cross, and nothing gets darker there.

It is an alpha-only picture (`ALPHA_8`, one byte a pixel) that the view tints, so one picture serves dark and light. A vector
drawable cannot stroke an outline, and does not know where the words are: the pattern is quieter behind them.
The view crops the picture and never scales it: a launcher can give a widget less or more height than it said.
`WidgetPatternTest` checks the crossings, the mirroring, the contrast of every text ink on it in every theme, and that a widget
in four sizes stays far below what the system takes.

## Pictures

`WidgetScreenshotTest`, `WidgetFitTest` and `WidgetPagesTest` draw every widget, size, language and theme from the real
RemoteViews. The picker's pictures before Android 15 (`res/drawable-*nodpi/studio_widget_preview_*`) are copies of recorded
ones: run `python3 scripts/widget-previews.py` after they change. `WidgetHomeScreenTest` puts widgets on the CI emulator's
own home screen and takes pictures of it.

From Android 15 on the picker shows live previews that Studio hands over when it opens. The system takes about two an hour for
each widget, so after a change of language the picker can show the old ones until Studio is opened again later; the widgets
themselves change at once.
