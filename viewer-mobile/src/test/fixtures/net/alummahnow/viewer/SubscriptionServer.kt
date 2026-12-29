package net.alummahnow.viewer

import java.time.temporal.ChronoUnit
import java.util.Collections
import kotlinx.coroutines.awaitCancellation
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.viewer.CoreViewerRepository
import net.alummahnow.fixtures.BrandChannel
import org.json.JSONArray
import org.json.JSONObject

/**
 * The videos API as far as subscriptions go, in its real answer format (apps/api-videos in the website's repository:
 * SubscriptionsMenu, SubscriptionsList, SubscriptionDelete). [repository] is the app's own client in front of it.
 *
 * It answers at once and from another thread. Use Compose's v2 test rule with it: that one goes on with an answer on the main
 * thread, as the app does. The older rule goes on in the answering thread, even while the list is being laid out, and the
 * list then stays as it was before the answer.
 */
internal class SubscriptionServer(channels: List<Channel>, private val videos: Boolean = true) {
    data class Channel(
        val id: String,
        val en: String,
        val ar: String? = null,
        val picture: String? = DiscoveryFixture.AVATAR,
        val subscribers: Long = 0,
        val live: Boolean = false,
        val new: Boolean = false,
        val daysAgo: Long? = null
    )

    /** In the order of the server's menu. */
    private val channels = Collections.synchronizedList(channels.toMutableList())

    /** "METHOD path" with what matters of it, in order. */
    val calls: MutableList<String> = Collections.synchronizedList(mutableListOf<String>())

    /** The paths that answer 503 while they are in here. */
    val down: MutableSet<String> = Collections.synchronizedSet(mutableSetOf<String>())

    /** The paths that never answer. */
    val silent: MutableSet<String> = Collections.synchronizedSet(mutableSetOf<String>())
    private var removed: Pair<Int, Channel>? = null

    val count: Int get() = channels.size

    fun repository() = CoreViewerRepository(client = { error("no client in tests") }, executePath = ::answer)

    private suspend fun answer(call: PathCall): String {
        val path = call.pathTemplate
        if (path in silent) awaitCancellation()
        if (path in down) throw AunException.Http(503u, "subscriptions_unavailable", "")
        val id = call.pathParams["id"]
        val change = call.method != "GET"
        if (change || path.startsWith(LIST)) {
            calls +=
                listOfNotNull(call.method, id?.let { path.replace("{id}", it) } ?: path, question(call), call.bodyJson).joinToString(" ")
        }
        return when {
            path == FEED -> feed()
            path == MENU -> menu(call.query)
            path == LIST -> list(call.query)
            path == VISITS -> {
                val seen = JSONObject(call.bodyJson.orEmpty()).getString("channelId")
                channels.replaceAll { if (it.id == seen) it.copy(new = false) else it }
                """{"success":true}"""
            }
            path == SUBSCRIPTION && call.method == "DELETE" -> remove(id!!)
            path == SUBSCRIPTION && call.method == "POST" -> {
                removed?.let { (at, channel) -> if (channel.id == id) channels.add(at, channel.copy(new = false)) }
                """{"success":true,"result":{"channelId":"$id","isSubscribed":true,"subscriberCount":1200}}"""
            }
            path == "/api/channels/{id}/subscriptions/status" ->
                """{"success":true,"result":{"channelId":"$id","isSubscribed":${channels.any { it.id == id }},"subscriberCount":1200}}"""
            else -> """{"success":true,"data":[],"result":{}}"""
        }
    }

    private fun question(call: PathCall) = call.query.filterKeys { it != "lang" && it != "limit" }.takeIf { it.isNotEmpty() }
        ?.toSortedMap()?.entries?.joinToString("&") { "${it.key}=${it.value}" }

    private fun remove(id: String): String {
        val at = channels.indexOfFirst { it.id == id }
        removed = at to channels.removeAt(at)
        val left = """"isSubscribed":false,"subscriberCount":1199,"unsubscribed":["me"],"bell":"all""""
        return """{"success":true,"result":{"channelId":"$id",$left}}"""
    }

    private fun menu(query: Map<String, String>): String {
        // Without a page: the eight of the side menu, as an app from before the pages asks
        val paged = "page" in query
        val page = query["page"]?.toInt() ?: 1
        val size = query["pageSize"]?.toInt() ?: if (paged) 30 else 8
        val answer = JSONObject().put("success", true).put("total", channels.size)
            .put(
                "data",
                JSONArray(
                    channels.drop((page - 1) * size).take(size).map {
                        it.json().put("isLive", it.live).put("hasNew", it.new)
                    }
                )
            )
        if (paged) answer.put("page", page).put("pageSize", size).put("hasMore", page * size < channels.size)
        return answer.toString()
    }

