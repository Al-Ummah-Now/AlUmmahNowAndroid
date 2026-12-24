package net.alummahnow.admin.widgets

import android.app.Activity
import android.app.PendingIntent
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.IdRes
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.alummahnow.admin.AdminLocale
import net.alummahnow.admin.AdminServices
import net.alummahnow.core.bridge.admin.AdminFigurePart
import net.alummahnow.core.bridge.admin.AdminWidgetReader
import net.alummahnow.core.bridge.admin.AdminWidgetSession
import net.alummahnow.core.bridge.admin.AdminWidgetSnapshot
import net.alummahnow.core.bridge.admin.AdminWidgetStore
import net.alummahnow.core.bridge.studio.widgets.WidgetOutcome
import net.alummahnow.core.bridge.studio.widgets.WidgetRound
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.format.displayLocale
import net.alummahnow.design.theme.SiteThemeStore
import net.alummahnow.fanous.FanousThemeId
import net.alummahnow.widgets.WidgetFace
import net.alummahnow.widgets.WidgetHome
import net.alummahnow.widgets.WidgetPace
import net.alummahnow.widgets.WidgetPalette
import net.alummahnow.widgets.WidgetTaps
import net.alummahnow.widgets.WidgetUpdates
import net.alummahnow.widgets.WidgetViews

/**
 * The home screen widgets of this process: whose figures they show, when they are read, and how they get to the launcher.
 *
 * The open brand's session is the only sign-in. The moment it is another account's, or nobody's, the saved figures are gone and
 * every widget is drawn again; an answer still on its way is dropped by the store's ticket.
 */
