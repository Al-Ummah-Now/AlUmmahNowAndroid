package net.alummahnow.player.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import net.alummahnow.player.R

/** Caption text colours offered, as the website's caption style settings. */
enum class CaptionColor(val color: Color, val label: Int) {
    WHITE(Color.White, R.string.aun_player_color_white),
    YELLOW(Color(0xFFFFEB3B), R.string.aun_player_color_yellow),
    CYAN(Color(0xFF4DD0E1), R.string.aun_player_color_cyan),
    GREEN(Color(0xFF81C784), R.string.aun_player_color_green)
}

/** The box behind caption text. */
enum class CaptionBackground(val alpha: Float, val label: Int) {
    TRANSLUCENT(0.6f, R.string.aun_player_background_translucent),
    SOLID(1f, R.string.aun_player_background_solid),
    NONE(0f, R.string.aun_player_background_none)
}

/** How captions are drawn: kept on the device, for every video. */
data class CaptionStyle(
    val scale: Float = 1f,
    val color: CaptionColor = CaptionColor.WHITE,
    val background: CaptionBackground = CaptionBackground.TRANSLUCENT,
    /** Arabic captions in the font that adds vowel marks, which can get one wrong: only when chosen. */
    val vowelMarks: Boolean = false
) {
    companion object {
        val SCALES = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
    }
}

/** Reads and writes [CaptionStyle] in the app's private preferences. */
class CaptionStyleStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("aun_caption_style", Context.MODE_PRIVATE)

    fun load(): CaptionStyle = CaptionStyle(
        scale = prefs.getFloat(KEY_SCALE, 1f).takeIf { it in CaptionStyle.SCALES } ?: 1f,
        color = CaptionColor.entries.firstOrNull { it.name == prefs.getString(KEY_COLOR, null) } ?: CaptionColor.WHITE,
        background = CaptionBackground.entries.firstOrNull { it.name == prefs.getString(KEY_BACKGROUND, null) }
            ?: CaptionBackground.TRANSLUCENT,
        vowelMarks = prefs.getBoolean(KEY_VOWEL_MARKS, false)
    )

    fun save(style: CaptionStyle) {
        prefs.edit()
            .putFloat(KEY_SCALE, style.scale)
            .putString(KEY_COLOR, style.color.name)
            .putString(KEY_BACKGROUND, style.background.name)
            .putBoolean(KEY_VOWEL_MARKS, style.vowelMarks)
            .apply()
    }

    private companion object {
        const val KEY_SCALE = "scale"
        const val KEY_COLOR = "color"
        const val KEY_BACKGROUND = "background"
        const val KEY_VOWEL_MARKS = "vowel_marks"
    }
}

/** The saved caption style and a setter that saves each change. */
class CaptionStyleState(private val store: CaptionStyleStore) {
    var style by mutableStateOf(store.load())
        private set

    fun update(next: CaptionStyle) {
        style = next
        store.save(next)
    }
}

@Composable
fun rememberCaptionStyleState(): CaptionStyleState {
    val context = LocalContext.current
    return remember(context) { CaptionStyleState(CaptionStyleStore(context)) }
}
