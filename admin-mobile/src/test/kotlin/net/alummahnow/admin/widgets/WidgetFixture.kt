package net.alummahnow.admin.widgets

import java.time.Instant
import java.time.ZoneId
import net.alummahnow.admin.SampleBoard
import net.alummahnow.admin.board.PERIODS
import net.alummahnow.core.bridge.admin.AdminFigurePart
import net.alummahnow.core.bridge.admin.AdminFigures
import net.alummahnow.core.bridge.admin.AdminWidgetFigures
import net.alummahnow.core.bridge.admin.AdminWidgetSession
import net.alummahnow.core.bridge.admin.AdminWidgetSnapshot

/** The made-up site of the app's own pictures, as the widgets keep it. */
internal object WidgetFixture {
    val NOW: Instant = Instant.parse("2026-12-24T12:00:00Z")
    val ZONE: ZoneId = ZoneId.of("Africa/Cairo")

    enum class Lang(val qualifier: String) { EN("en-ldltr"), AR("ar-ldrtl") }

    fun figures(lang: Lang, state: SampleBoard.State = SampleBoard.State.USUAL): AdminFigures =
        SampleBoard(lang == Lang.AR, NOW.minusSeconds(180), state).figures()

    fun snapshot(figures: AdminFigures) = AdminWidgetSnapshot(
        session = AdminWidgetSession.SIGNED_IN,
        owner = "mark",
        readings = PERIODS.associateWith { AdminWidgetFigures(AdminFigurePart.entries.toSet(), figures) }
    )

    fun snapshot(lang: Lang, state: SampleBoard.State = SampleBoard.State.USUAL) = snapshot(figures(lang, state))

    fun everywhere(test: (Lang, Boolean) -> Unit) = Lang.entries.forEach { lang -> listOf(true, false).forEach { test(lang, it) } }

    fun name(name: String, lang: Lang, dark: Boolean) =
        "src/test/screenshots/widgets/${name}_${lang.name.lowercase()}_${if (dark) "dark" else "light"}.png"
}