class AdminWidgets(
    context: Context,
    /** The open brand's services: the widgets are always of the brand and the account that are open in the app. */
    private val services: StateFlow<AdminServices>,
    private val version: String,
    private val activity: Class<out Activity>,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    folder: File = File(context.applicationContext.noBackupFilesDir, "admin-widgets")
) : WidgetUpdates {
    private val context = context.applicationContext
    private val home = WidgetHome(this.context)
    val settings = AdminWidgetSettings(this.context)
    private val store = AdminWidgetStore(folder, settings::salt)
    private val reader = AdminWidgetReader(store, now)
    private val reading = Mutex()
    private val drawing = Mutex()

    /** When the last update that a person asked for was done. */
    private var answered = 0L

    @Volatile private var updating = false

    @Volatile private var drawnFor: Any? = null

    val snapshot: StateFlow<AdminWidgetSnapshot> = store.snapshot
    val siteTheme: SiteThemeStore? get() = services.value.siteTheme

    /** Called once, before anything is drawn: the figures of an account that is gone are gone too. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        val changed = follow(services.value)
        scope.launch {
            if (changed) changedHands()
            services.flatMapLatest { it.session.active }.collect { if (follow(services.value)) changedHands() }
        }
        scope.launch { services.flatMapLatest { it.siteTheme?.id ?: emptyFlow() }.distinctUntilChanged().drop(1).collect { draw() } }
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

    // Whose figures

    /**
     * Makes the snapshot that of the account open in [services]. True when it was somebody else's until now. What the server said about
     * this account (that it is no longer staff) stays until it says something else.
     */
    @Synchronized
    private fun follow(services: AdminServices): Boolean {
        val held = store.snapshot.value
        val account = services.session.active.value?.takeUnless { services.board == null }
        val owner = account?.let { store.markOf("${services.brandId}:${it.userId}") }
        val isSame = if (owner == null) held.session == AdminWidgetSession.SIGNED_OUT && held.owner == null else held.owner == owner
        if (isSame) return false
        store.reset(
            AdminWidgetSnapshot(session = if (owner == null) AdminWidgetSession.SIGNED_OUT else AdminWidgetSession.SIGNED_IN, owner = owner)
        )
        reader.forget()
        return true
    }

    /** Another account or another brand: the widgets say so at once, then get its figures. */
    private suspend fun changedHands() {
        draw()
        // On its own: the session is watched while this reads, so that signing out clears the widgets at once.
        val isSomeone = store.snapshot.value.owner != null
        if (isSomeone && settings.pace.value != WidgetPace.MANUAL) scope.launch { refresh(WidgetRound.OPENED) }
    }

    // Reading

    /** The placed widgets and what each shows. */
    fun widgets(): List<Placed> =
        AdminWidgetKind.entries.flatMap { kind -> home.ids(kind.provider).map { Placed(it, kind, settings.choice(it)) } }

    data class Placed(val id: Int, val kind: AdminWidgetKind, val choice: AdminWidgetChoice) {
        val asks: Pair<Int, Set<AdminFigurePart>> get() = choice.asks(kind)
    }

    override suspend fun update(round: WidgetRound, askedAt: Long?): WidgetOutcome = refresh(round, askedAt ?: now())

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
        val (source, ticket) = synchronized(this) {
            val services = services.value
            changed = follow(services)
            services.board?.figures?.takeIf { services.session.active.value != null } to store.ticket
        }
        // This read saw the new account first, so nobody else draws the widgets without the one before.
        if (changed) draw()
        if (source == null) return WidgetOutcome.SIGNED_OUT
        val asked = placed.map { it.asks }.groupBy({ it.first }, { it.second }).mapValues { (_, parts) -> parts.flatten().toSet() }
        val language = AdminLocale.wrap(context).resources.displayLocale().language
        val outcome = reader.read(source, asked, language, round, ticket)
        val oldest = store.snapshot.value.readings.values.minOfOrNull { it.figures.asOf }
        if (outcome == WidgetOutcome.DONE && oldest != null) AdminWidgetSchedule.redraw(context, shownUntil(oldest))
        return outcome
    }

    /** Without a connection nothing else would take figures from [asOf] off the home screen when they are too old. */
    private fun shownUntil(asOf: Instant): Duration =
        maxOf(Duration.between(Instant.ofEpochMilli(now()), asOf.plus(AdminWidgetSnapshot.SHOWN_FOR)), Duration.ZERO).plusMinutes(1)

    /** Runs while the app is in front: up to date on opening, and each minute with "Near real time". */
    suspend fun whileOpen(): Unit = withContext(Dispatchers.Default) {
        if (look() != drawnFor) draw()
        previews()
        if (settings.pace.value != WidgetPace.MANUAL) refresh(WidgetRound.OPENED)
        while (true) {
            delay(MINUTE_MS)
            // The passkey or the role that was missing may have been added in the app meanwhile.
            val isRefused = store.snapshot.value.let { it.owner != null && it.session != AdminWidgetSession.SIGNED_IN }
            when {
                settings.pace.value == WidgetPace.LIVE -> refresh(WidgetRound.WHILE_OPEN)
                settings.pace.value != WidgetPace.MANUAL && isRefused -> refresh(WidgetRound.OPENED)
            }
        }
    }

    /** From a widget or the Widgets page: says "Updating…" at once and reads outside the receiver's few seconds. */
    suspend fun refreshNow() {
        val at = now()
        updating = true
        draw()
        AdminWidgetSchedule.now(context, askedAt = at)
    }

    // Placing and choosing

    /** New on the home screen, or the launcher asks for all of them again (it does after a restart). */
    internal suspend fun placed(ids: Set<Int>) {
        plan(changed = false)
        draw(ids)
        val held = store.snapshot.value
        val lacks = widgets().any { w -> w.id in ids && w.asks.let { (days, parts) -> held.figures(days, parts) == null } }
        if (held.owner != null && lacks) AdminWidgetSchedule.now(context, askedAt = null)
    }

    internal suspend fun removed(ids: IntArray) {
        settings.forget(ids)
        plan(changed = false)
    }

    /** A widget's own period or preset, from its settings or as it was added from the app. */
    suspend fun choose(id: Int, choice: AdminWidgetChoice) {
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

    private fun plan(changed: Boolean) = AdminWidgetSchedule.plan(context, settings.pace.value, widgets().isNotEmpty(), changed)

    /** The kind of the placed widget [id] if it is one of this app's: a settings page is open to any launcher. */
    fun kindOf(id: Int): AdminWidgetKind? =
        home.providerOf(id)?.let { name -> AdminWidgetKind.entries.firstOrNull { it.provider.name == name } }

    /** Whether the launcher lets an app offer it a widget. */
    val canAdd: Boolean get() = home.canAdd

    /** Asks the launcher to add a widget; it asks the person. */
    fun add(kind: AdminWidgetKind, choice: AdminWidgetChoice = AdminWidgetChoice()): Boolean {
        val pinned = Intent(context, AdminWidgetReceiver::class.java).setAction(AdminWidgetReceiver.ACTION_PINNED).put(choice)
        return home.add(kind.provider, kind.ordinal, pinned, preview(kind))
    }

    // Drawing

    /** What the drawing depends on besides the figures: the language, text size, mode and theme. */
    private fun look(): Any = AdminLocale.wrap(context).resources.configuration.let {
        listOf(it.locales[0], it.fontScale, it.densityDpi, it.uiMode and Configuration.UI_MODE_NIGHT_MASK, palette)
    }

    private val palette get() = siteTheme?.id?.value ?: FanousThemeId.FALLBACK

    private fun faces(wrapped: Context): AdminWidgetFaces {
        val res = wrapped.resources
        val brand = services.value.brandText(res.displayLocale().language)?.name ?: res.getString(DesignR.string.aun_brand)
        return AdminWidgetFaces(res, Instant.ofEpochMilli(now()), brand)
    }

    override suspend fun draw() = draw(null)

    /** Draws the widgets [ids], or all of them. */
    suspend fun draw(ids: Set<Int>?) = withContext(Dispatchers.Default) {
        drawing.withLock {
            if (ids == null) drawnFor = look()
            val wrapped = AdminLocale.wrap(context)
            val faces = faces(wrapped)
            val held = store.snapshot.value
            widgets().filter { ids == null || it.id in ids }.forEach { w ->
                val maker = WidgetViews(wrapped, WidgetPalette(palette.tokens), taps = Taps(w.id))
                home.draw(w.id, w.kind) { size ->
                    val face = faces.face(w.kind, w.kind.sizeFor(size.width, size.height), w.choice, held)
                    maker.of(if (updating) faces.updating(face) else face, size.width, size.height)
                }
            }
        }
    }

    /** The widget as it looks with made-up numbers. */
    fun sample(kind: AdminWidgetKind, size: SizeF = kind.usual): RemoteViews {
        val wrapped = AdminLocale.wrap(context)
        val snapshot = AdminWidgetSample.snapshot(wrapped.resources, Instant.ofEpochMilli(now()))
        val face = faces(wrapped).face(kind, kind.sizeFor(size.width, size.height), AdminWidgetChoice(), snapshot)
        return WidgetViews(wrapped, WidgetPalette(palette.tokens)).of(face, size.width, size.height)
    }

    private fun preview(kind: AdminWidgetKind): RemoteViews = home.preview(kind) { sample(kind, it) }

    /** Android 15's picker shows the widget itself, in the app's language and theme; older ones have a picture. */
    private suspend fun previews() = withContext(Dispatchers.Default) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return@withContext
        val language = AdminLocale.wrap(context).resources.displayLocale().toLanguageTag()
        val of = "$version $language ${palette.wire}"
        AdminWidgetKind.entries.filter { settings.previewOf(it) != of }.forEach { kind ->
            // The system takes a few an hour: what it refused is offered again the next time the app opens.
            if (home.setPreview(kind.provider, preview(kind))) settings.setPreview(kind, of)
        }
    }

    private inner class Taps(private val id: Int) : WidgetTaps {
        override fun onWidget(views: RemoteViews, @IdRes id: Int, tap: WidgetFace.Tap) {
            val intent = when (tap) {
                is AdminTap -> page(tap)
                WidgetFace.Tap.Refresh -> return views.setOnClickPendingIntent(id, refreshing())
                else -> Intent(context, activity)
            }
            views.setOnClickPendingIntent(id, opening(intent))
        }

        override fun onRefresh(views: RemoteViews, @IdRes id: Int) = views.setOnClickPendingIntent(id, refreshing())

        /** The address tells the taps of one widget apart, and the app which page to open once it is unlocked. */
        private fun page(tap: AdminTap): Intent {
            val address = Uri.Builder().scheme(SCHEME).authority(HOST).path(tap.page.path)
            tap.days?.let { address.appendQueryParameter(DAYS, it.toString()) }
            return Intent(context, activity).setAction(Intent.ACTION_VIEW).setData(address.build())
        }

        private fun opening(intent: Intent) = PendingIntent.getActivity(
            context,
            id,
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        private fun refreshing() = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, AdminWidgetReceiver::class.java).setAction(AdminWidgetReceiver.ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val MINUTE_MS = 60_000L

        // The address of a page, `widget://page/figures/visits?days=30`: no app or browser can open it, only our own widgets' intents.
        private const val SCHEME = "widget"
        private const val HOST = "page"
        private const val DAYS = "days"

        /** What a tap on a widget opens; null for any other address. */
        fun tapOf(address: Uri?): AdminTap? {
            if (address?.scheme != SCHEME || address.host != HOST) return null
            val page = AdminPagePath.of(address.path.orEmpty().removePrefix("/")) ?: return null
            return AdminTap(page, address.getQueryParameter(DAYS)?.toIntOrNull()?.let(AdminWidgetChoice::period))
        }
    }
}
