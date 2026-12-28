package net.alummahnow.feature.viewer.subscriptions

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.viewer.SubscribedChannel
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.discovery.DiscoveryAvatar

/** Grid or list on All subscriptions. */
enum class ChannelView(val stored: String) {
    Grid("grid"),
    List("list")
}

/** The view the person chose, kept on this device. */
class ChannelViewStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    var view by mutableStateOf(ChannelView.entries.firstOrNull { it.stored == prefs.getString(KEY, null) } ?: ChannelView.Grid)
        private set

    fun choose(choice: ChannelView) {
        view = choice
        prefs.edit().putString(KEY, choice.stored).apply()
    }

    private companion object {
        const val FILE = "aun_subscriptions"
        const val KEY = "view"
    }
}

@Composable
internal fun rememberChannelView(): ChannelViewStore {
    val context = LocalContext.current
    return remember(context) { ChannelViewStore(context) }
}

@Composable
internal fun SubscribedChannel.shownName(): String =
    label(currentLocale().language).ifEmpty { stringResource(R.string.subs_unnamed) }

/** The name as a screen reader says it, with the channel's state: "Quran Daily, live now". */
@Composable
internal fun SubscribedChannel.spokenName(): String {
    val name = isolate(shownName())
    return when {
        isLive -> aunString(R.string.subs_live_now, name)
        hasNew -> aunString(R.string.subs_has_new, name)
        else -> name
    }
}

/**
 * The channel's round picture, with the Live badge on its lower edge or the "new videos" dot at its upper corner,
 * both cut out of [ground]. The name beside it says the same in words.
 */
@Composable
internal fun SubscribedAvatar(channel: SubscribedChannel, size: Dp, ground: Color) {
    val parts = LocalFanous.current.parts
    val live = parts.badgeLiveBg.color
    Box(Modifier.size(size + RING * 2), contentAlignment = Alignment.Center) {
        DiscoveryAvatar(
            channel.avatarUrl,
            channel.shownName(),
            Modifier
                .then(if (channel.isLive) Modifier.border(2.dp, live, CircleShape).padding(RING) else Modifier)
                .size(size)
                // A letter's circle has the colour of the card it stands on
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                .clearAndSetSemantics { testTag = "subscribed-avatar" },
            initialStyle = if (size >= 80.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge
        )
        when {
            channel.isLive -> Text(
                stringResource(R.string.subs_live),
                Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = 6.dp)
                    .background(ground, MaterialTheme.shapes.small)
                    .padding(2.dp)
                    .background(live, MaterialTheme.shapes.extraSmall)
                    .padding(horizontal = 6.dp, vertical = 1.dp)
                    .clearAndSetSemantics { testTag = "subscribed-live" },
                color = parts.badgeLiveText.color,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            channel.hasNew -> Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = size / 16, end = size / 16)
                    .background(ground, CircleShape)
                    .padding(2.dp)
                    .size(12.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .testTag("subscribed-new")
            )
        }
    }
}

private val RING = 4.dp
