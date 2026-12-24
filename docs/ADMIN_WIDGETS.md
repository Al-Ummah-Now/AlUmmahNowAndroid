# Admin home screen widgets

Thirteen widgets of the Android Admin app: the twelve of the Tools desktop (Needs attention, Site status, Live now, Jobs, Users,
Site visits, Views, Playback, Content, Costs, Cloudflare usage, Newsletter) and an Overview of their numbers with the desktop's
presets. Words, figures and states are those of the Admin app for iPhone, iPad and Mac.

## Which builds have them

They show the pages' figures, so a build has them exactly when it has the pages: `AdminContainer.WHOLE`, today QA. In every
other build the receivers and the settings page are disabled in the manifest by `@bool/admin_widgets` (`res/values/widgets_on.xml`,
`true` only in `src/qa`), so the system's picker does not list them and nothing of them runs. `AdminWidgetsTest` checks that the
two agree. When production gets the pages, set both.

## Where things are

| Part | Place |
| --- | --- |
| What is read and the saved figures | `core-bridge/.../admin/` (`AdminFigureReading.widgets`, `AdminWidgetStore`, `AdminWidgetReader`) |
| Words and figures (`AdminWidgetFaces`), coordinator (`AdminWidgets`), providers, pages | `admin-mobile/.../admin/widgets/` |
| Drawing, schedule, sizes, pattern, common words | `widget-parts`, shared with Studio (`docs/STUDIO_WIDGETS.md`) |

## Rules

- **One session.** The widgets are of the brand and the account that are open in the app. Nothing else signs in or keeps a token.
- **Another account, another brand or signing out** empties the saved figures, then every widget, and only then asks for the new
  account's. An answer still on its way is dropped. The same is checked at each start, before anything is drawn.
- **No longer staff, or a passkey is missing**: the figures go away and the widget says which.
- **Nobody is named.** What is saved (`noBackupFilesDir/admin-widgets`) has figures, public titles and the server's names for parts
  of the site. It has no person, address, token or account ID; a salted mark tells accounts apart.
- **Old figures go.** Offline, the last ones stay with their time for a day. Then a job without a network condition takes them away.
- **Not on a lock screen.** The widgets are `not_keyguard`, so Android 16's lock screen does not offer them.
- A tap opens the widget's page after the app's own unlock. The address (`widget://page/…`) is in no intent filter.

## Updates

One choice for all widgets on the device (Settings → Home screen widgets): near real time, 15 or 30 minutes, an hour (default),
3 hours, or only by hand. It works as in `docs/STUDIO_WIDGETS.md`: WorkManager runs periodic work every 15 minutes at the most, so
"near real time" is every minute while the app is open and that in the background. All widgets are read together, one request for
each period they show and one for the days before.

## Pictures

`AdminWidgetScreenshotTest` and `AdminWidgetPagesTest` draw every widget, size, language and theme from the real RemoteViews;
`AdminWidgetFitTest` checks that no text is cut. The picker's pictures (`res/drawable-*nodpi/admin_widget_preview_*`) are copies of
recorded ones: run `python3 scripts/widget-previews.py` after they change. `WidgetHomeScreenTest` puts widgets on the CI
emulator's own home screen.
