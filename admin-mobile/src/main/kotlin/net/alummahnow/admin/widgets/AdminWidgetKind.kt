package net.alummahnow.admin.widgets

import androidx.annotation.StringRes
import net.alummahnow.admin.R
import net.alummahnow.admin.board.MONTH
import net.alummahnow.admin.board.PERIODS
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminFigurePart
import net.alummahnow.core.bridge.admin.AdminWaitingKind
import net.alummahnow.widgets.WidgetCells
import net.alummahnow.widgets.WidgetFace
import net.alummahnow.widgets.WidgetFace.Sign
import net.alummahnow.widgets.WidgetSize

/** The widgets, in the order of the picker and of the Widgets page: the twelve of the Tools desktop, and an overview of their numbers. */
enum class AdminWidgetKind(
    @param:StringRes val label: Int,
    @param:StringRes val about: Int,
    val sign: Sign,
    /** What it reads; the overview reads what its preset shows. */
    val parts: Set<AdminFigurePart>,
    /** The page of the app a tap opens. */
    val page: AdminPagePath,
    override val isWide: Boolean = false
) : WidgetCells {
    OVERVIEW(
        R.string.admin_widget_overview,
        R.string.admin_widget_overview_about,
        Sign.GRID,
        emptySet(),
        AdminPagePath.Overview,
        isWide = true
    ),
    ATTENTION(
        R.string.admin_widget_attention,
        R.string.admin_widget_attention_about,
        Sign.BELL,
        setOf(AdminFigurePart.ATTENTION),
        AdminPagePath.Overview,
        isWide = true
    ),
    HEALTH(
        R.string.admin_widget_health,
        R.string.admin_widget_health_about,
        Sign.PULSE,
        setOf(AdminFigurePart.HEALTH),
        AdminPagePath.Site
    ),
    LIVE(
        R.string.admin_widget_live,
        R.string.admin_widget_live_about,
        Sign.AIR,
        setOf(AdminFigurePart.LIVE),
        AdminPagePath.Live
    ),
    JOBS(
        R.string.admin_widget_jobs,
        R.string.admin_widget_jobs_about,
        Sign.JOBS,
        setOf(AdminFigurePart.JOBS),
        AdminPagePath.Waiting(AdminWaitingKind.JOBS)
    ),
    USERS(
        R.string.admin_widget_users,
        R.string.admin_widget_users_about,
        Sign.PEOPLE,
        setOf(AdminFigurePart.USERS),
        AdminPagePath.Figures(AdminFigure.USERS)
    ),
    VISITS(
        R.string.admin_widget_visits,
        R.string.admin_widget_visits_about,
        Sign.GLOBE,
        setOf(AdminFigurePart.VISITS),
        AdminPagePath.Figures(AdminFigure.VISITS),
        isWide = true
    ),
    VIEWS(
        R.string.admin_widget_views,
        R.string.admin_widget_views_about,
        Sign.EYE,
        setOf(AdminFigurePart.VIEWS),
        AdminPagePath.Figures(AdminFigure.VIEWS),
        isWide = true
    ),
    PLAYBACK(
        R.string.admin_widget_playback,
        R.string.admin_widget_playback_about,
        Sign.WAVE,
        setOf(AdminFigurePart.PLAYBACK),
        AdminPagePath.Figures(AdminFigure.PLAYBACK),
        isWide = true
    ),
    CONTENT(
        R.string.admin_widget_content,
        R.string.admin_widget_content_about,
        Sign.FILM,
        setOf(AdminFigurePart.CONTENT),
        AdminPagePath.Figures(AdminFigure.CONTENT)
    ),
    COSTS(
        R.string.admin_widget_costs,
        R.string.admin_widget_costs_about,
        Sign.CARD,
        setOf(AdminFigurePart.COSTS),
        AdminPagePath.Figures(AdminFigure.COSTS)
    ),
    CLOUD(
        R.string.admin_widget_cloud,
        R.string.admin_widget_cloud_about,
        Sign.GAUGE,
        setOf(AdminFigurePart.COSTS, AdminFigurePart.CLOUD),
        AdminPagePath.Figures(AdminFigure.COSTS),
        isWide = true
    ),
    NEWSLETTER(
        R.string.admin_widget_newsletter,
        R.string.admin_widget_newsletter_about,
        Sign.MAIL,
        setOf(AdminFigurePart.NEWSLETTER),
        AdminPagePath.Figures(AdminFigure.NEWSLETTER)
    );

    override val smallest: WidgetSize get() = WidgetSize.SMALL
    override val largest: WidgetSize get() = WidgetSize.LARGE

    /** Whether a period can be chosen: the others say how things are now, or this month. */
    val hasPeriod: Boolean get() = parts.any { it.hasPeriod }
}

