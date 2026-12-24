package net.alummahnow.feature.studio.widgets

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentCallbacks
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.IdRes
import androidx.core.os.BundleCompat
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.widgets.ChannelSnapshot
import net.alummahnow.core.bridge.studio.widgets.WidgetAsk
import net.alummahnow.core.bridge.studio.widgets.WidgetOutcome
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.core.bridge.studio.widgets.WidgetReader
import net.alummahnow.core.bridge.studio.widgets.WidgetRound
import net.alummahnow.core.bridge.studio.widgets.WidgetSession
import net.alummahnow.core.bridge.studio.widgets.WidgetSnapshot
import net.alummahnow.core.bridge.studio.widgets.WidgetSource
import net.alummahnow.core.bridge.studio.widgets.WidgetStore
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.SiteThemeStore
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.widgets.WidgetFace
import net.alummahnow.widgets.WidgetPalette
import net.alummahnow.widgets.WidgetTaps
import net.alummahnow.widgets.WidgetViews

/** Implemented by the app: the one [StudioWidgets] of its process. */
interface StudioWidgetsHost {
    val studioWidgets: StudioWidgets
}

val Context.studioWidgets: StudioWidgets? get() = (applicationContext as? StudioWidgetsHost)?.studioWidgets

/** What the app lends its widgets: its session, its API as one account, its theme and its pages. */
class StudioWidgetsApp(
    val session: StateFlow<StudioAccount?>,
    val sourceFor: (userId: String) -> WidgetSource,
    val siteTheme: SiteThemeStore?,
    /**
     * For the widgets' pages in the app only. A widget itself follows the phone's own dark setting: it stands on the home
     * screen among the launcher's and other apps' widgets, and from Android 12 the launcher switches its colours by itself.
     */
    val displayPrefs: DisplayPrefsStore,
    val webHost: String,
    val version: String,
    val activity: Class<out Activity>
)

/**
 * The home screen widgets of this process: whose numbers they show, when they are read, and how they get to the launcher.
 *
 * The app's session is the only sign-in. The moment it is another account's, or nobody's, the saved numbers, names and
 * pictures are gone and every widget is drawn again; an answer still on its way is dropped by the store's ticket.
 */
