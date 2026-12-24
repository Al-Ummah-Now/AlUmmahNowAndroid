package net.alummahnow.core.bridge.admin

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError

private const val HTTP_FORBIDDEN = 403

/** How the site's automatic checks are set. */
class HttpAdminChecks(private val http: AdminHttp) : AdminCheckService {
    @Serializable
    private class Settings(val mode: String)

    @Serializable
    private class Videos(val settings: Settings, val allowedHere: Boolean? = null)

    @Serializable
    private class Config(val enabled: Boolean)

    @Serializable
    private class Kids(val config: Config)

    @Serializable
    private class Policy(val mode: String? = null)

    @Serializable
    private class Text(val enabled: Boolean, val policies: Map<String, Policy>? = null)

    /** An error when none of them can be read. */
    override suspend fun checks(): List<AdminCheck> {
        var failure: Exception? = null
        val found = AdminCheck.Kind.entries.mapNotNull { kind ->
            try {
                check(kind)
            } catch (e: CoreError) {
                if ((e as? CoreError.Http)?.code != HTTP_FORBIDDEN) failure = e
                null
            } catch (e: ReviewError) {
                if (e !is ReviewError.NotStaff) failure = e
                null
            }
        }
        failure?.let {
            if (found.isEmpty()) throw it
            AunLog.w("admin", "a check could not be read", "type" to it.javaClass.simpleName)
        }
        return found
    }

    private fun path(kind: AdminCheck.Kind) = when (kind) {
        AdminCheck.Kind.VIDEOS -> "review/settings"
        AdminCheck.Kind.KIDS -> "review/kids/settings"
        AdminCheck.Kind.TEXT -> "moderation/ai/config"
    }

    private suspend fun check(kind: AdminCheck.Kind): AdminCheck = when (kind) {
        AdminCheck.Kind.VIDEOS -> {
            val found = http.get(Videos.serializer(), path(kind))
            // Some environments never run it, whatever the setting says.
            val allowed = found.allowedHere != false
            val state = MODES.entries.firstOrNull { it.value == found.settings.mode }?.key ?: AdminCheck.State.OFF
            AdminCheck(kind, if (allowed) state else AdminCheck.State.OFF, isAllowedHere = allowed)
        }
        AdminCheck.Kind.KIDS -> {
            val on = http.get(Kids.serializer(), path(kind)).config.enabled
            AdminCheck(kind, if (on) AdminCheck.State.ON else AdminCheck.State.OFF)
        }
        AdminCheck.Kind.TEXT -> {
            val found = http.get(Text.serializer(), path(kind))
            // Whether it hides or only lists is set for each reason, on the web.
            val hides = found.policies.orEmpty().values.any { it.mode == "enforce" }
            val running = if (hides) AdminCheck.State.ON else AdminCheck.State.RECORDING
            AdminCheck(kind, if (found.enabled) running else AdminCheck.State.OFF, states = listOf(AdminCheck.State.OFF, running))
        }
    }

    override suspend fun set(kind: AdminCheck.Kind, state: AdminCheck.State): AdminCheck {
        val body = buildJsonObject {
            if (kind == AdminCheck.Kind.VIDEOS) put("mode", MODES.getValue(state)) else put("enabled", state != AdminCheck.State.OFF)
        }
        http.send("PUT", path(kind), body = body)
        return check(kind)
    }

    private companion object {
        val MODES = mapOf(
            AdminCheck.State.OFF to "off",
            AdminCheck.State.RECORDING to "shadow",
            AdminCheck.State.NARROW to "enforce_nsfw",
            AdminCheck.State.ON to "enforce"
        )
    }
}

/** admin-api's own notification settings (`/api/notifications`) and the cost emails (`/api/costs/subscriptions/me`). */
class HttpAdminAlerts(private val http: AdminHttp) : AdminAlertService {
    /** Only the settings: the notifications in the same answer name people and are not read. */
    @Serializable
    private class Hourly(val email: Map<String, Boolean>, val push: Map<String, Boolean> = emptyMap())

    @Serializable
    private class Pushes(val push: Map<String, Boolean>)

    @Serializable
    private class Costs(val kinds: List<String>)

    override suspend fun alerts(reviewsOnly: Boolean): AdminAlerts {
        if (reviewsOnly) return AdminAlerts(emptyMap(), offered(http.get(Pushes.serializer(), REVIEWS).push))
        val settings = http.get(Hourly.serializer(), HOURLY)
        val pushes = offered(settings.push)
        val found = AdminAlert.entries.filter(AdminAlert::isHourly)
            .mapNotNull { alert -> settings.email[alert.wire]?.let { alert to it } }.toMap()
        // Whoever is offered the hourly cost alerts may read the costs.
        if (AdminAlert.COSTS !in found) return AdminAlerts(found, pushes)
        val kinds = costKinds()
        return AdminAlerts(found + AdminAlert.entries.filterNot(AdminAlert::isHourly).associateWith { it.wire in kinds }, pushes)
    }

    private fun offered(push: Map<String, Boolean>) =
        AdminPushAlert.entries.mapNotNull { alert -> push[alert.wire]?.let { alert to it } }.toMap()

    override suspend fun set(alert: AdminPushAlert, on: Boolean, reviewsOnly: Boolean) {
        val body = buildJsonObject {
            put("kind", alert.wire)
            put("enabled", on)
        }
        http.send("PUT", if (reviewsOnly) REVIEWS else "$HOURLY/push", body = body)
    }

    private suspend fun costKinds(): List<String> = http.get(Costs.serializer(), COSTS).kinds

    override suspend fun set(alert: AdminAlert, on: Boolean, language: String) {
        if (alert.isHourly) {
            val body = buildJsonObject {
                put("category", alert.wire)
                put("enabled", on)
                put("locale", language)
            }
            http.send("PUT", "$HOURLY/email", body = body)
            return
        }
        // The server replaces the whole list, so it is read just before: the web admin may have changed the others.
        val kinds = costKinds().filter { it != alert.wire } + listOfNotNull(alert.wire.takeIf { on })
        val body = buildJsonObject {
            putJsonArray("kinds") { kinds.forEach { add(JsonPrimitive(it)) } }
            put("locale", language)
        }
        http.send("PUT", COSTS, body = body)
    }

    private companion object {
        const val HOURLY = "notifications"
        const val REVIEWS = "review/alerts/app"
        const val COSTS = "costs/subscriptions/me"
    }
}