/** Which numbers the overview shows: the presets of the Tools desktop. */
enum class AdminWidgetPreset(@param:StringRes val label: Int, val kinds: List<AdminWidgetKind>) {
    ALL(
        R.string.admin_preset_all,
        listOf(
            AdminWidgetKind.ATTENTION,
            AdminWidgetKind.HEALTH,
            AdminWidgetKind.COSTS,
            AdminWidgetKind.USERS,
            AdminWidgetKind.JOBS,
            AdminWidgetKind.VISITS,
            AdminWidgetKind.LIVE,
            AdminWidgetKind.VIEWS
        )
    ),
    CRITICAL(
        R.string.admin_preset_critical,
        listOf(
            AdminWidgetKind.ATTENTION,
            AdminWidgetKind.HEALTH,
            AdminWidgetKind.COSTS,
            AdminWidgetKind.JOBS,
            AdminWidgetKind.LIVE
        )
    ),
    USERS(R.string.admin_preset_users, listOf(AdminWidgetKind.USERS, AdminWidgetKind.NEWSLETTER, AdminWidgetKind.VISITS)),
    COSTS(R.string.admin_preset_costs, listOf(AdminWidgetKind.COSTS, AdminWidgetKind.CLOUD)),
    ANALYTICS(
        R.string.admin_preset_analytics,
        listOf(AdminWidgetKind.VISITS, AdminWidgetKind.VIEWS, AdminWidgetKind.PLAYBACK, AdminWidgetKind.CONTENT)
    ),
    MINIMAL(R.string.admin_preset_minimal, listOf(AdminWidgetKind.ATTENTION, AdminWidgetKind.HEALTH));

    companion object {
        fun of(name: String?): AdminWidgetPreset = entries.firstOrNull { it.name == name } ?: ALL
    }
}

/** What one placed widget shows: how many days its trends have, and for the overview which numbers. */
data class AdminWidgetChoice(val days: Int = MONTH, val preset: AdminWidgetPreset = AdminWidgetPreset.ALL) {
    /** The parts a widget of [kind] reads, and of which period. */
    fun asks(kind: AdminWidgetKind): Pair<Int, Set<AdminFigurePart>> = when {
        kind == AdminWidgetKind.OVERVIEW -> MONTH to preset.kinds.flatMap { it.parts }.toSet()
        kind.hasPeriod -> days to kind.parts
        else -> MONTH to kind.parts
    }

    companion object {
        fun period(days: Int): Int = days.takeIf { it in PERIODS } ?: MONTH
    }
}

/** A page of the app that a widget opens: `<app>://page/<path>`. */
sealed interface AdminPagePath {
    val path: String

    data object Overview : AdminPagePath {
        override val path = "overview"
    }

    data object Site : AdminPagePath {
        override val path = "site"
    }

    data object Live : AdminPagePath {
        override val path = "live"
    }

    data class Figures(val figure: AdminFigure) : AdminPagePath {
        override val path get() = "$FIGURES${figure.name.lowercase()}"
    }

    data class Waiting(val kind: AdminWaitingKind) : AdminPagePath {
        override val path get() = "$WAITING${kind.name.lowercase()}"
    }

    companion object {
        private const val FIGURES = "figures/"
        private const val WAITING = "waiting/"

        /** Null for a path no page has: the app then opens as it is. */
        fun of(path: String): AdminPagePath? = when {
            path.startsWith(FIGURES) -> AdminFigure.entries.firstOrNull { Figures(it).path == path }?.let(::Figures)
            path.startsWith(WAITING) -> AdminWaitingKind.entries.firstOrNull { Waiting(it).path == path }?.let(::Waiting)
            else -> listOf(Overview, Site, Live).firstOrNull { it.path == path }
        }
    }
}

/** A tap that opens [page], with trends of [days]. */
data class AdminTap(val page: AdminPagePath, val days: Int? = null) : WidgetFace.Tap
