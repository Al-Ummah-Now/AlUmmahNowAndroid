# Play content rating and target audience

Owner decision E20-D1 (13 and over, everywhere), wiki
[E20 §4.1](https://github.com/Al-Ummah-Now/AlUmmahNowWiki/blob/main/epics/E20-system-parental-controls.md). Family Link and Play
filter on these answers. They are in [`content-rating.json`](content-rating.json) and typed into Play Console → Policy → App
content, once per app; `./gradlew checkStoreListings` (CI) checks none is missing and the cited files exist. Admin is internal
testing only and has no public rating.

| Question | Viewer, TV | Studio | Why |
|---|---|---|---|
| Content rating (IARC) | Entertainment: video streaming | Utility: content creation | One questionnaire per app. Expected result: Teen / PEGI 12; keep what IARC returns |
| Users interact or exchange content | Viewer: **Yes**. TV: No | Yes | The signed-in viewer writes comments, replies (on videos and community posts) and live chat messages, as on the website: Terms and Community Guidelines accepted before the first one (`ViewerTermsStore.kt`), report and block in the app (`CommentsSheet.kt`). On TV a signed-in person can like, save, subscribe and report, but not write. Studio publishes uploads |
| Shares location, digital purchases, unrestricted internet, gambling, ads | No | No | No such permission, SDK or screen |
| Violence, controlled substances | Infrequent; references | None | Creators' talks and news can touch them. Videos above that are age-restricted (signed-in 18+) |
| Target audience | 13–15, 16–17, 18 and over | Same | Any group under 13 would put the whole app under the Families policy |
| Could appeal to children | No | No | Keep screenshots, icon and texts free of cartoon children's content; no "for kids" or "for children" |
| Restrict Minor Access | Off | Off | For adult-only apps |
| Store category | Video Players & Editors | Same | Not Social |

Play's user-generated content policy covers apps that *show* content from users, not only apps where people write. The
viewer shows creators' videos and channels, so it needs reporting of videos and channels and blocking in the app before
production (#61). Studio, where people upload videos and create channels, needs the Terms accepted before the first
upload today (#65). The viewer's comments ask for the Terms and Community Guidelines before an account's first comment,
chat message or post (`TermsDialog.kt`, kept per account on the device: the videos API has no viewer terms step), and
every comment, chat message and community post has Report (the website's reasons, `POST /api/reports`) and Block user (hidden on this device,
`ViewerBlockStore.kt`).