    private fun list(query: Map<String, String>): String {
        val page = query["page"]?.toInt() ?: 1
        val size = query["pageSize"]?.toInt() ?: 20
        // The plain list of old: no live, new, date or counts
        val managed = listOf("sort", "filter", "q").any { it in query }
        val text = query["q"].orEmpty().lowercase()
        val match = channels.filter { channel ->
            (text in channel.en.lowercase() || text in channel.ar.orEmpty()) &&
                when (query["filter"]) {
                    "new" -> channel.new
                    "live" -> channel.live
                    else -> true
                }
        }.let { found -> if (query["sort"] == "name") found.sortedBy { if (query["lang"] == "ar") it.ar ?: it.en else it.en } else found }
        val rows = match.drop((page - 1) * size).take(size).map { channel ->
            channel.json().put("subscribersCount", channel.subscribers).put("isVerified", false).apply {
                if (managed) {
                    put(
                        "isLive",
                        channel.live
                    ).put("hasNew", channel.new).put("latestVideoAt", channel.latest() ?: JSONObject.NULL)
                }
            }
        }
        val answer = JSONObject().put("success", true).put("data", JSONArray(rows))
            .put("total", match.size).put("page", page).put("pageSize", size)
        if (managed) {
            val counts = JSONObject().put("all", channels.size).put(
                "new",
                channels.count {
                    it.new
                }
            ).put("live", channels.count { it.live })
            answer.put("counts", counts)
        }
        return answer.toString()
    }

    private fun Channel.latest() = daysAgo?.let { FIXTURE_NOW.minus(it, ChronoUnit.DAYS).toString() }

    private fun Channel.json(): JSONObject {
        val row = JSONObject().put("id", id).put("name", en).put("handle", id)
        ar?.let { row.put("nameLocalized", JSONObject().put("ar", it)) }
        picture?.let { row.put("avatarUrl", it) }
        return row
    }

    private fun feed(): String {
        val rows = if (videos) BrandChannel.published else emptyList()
        return JSONObject().put("success", true).put("cursor", JSONObject.NULL).put(
            "data",
            JSONArray(
                rows.map {
                    JSONObject().put("id", it.id).put("title", it.en).put("titleLocalized", JSONObject().put("ar", it.ar))
                        .put("thumbnailUrl", it.thumbnailUrl).put("duration", it.seconds).put("views", it.views)
                        .put("channelId", BrandChannel.CHANNEL_ID).put("channelName", BrandChannel.NAME_EN)
                        .put("channelNameLocalized", JSONObject().put("ar", BrandChannel.NAME_AR))
                        .put("channelAvatarUrl", DiscoveryFixture.AVATAR).put("dateCreated", it.createdAt)
                }
            )
        ).toString()
    }

    companion object {
        const val LIST = "/api/profile/subscriptions"
        const val MENU = "$LIST/menu"
        const val FEED = "$LIST/feed"
        const val VISITS = "$LIST/visits"
        const val SUBSCRIPTION = "/api/channels/{id}/subscriptions"

        /** Seven channels: live, new, without a picture, with long names, without a video or an Arabic name. */
        val seven = listOf(
            Channel("quran", "Quran channel", "قناة القرآن", subscribers = 1_830, live = true, daysAgo = 1),
            Channel(
                "history",
                "Islamic history",
                "التاريخ الإسلامي",
                "https://fixture.invalid/channel.png",
                48_200,
                new = true,
                daysAgo = 2
            ),
            Channel(
                "circle",
                "The weekly circle of tafsir and hadith for students of knowledge in every city",
                "الحلقة الأسبوعية للتفسير والحديث لطلاب العلم في كل مدينة",
                picture = null,
                subscribers = 312,
                new = true,
                daysAgo = 3
            ),
            Channel(BrandChannel.HANDLE, BrandChannel.NAME_EN, BrandChannel.NAME_AR, subscribers = 2_500_000, daysAgo = 5),
            Channel("friday", "Friday reminders", "تذكيرات الجمعة", "https://fixture.invalid/channel2.png", 2_690, daysAgo = 12),
            Channel("nur", "Masjid An-Nur", null, "fixture:avatars/nur.png", 1, daysAgo = 40),
            Channel("kids", "Stories for children", "قصص للأطفال", picture = null)
        )

        /** [count] channels, after the seven. */
        fun many(count: Int) = seven + (seven.size until count).map {
            Channel(
                "lessons-$it",
                "Lessons, part ${it + 1}",
                "دروس، الجزء ${it + 1}",
                DiscoveryFixture.AVATAR.takeIf { _ -> it % 3 != 0 },
                100L * it,
                daysAgo = 40L + it
            )
        }
    }
}
