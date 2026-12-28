package net.alummahnow.feature.viewer.discovery

import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.core.bridge.model.anyBlocked
import net.alummahnow.design.components.CreditChannel

/** The channels as a card draws them; empty for a video of one channel. */
fun VideoCredit?.forCard(): List<CreditChannel> = this?.channels.orEmpty().map { CreditChannel(it.name, it.avatarUrl) }

/** True when the viewer blocked the item's channel or one credited on it. */
internal fun DiscoveryEntity.isBlockedBy(isBlocked: (String?, String?) -> Boolean): Boolean =
    anyBlocked(channelId, channelName, collaborators, isBlocked)
