# Android viewer and web parity

Baseline: Android `77a3bd24`. References: web `destinations.ts`, Search and Explore (Epic 29), native viewer (Epic 12), and discovery ranking (Epic 7).

| Web destination or section | Android today | Build |
| --- | --- | --- |
| Search | Android Auto voice lookup | Shared browsing header action, indexed results and suggestions, private recent queries, filters, and cursor paging |
| Explore | No destination | Ranked trending, nonempty categories, live now, new channels, and configured seasonal rails |
| Home | Trending, recommended, popular, recent, and live rails | Add ranked timeline and feed rails, including the API's cold-start labels |
| Subscriptions | Subscribed channels in You | Signed-in timeline of followed channels |
| Events | Feature-gated calendar sheet from Home | Expose the existing calendar through browsing navigation |
| Library, History, Watch later, Liked | Signed-in You hub and lists | Expose through More, with Remove duplicates inside Manage playlists for personal playlists and Watch later |
| Privacy | Account settings route | Link to the existing screen from More |
| About, Guidelines, Contact | No dedicated browsing entries | Add localized links in More |
| Notifications | Signed-in Home header | Keep the native inbox and make it reachable from browsing |
| Upload, Studio, Settings, Channel invites | Settings and account flows, with limited creator entry points | Preserve Settings and surface available creator and invite destinations using the API's permissions |
| Channels | App links open the website | Native channel overview and configured video, Shorts, playlists, posts, and live sections |
| Playlists | Saved collections in You, public links open the website | Native public playlist detail |
| Shorts | Opens regular playback from app links | Native Shorts browsing and playback |

Keep phone navigation on one line. Put secondary destinations in More and use adaptive navigation on wider screens. Hide gated destinations using the public and account feature responses. Use the shared formatting helpers for Arabic-Indic digits and compact counts.

Android TV uses the same destination and content contracts, with D-pad focus, a 10-foot layout, and remote keyboard and voice for Search.

The account feature response gates native navigation. The admin API’s public feature response currently covers newsletter availability, a public website surface.
