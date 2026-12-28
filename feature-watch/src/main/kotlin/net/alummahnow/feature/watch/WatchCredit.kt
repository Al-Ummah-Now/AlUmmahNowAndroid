package net.alummahnow.feature.watch

import net.alummahnow.core.bridge.model.VideoCredit
import net.alummahnow.design.components.CreditChannel

internal fun VideoCredit.forCard(): List<CreditChannel> = channels.map { CreditChannel(it.name, it.avatarUrl) }
