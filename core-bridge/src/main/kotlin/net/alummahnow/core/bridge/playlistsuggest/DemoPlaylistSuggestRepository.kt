package net.alummahnow.core.bridge.playlistsuggest

/**
 * In-memory [PlaylistSuggestRepository] for UI tests and review shots, keeping the contract's rules: a stale revision
 * answers `stale_revision`, dismissed and created suggestions leave the open list, scans settle, picker suggestions
 * leave out what the playlist already holds. [arabicNames] names the fixture's existing playlists in Arabic.
 */
class DemoPlaylistSuggestRepository(
    initial: List<Suggestion> = defaultSuggestions(arabicNames = false),
    private val dismissedIds: MutableSet<String> = mutableSetOf(DISMISSED_ID),
    var featureEnabled: Boolean = true,
    var lastScannedAt: String? = DEFAULT_LAST_SCANNED_AT,
    var activeJob: SuggestJob? = null,
    /** What a scan ends with; [SuggestJobStatus.FAILED] shows the scan-failed state. */
    var scanOutcome: SuggestJobStatus = SuggestJobStatus.SUCCEEDED,
    private val playlistVideos: MutableMap<String, MutableList<String>> = mutableMapOf(
        EXISTING_PLAYLIST_ID to (1..4).map { "fiqh-$it" }.toMutableList()
    )
) : PlaylistSuggestRepository {
    private val suggestions = initial.associateBy { it.summary.id }.toMutableMap()
    private val created = mutableSetOf<String>()
    private var seq = 1

    /** Calls in order, for tests (`dismiss:s1`, `create:…`). */
    val calls = mutableListOf<String>()

    private fun checkFeature() {
        if (!featureEnabled) throw PlaylistSuggestException(PlaylistSuggestErrorCode.FEATURE_OFF, 404)
    }

    private fun require(id: String): Suggestion =
        suggestions[id] ?: throw PlaylistSuggestException(PlaylistSuggestErrorCode.NOT_FOUND, 404)

    private fun Suggestion.withState(): SuggestionSummary = summary.copy(dismissed = summary.id in dismissedIds)

    override suspend fun list(channelId: String, status: SuggestionStatus, cursor: String?, limit: Int): SuggestionsPage {
        checkFeature()
        calls += "list:${status.name.lowercase()}"
        val all = suggestions.values
            .filter { it.summary.id !in created }
            .filter { (it.summary.id in dismissedIds) == (status == SuggestionStatus.DISMISSED) }
            .sortedWith(compareByDescending<Suggestion> { it.summary.memberCount }.thenBy { it.summary.id })
        val start = cursor?.toIntOrNull() ?: 0
        val page = all.drop(start).take(limit)
        val next = (start + page.size).takeIf { it < all.size }?.toString()
        return SuggestionsPage(page.map { it.withState() }, next, lastScannedAt, activeJob)
    }

    override suspend fun suggestion(id: String, channelId: String): Suggestion {
        checkFeature()
        val s = require(id)
        return s.copy(summary = s.withState())
    }

    override suspend fun dismiss(id: String, channelId: String, revision: String, key: String) {
        checkFeature()
        val s = require(id)
        if (s.summary.revision != revision) throw PlaylistSuggestException(PlaylistSuggestErrorCode.STALE_REVISION, 409)
        calls += "dismiss:$id"
        dismissedIds += id
    }

    override suspend fun restore(id: String, channelId: String, key: String) {
        checkFeature()
        require(id)
        calls += "restore:$id"
        dismissedIds -= id
    }

    override suspend fun accept(id: String, channelId: String, playlistId: String, key: String) {
        checkFeature()
        require(id)
        calls += "accept:$id:$playlistId"
        created += id
    }

    override suspend fun scan(channelId: String, key: String): SuggestJob {
        checkFeature()
        calls += "scan"
        val job = SuggestJob("job-${seq++}", SuggestJobStatus.QUEUED, createdAt = DEFAULT_LAST_SCANNED_AT)
        activeJob = job
        return job
    }

    override suspend fun pollJob(job: SuggestJob, channelId: String): SuggestJob {
        checkFeature()
        val done = job.copy(
            status = scanOutcome,
            finishedAt = DEFAULT_LAST_SCANNED_AT,
            errorCode = if (scanOutcome ==
                SuggestJobStatus.FAILED
            ) {
                "internal"
            } else {
                null
            }
        )
        activeJob = null
        if (scanOutcome == SuggestJobStatus.SUCCEEDED) lastScannedAt = DEFAULT_LAST_SCANNED_AT
        return done
    }

    override suspend fun suggestedVideos(channelId: String, playlistId: String?, seed: List<String>, limit: Int): List<SuggestedVideo> {
        checkFeature()
        val have = (playlistId?.let { playlistVideos[it] }.orEmpty() + seed).toSet()
        val fiqh = suggestions[FIQH_ID]?.members.orEmpty()
        val haveNumbers = fiqh.filter { it.id in have }.mapNotNull { it.number }
        val highest = haveNumbers.maxOrNull() ?: 0
        val next = fiqh.filter { it.id !in have && (it.number ?: 0) > highest }
            .map { SuggestedVideo(it, SuggestedVideoReason.NEXT_IN_SERIES, it.number) }
        val missing = fiqh.filter { it.id !in have && (it.number ?: 0) in 1 until highest }
            .map { SuggestedVideo(it, SuggestedVideoReason.MISSING_IN_SERIES, it.number) }
        val related = suggestions[RAMADAN_ID]?.members.orEmpty().filter { it.id !in have }.take(2)
            .map { SuggestedVideo(it, SuggestedVideoReason.RELATED, null) }
        return (next + missing + related).take(limit)
    }

    override suspend fun createPlaylist(
        channelId: String,
        titleEn: String?,
        titleAr: String?,
        visibility: SuggestVisibility,
        videoIds: List<String>
    ): CreatedPlaylist {
        checkFeature()
        val title = titleEn?.trim()?.takeIf { it.isNotEmpty() } ?: titleAr?.trim().orEmpty()
        if (title.isEmpty() || videoIds.isEmpty()) throw PlaylistSuggestException(PlaylistSuggestErrorCode.INVALID_REQUEST, 400)
        val id = "pl-${seq++}"
        calls += "create:${visibility.name.lowercase()}:${videoIds.size}"
        playlistVideos[id] = videoIds.toMutableList()
        return CreatedPlaylist(id, title)
    }

    override suspend fun playlistVideoIds(playlistId: String, channelId: String): List<String> {
        checkFeature()
        return playlistVideos[playlistId].orEmpty()
    }

    override suspend fun addToPlaylist(playlistId: String, channelId: String, videoIds: List<String>) {
        checkFeature()
        calls += "add:$playlistId:${videoIds.joinToString(",")}"
        playlistVideos.getOrPut(playlistId) { mutableListOf() }.addAll(videoIds)
    }

    companion object {
        const val FIQH_ID = "s-fiqh"
        const val PROPHETS_ID = "s-prophets"
        const val RAMADAN_ID = "s-ramadan"
        const val ADHKAR_ID = "s-adhkar"
        const val DISMISSED_ID = "s-khutbah"
        const val EXISTING_PLAYLIST_ID = "p-weekend"
        const val DEFAULT_LAST_SCANNED_AT = "2026-12-15T12:00:00Z"

        /** Creators write Arabic titles with Arabic-Indic digits («الحلقة ١٢»). */
        private fun arabicDigits(n: Int): String = n.toString().map { '\u0660' + (it - '0') }.joinToString("")

        /**
         * No thumbnail: the fixture artwork carries other videos' titles, which would contradict these titles in a
         * review frame, so the demo shows the app's placeholder panel (a video whose thumbnail is not ready).
         */
        private fun preview(id: String, en: String, ar: String, seconds: Double) = SuggestVideoPreview(id, en, en, ar, null, seconds)

        private fun summary(
            id: String,
            kind: SuggestionKind,
            en: String,
            ar: String,
            members: List<SuggestionMember>,
            numbers: SuggestionNumbers? = null
        ) = SuggestionSummary(
            id = id,
            revision = "$id-rev-1",
            kind = kind,
            title = en,
            titleEn = en,
            titleAr = ar,
            memberCount = members.size.toLong(),
            numbers = numbers,
            previews = members.take(4).map { it.preview }
        )

        /** Four open suggestions (two series, two topics) and one set aside, as on the web review frames. */
        @Suppress("LongMethod") // Fixture data: one list of five suggestions reads best in one place.
        fun defaultSuggestions(arabicNames: Boolean): List<Suggestion> {
            val weekend = SuggestPlaylistRef(EXISTING_PLAYLIST_ID, if (arabicNames) "مختارات نهاية الأسبوع" else "Weekend picks")
            val fiqh = (1..12).map { n ->
                SuggestionMember(
                    preview = preview(
                        "fiqh-$n",
                        "Fiqh of Purification – part $n",
                        "فقه الطهارة – الحلقة ${arabicDigits(n)}",
                        900.0 + n * 47
                    ),
                    number = n.toLong(),
                    visibility = if (n == 3) SuggestVisibility.PRIVATE else SuggestVisibility.PUBLIC,
                    isDraft = n == 6,
                    scheduledPublishAt = if (n == 9) "2026-12-20T09:00:00Z" else null,
                    playlists = if (n == 11) listOf(weekend) else emptyList()
                )
            }
            val prophets = (1..24).map { n ->
                SuggestionMember(
                    preview = preview(
                        "prophets-$n",
                        "Stories of the Prophets from Adam to Muhammad, peace be upon them – Part $n",
                        "قصص الأنبياء من آدم إلى محمد عليهم الصلاة والسلام – الجزء ${arabicDigits(n)}",
                        1_800.0 + n * 31
                    ),
                    number = n.toLong(),
                    isShort = n == 5
                )
            }
            val ramadanTitles = listOf(
                "Ramadan reminder: patience" to "تذكير رمضان: الصبر",
                "Ramadan reminder: charity" to "تذكير رمضان: الصدقة",
                "Ramadan reminder: the Quran" to "تذكير رمضان: القرآن",
                "Ramadan reminder: family" to "تذكير رمضان: الأسرة",
                "Ramadan reminder: fasting well" to "تذكير رمضان: حسن الصيام",
                "Ramadan reminder: the last ten nights" to "تذكير رمضان: العشر الأواخر",
                "Ramadan reminder: after Ramadan" to "تذكير رمضان: بعد رمضان"
            )
            val ramadan = ramadanTitles.mapIndexed { i, (en, ar) ->
                SuggestionMember(
                    preview = preview("ramadan-${i + 1}", en, ar, 3_480.0 + i * 61),
                    isShort = i == 2
                )
            }
            val adhkar = listOf(
                "Morning and evening adhkar: their virtue" to "أذكار الصباح والمساء: فضلها",
                "Morning and evening adhkar: Ayat al-Kursi" to "أذكار الصباح والمساء: آية الكرسي",
                "Morning and evening adhkar: the three Quls" to "أذكار الصباح والمساء: المعوذات",
                "Morning and evening adhkar: seeking forgiveness" to "أذكار الصباح والمساء: سيد الاستغفار",
                "Morning and evening adhkar: protection" to "أذكار الصباح والمساء: التحصين"
            ).mapIndexed { i, (en, ar) ->
                SuggestionMember(
                    preview(
                        "adhkar-${i + 1}",
                        en,
                        ar,
                        3_860.0 + i * 17
                    ),
                    visibility = if (i == 4) SuggestVisibility.UNLISTED else SuggestVisibility.PUBLIC
                )
            }
            val khutbah = (1..4).map { n ->
                SuggestionMember(
                    preview(
                        "khutbah-$n",
                        "Friday khutbah – Week $n",
                        "خطبة الجمعة – الأسبوع ${arabicDigits(n)}",
                        1_500.0 + n * 23
                    ),
                    number = n.toLong()
                )
            }
            return listOf(
                Suggestion(
                    summary(FIQH_ID, SuggestionKind.SERIES, "Fiqh of Purification", "فقه الطهارة", fiqh, SuggestionNumbers(1, 12)),
                    fiqh
                ),
                Suggestion(
                    summary(
                        PROPHETS_ID,
                        SuggestionKind.SERIES,
                        "Stories of the Prophets from Adam to Muhammad, peace be upon them",
                        "قصص الأنبياء من آدم إلى محمد عليهم الصلاة والسلام",
                        prophets,
                        SuggestionNumbers(1, 24)
                    ),
                    prophets
                ),
                Suggestion(summary(RAMADAN_ID, SuggestionKind.TOPIC, "Ramadan reminder", "تذكير رمضان", ramadan), ramadan),
                Suggestion(
                    summary(ADHKAR_ID, SuggestionKind.TOPIC, "Morning and evening adhkar", "أذكار الصباح والمساء", adhkar),
                    adhkar
                ),
                Suggestion(
                    summary(DISMISSED_ID, SuggestionKind.SERIES, "Friday khutbah", "خطبة الجمعة", khutbah, SuggestionNumbers(1, 4)),
                    khutbah
                )
            )
        }
    }
}
