package net.alummahnow.core.bridge.studio.widgets

import java.io.File
import net.alummahnow.core.bridge.widgets.SavedNumbers

/** The saved numbers of Studio's widgets. */
class WidgetStore(dir: File, salt: () -> String) :
    SavedNumbers<WidgetSnapshot>(
        dir,
        salt,
        WidgetSnapshot.serializer(),
        WidgetSnapshot(),
        { it.version == WidgetSnapshot.VERSION }
    ) {
    fun reset(session: WidgetSession, owner: String? = null, openChannelId: String? = null) =
        reset(WidgetSnapshot(session = session, owner = owner, openChannelId = openChannelId))
}