class StudioWidgets(
    context: Context,
    private val app: StudioWidgetsApp,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    folder: File = File(context.applicationContext.noBackupFilesDir, "studio-widgets"),
    fetch: (suspend (String) -> Bitmap?)? = null
) {
    private val context = context.applicationContext
    private val manager: AppWidgetManager? = AppWidgetManager.getInstance(this.context)
    val settings = WidgetSettings(this.context)
    private val store = WidgetStore(folder, settings::salt)
    private val reader = WidgetReader(store, now, pause = { delay(PAUSE_MS) })
    private val art = File(folder, "pictures").let { if (fetch == null) WidgetArt(it, this.context) else WidgetArt(it, fetch) }
    private val reading = Mutex()
    private val drawing = Mutex()

    /** When the last update that a person asked for was done. */
    private var answered = 0L

    @Volatile private var updating = false

    @Volatile private var drawnFor: Any? = null

    val snapshot: StateFlow<WidgetSnapshot> = store.snapshot
    val siteTheme: SiteThemeStore? get() = app.siteTheme
    val displayPrefs: DisplayPrefsStore get() = app.displayPrefs

    /** Called once, as the app starts: before anything is drawn, the numbers of an account that is gone are too. */
    fun start() {
        val changed = follow(app.session.value)
        scope.launch {
            if (changed) changedHands()
            app.session.collect { if (follow(it)) changedHands() }
        }
        app.siteTheme?.let { theme -> scope.launch { theme.id.drop(1).collect { draw() } } }
        scope.launch { plan(changed = false) }
        context.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                if (look() != drawnFor) scope.launch { draw() }
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onLowMemory() = Unit
        })
    }

    internal fun launch(onDone: () -> Unit, work: suspend () -> Unit) {
        scope.launch { work() }.invokeOnCompletion { onDone() }
    }

    // Whose numbers

    /** Makes the snapshot [account]'s. True when it was somebody else's until now. */
    @Synchronized
    private fun follow(account: StudioAccount?): Boolean {
        val held = store.snapshot.value
        val mark = account?.let { store.markOf(it.userId) }
        val session = when {
            account == null -> WidgetSession.SIGNED_OUT
            account.needsReauth -> WidgetSession.EXPIRED
            else -> WidgetSession.SIGNED_IN
        }
        val owner = mark.takeIf { session == WidgetSession.SIGNED_IN }
        if (held.session != session || held.owner != owner) {
            store.reset(session, owner, account?.activeChannelId.takeIf { owner != null })
            art.clear()
            return true
        }
        if (account != null && held.openChannelId != account.activeChannelId) {
            store.update(store.ticket) { it.copy(openChannelId = account.activeChannelId) }
            return true
        }
        return false
    }

    /** Another account, or another channel open in Studio: the widgets say so at once, then get its numbers. */
    private suspend fun changedHands() {
        draw()
        // On its own: the session is watched while this reads, so that signing out clears the widgets at once.
        if (app.session.value != null && settings.pace.value != WidgetPace.MANUAL) scope.launch { refresh(WidgetRound.OPENED) }
    }

    // Reading

    /** The placed widgets and what each shows. */
    fun widgets(): List<Placed> = manager?.let { m ->
        WidgetKind.entries.flatMap { kind ->
            m.getAppWidgetIds(ComponentName(context, kind.provider)).map { Placed(it, kind, settings.choice(it)) }
        }
    }.orEmpty()

    data class Placed(val id: Int, val kind: WidgetKind, val choice: WidgetChoice) {
        val ask get() = WidgetAsk(choice.channelId, kind.need, if (kind.hasPeriod) choice.period else WidgetPeriod.DEFAULT)
    }

    /** Reads what the placed widgets need, once for all of them, and draws them. */
    suspend fun refresh(round: WidgetRound, askedAt: Long = now()): WidgetOutcome = reading.withLock {
        val placed = widgets()
        try {
            // Tapped again while it was updating: that update was the answer.
            if (placed.isEmpty() || (round == WidgetRound.MANUAL && askedAt < answered)) WidgetOutcome.DONE else read(placed, round)
        } finally {
            if (round == WidgetRound.MANUAL) {
                updating = false
                answered = now()
            }
            withContext(NonCancellable) { draw() }
        }
    }

    private suspend fun read(placed: List<Placed>, round: WidgetRound): WidgetOutcome {
        var changed = false
        val (userId, ticket) = synchronized(this) {
            val account = app.session.value
            changed = follow(account)
            account?.takeUnless { it.needsReauth }?.userId to store.ticket
        }
        if (userId == null) return WidgetOutcome.SIGNED_OUT
        // This read saw the new account first, so nobody else draws the widgets without the one before.
        if (changed) draw()
        val asks = placed.map { it.ask }.toSet()
        val outcome = reader.read(app.sourceFor(userId), asks, round, ticket)
        if (outcome != WidgetOutcome.OFFLINE && store.ticket == ticket) {
            draw()
            art.keep(pictures(placed)) { store.ticket == ticket }
        }
        return outcome
    }

    private fun pictures(placed: List<Placed>): Set<String> {
        val held = store.snapshot.value
        val several = (held.channels?.size ?: 0) > 1
        return placed.flatMap { w ->
            val channel = held.channelFor(w.choice.channelId) ?: return@flatMap emptyList()
            val had = held.byChannel[channel.id]
            val videos = when (w.kind) {
                WidgetKind.TOP -> had?.top?.get(w.choice.period.days)?.value.orEmpty().filter { it.isPublic }
                WidgetKind.LATEST -> listOfNotNull(had?.latest?.value?.video)
                else -> emptyList()
            }
            videos.map { it.thumbnailUrl } + channel.avatarUrl.takeIf { several }
        }.filterNot { it.isNullOrEmpty() }.filterNotNull().toSet()
    }

    /** Runs while a Studio page is in front: up to date on opening, and each minute with "Near real time". */
    suspend fun whileOpen(): Unit = withContext(Dispatchers.Default) {
        if (look() != drawnFor) draw()
        previews()
        if (settings.pace.value != WidgetPace.MANUAL) refresh(WidgetRound.OPENED)
        while (true) {
            delay(MINUTE_MS)
            if (settings.pace.value == WidgetPace.LIVE) refresh(WidgetRound.WHILE_OPEN)
        }
    }

    /** From a widget or the Widgets page: says "Updating…" at once and reads outside the receiver's few seconds. */
    suspend fun refreshNow() {
        val at = now()
        updating = true
        draw()
        WidgetSchedule.now(context, askedAt = at)
    }

    // Placing and choosing

    /** New on the home screen, or the launcher asks for all of them again (it does after a restart). */
    internal suspend fun placed(ids: Set<Int>) {
        plan(changed = false)
        draw(ids)
        if (lacksNumbers(ids)) WidgetSchedule.now(context, askedAt = null)
    }

    private fun lacksNumbers(ids: Set<Int>): Boolean {
        val held = store.snapshot.value
        if (held.session != WidgetSession.SIGNED_IN) return false
        return widgets().filter { it.id in ids }.any { w ->
            val channel = held.channelFor(w.choice.channelId)
            channel == null || held.byChannel[channel.id]?.has(w) != true
        }
    }

    private fun ChannelSnapshot.has(w: Placed): Boolean = when (w.kind) {
        WidgetKind.TOP -> top[w.choice.period.days]?.value
        WidgetKind.AUDIENCE -> audience[w.choice.period.days]?.value
        WidgetKind.LATEST -> latest?.value
        WidgetKind.LIVE -> live?.value
        else -> numbers.value
    } != null

    internal suspend fun removed(ids: IntArray) {
        settings.forget(ids)
        plan(changed = false)
    }

    /** A widget's own channel and period, from its settings or as it was added from the app. */
    suspend fun choose(id: Int, choice: WidgetChoice) {
        settings.choose(id, choice)
        placed(setOf(id))
    }

    /** One choice for all the widgets, at once. */
    fun setPace(pace: WidgetPace) {
        if (pace == settings.pace.value) return
        settings.setPace(pace)
        scope.launch {
            plan(changed = true)
            if (pace != WidgetPace.MANUAL) refresh(if (pace == WidgetPace.LIVE) WidgetRound.WHILE_OPEN else WidgetRound.OPENED)
        }
    }

    private fun plan(changed: Boolean) = WidgetSchedule.plan(context, settings.pace.value, widgets().isNotEmpty(), changed)

    /** The kind of the placed widget [id] if it is one of this app's: a settings page is open to any launcher. */
    fun kindOf(id: Int): WidgetKind? {
        val provider = manager?.getAppWidgetInfo(id)?.provider?.takeIf { it.packageName == context.packageName } ?: return null
        return WidgetKind.entries.firstOrNull { it.provider.name == provider.className }
    }

    fun openStudio(from: Activity) = from.startActivity(Intent(context, app.activity))

    /** Whether the launcher lets an app offer it a widget. */
    val canAdd: Boolean get() = manager?.isRequestPinAppWidgetSupported == true

    /** Asks the launcher to add a widget; it asks the person. The widget starts with [choice]. */
    fun add(kind: WidgetKind, choice: WidgetChoice): Boolean {
        val pinned = Intent(context, StudioWidgetReceiver::class.java).setAction(StudioWidgetReceiver.ACTION_PINNED).put(choice)
        // The system adds the new widget's id to it, which only a mutable intent can take; it names our receiver.
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val done = PendingIntent.getBroadcast(context, kind.ordinal, pinned, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        val preview = Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, preview(kind)) }
        return manager?.requestPinAppWidget(ComponentName(context, kind.provider), preview, done) == true
    }

    // Drawing

    /** What the drawing depends on besides the numbers: the language, text size, mode and theme. */
    private fun look(): Any = AppLanguage.wrap(context).resources.configuration.let {
        listOf(it.locales[0], it.fontScale, it.densityDpi, it.uiMode and Configuration.UI_MODE_NIGHT_MASK, palette)
    }

    private val palette get() = app.siteTheme?.id?.value ?: FanousThemeId.FALLBACK

    /** Draws the widgets [ids], or all of them. */
    suspend fun draw(ids: Set<Int>? = null) = withContext(Dispatchers.Default) {
        drawing.withLock {
            val manager = manager ?: return@withLock
            if (ids == null) drawnFor = look()
            val wrapped = AppLanguage.wrap(context)
            val faces = WidgetFaces(wrapped.resources, Instant.ofEpochMilli(now()))
            val held = store.snapshot.value
            widgets().filter { ids == null || it.id in ids }.forEach { w ->
                val sizes = sizes(manager.getAppWidgetOptions(w.id), w.kind)
                val taps = Taps(wrapped, w.id)
                val maker = WidgetViews(wrapped, WidgetPalette(palette.tokens), art, taps)
                try {
                    manager.updateAppWidget(w.id, sized(sizes) { maker.of(face(faces, w, it, held), it.width, it.height) })
                } catch (
                    // One launcher's refusal (pictures too large for it) must not keep the other widgets from being drawn.
                    @Suppress("TooGenericExceptionCaught") e: RuntimeException
                ) {
                    AunLog.w("widgets", "not drawn", "type" to e.javaClass.simpleName)
                }
            }
        }
    }

    private fun face(faces: WidgetFaces, w: Placed, size: SizeF, held: WidgetSnapshot): WidgetFace {
        val face = faces.face(w.kind, w.kind.sizeFor(size.width, size.height), w.choice, held)
        return if (updating) faces.updating(face) else face
    }

    /** The launcher picks the views for the size it shows: a phone turned on its side, a fold opened. */
    private fun sized(sizes: List<SizeF>, make: (SizeF) -> RemoteViews): RemoteViews = when {
        sizes.size == 1 -> make(sizes[0])
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> RemoteViews(sizes.associateWith(make))
        else -> RemoteViews(make(sizes[1]), make(sizes[0]))
    }

    /** The sizes in dp the launcher shows the widget in; before Android 12 the upright one, then the one on its side. */
    private fun sizes(options: Bundle, kind: WidgetKind): List<SizeF> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val given = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            if (!given.isNullOrEmpty()) return given.distinct().take(MOST_SIZES)
        }
        val narrow = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
        val wide = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).toFloat()
        val low = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).toFloat()
        val high = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
        if (narrow <= 0 || high <= 0) return listOf(kind.usual)
        return listOf(SizeF(narrow, high), SizeF(maxOf(wide, narrow), if (low > 0) low else high)).distinct()
    }

    /** The widget as it looks with made-up numbers. */
    fun sample(kind: WidgetKind, size: SizeF = kind.usual): RemoteViews {
        val wrapped = AppLanguage.wrap(context)
        val at = Instant.ofEpochMilli(now())
        val face = WidgetFaces(wrapped.resources, at)
            .face(kind, kind.sizeFor(size.width, size.height), WidgetChoice(), WidgetSample.snapshot(wrapped.resources, at))
        return WidgetViews(wrapped, WidgetPalette(palette.tokens)).of(face, size.width, size.height)
    }

    /** The sample for a launcher's own dialogs, whose cells may be taller than usual: the system takes the one that fits. */
    private fun preview(kind: WidgetKind): RemoteViews = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        RemoteViews(listOf(kind.usual, kind.taller).associateWith { sample(kind, it) })
    } else {
        sample(kind)
    }

    /** Android 15's picker shows the widget itself, in the app's language and theme; older ones have a picture. */
    private suspend fun previews() = withContext(Dispatchers.Default) {
        val manager = manager ?: return@withContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return@withContext
        val of = "${app.version} ${AppLanguage.locale(context).toLanguageTag()} ${palette.wire}"
        WidgetKind.entries.filter { settings.previewOf(it) != of }.forEach { kind ->
            val shown = manager.setWidgetPreview(
                ComponentName(context, kind.provider),
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                preview(kind)
            )
            // The system takes a few an hour: what it refused is offered again the next time Studio opens.
            if (shown) settings.setPreview(kind, of)
        }
    }

    private inner class Taps(private val wrapped: Context, private val id: Int) : WidgetTaps {
        private val root = "https://${app.webHost}/${AppLanguage.resolve(listOf(wrapped.resources.configuration.locales[0]))}/studio"

        override fun onWidget(views: RemoteViews, @IdRes id: Int, tap: WidgetFace.Tap) {
            views.setOnClickPendingIntent(
                id,
                when (tap) {
                    is StudioTap.Analytics -> page("$root/${tap.channelId}/analytics?period=${tap.period.days}")
                    is StudioTap.Video -> page("$root/${tap.channelId}/content/videos/${tap.videoId}/edit")
                    is StudioTap.Live -> page("$root/${tap.channelId}/content/live")
                    WidgetFace.Tap.Choose -> configuration()
                    WidgetFace.Tap.Refresh -> refreshing()
                    else -> page(null)
                }
            )
        }

        override fun onRefresh(views: RemoteViews, @IdRes id: Int) = views.setOnClickPendingIntent(id, refreshing())

        private fun page(url: String?) = activity(Intent(context, app.activity).setAction(Intent.ACTION_VIEW).setData(url?.let(Uri::parse)))

        private fun configuration() = activity(StudioWidgetConfigActivity.intent(context, id))

        private fun activity(intent: Intent) = PendingIntent.getActivity(
            context,
            id,
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        private fun refreshing() = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, StudioWidgetReceiver::class.java).setAction(StudioWidgetReceiver.ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private companion object {
        const val PAUSE_MS = 250L
        const val MINUTE_MS = 60_000L

        /** A foldable has four: upright and on its side, closed and open. */
        const val MOST_SIZES = 4
    }
}

private const val EXTRA_CHANNEL = "channel"
private const val EXTRA_PERIOD = "period"

internal fun Intent.put(choice: WidgetChoice): Intent = putExtra(EXTRA_CHANNEL, choice.channelId).putExtra(EXTRA_PERIOD, choice.period.days)

internal fun Intent.widgetChoice(): WidgetChoice =
    WidgetChoice(getStringExtra(EXTRA_CHANNEL), WidgetPeriod.ofDays(getIntExtra(EXTRA_PERIOD, 0)))
