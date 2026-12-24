package net.alummahnow.admin.push

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import net.alummahnow.admin.AdminBrand
import net.alummahnow.admin.AdminBrands
import net.alummahnow.admin.MainActivity
import net.alummahnow.admin.R
import net.alummahnow.admin.ui.OpenTarget
import net.alummahnow.admin.widgets.AdminPagePath
import net.alummahnow.admin.widgets.AdminTap
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminPushAlert
import net.alummahnow.core.bridge.admin.AdminWaitingKind

/**
 * Review alerts (AUN-ADMIN-NATIVE, Alerts). One high-importance channel, `review_queue`. A notification carries no
 * title, channel, thumbnail or image of the video: only "Video held for review · NSFW · 4 min left" as the server
 * wrote it. Actions: Open and Claim (never approve or reject). A data message `review_clear` removes the alert when
 * the item was claimed or decided anywhere; the tag is the review id, as in the FCM sender.
 *
 * The other alerts (`staff_alert`: reports, the site, costs, approvals, a followed review) say one fixed sentence on their own
 * channel, `staff_alerts`, one per kind. In the background the system shows them, and a tap starts the app with the message's data.
 */
object AdminNotifications {
    const val CHANNEL_ID = "review_queue"
    const val KIND_ALERT = "review_alert"
    const val KIND_CLEAR = "review_clear"
    const val STAFF_CHANNEL_ID = "staff_alerts"
    const val KIND_STAFF = "staff_alert"
    const val EXTRA_REVIEW_ID = "net.alummahnow.admin.REVIEW_ID"
    const val EXTRA_BRAND = "net.alummahnow.admin.BRAND"

    /** The message's tenant ID. A message without one is from before tenants, so Al Ummah Now's. */
    const val DATA_TENANT = "tenant"
    const val EXTRA_CLAIM = "net.alummahnow.admin.CLAIM"
    private const val DATA_KIND = "kind"
    private const val DATA_ALERT = "alert"
    private const val DATA_URL = "url"
    private const val NOTIFICATION_ID = 0
    private val SAFE_ID = Regex("^[A-Za-z0-9_-]{1,128}$")

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        fun channel(id: String, name: Int, about: Int) = NotificationChannel(
            id,
            context.getString(name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(about)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setShowBadge(true)
        }
        nm.createNotificationChannels(
            listOf(
                channel(CHANNEL_ID, R.string.push_channel_name, R.string.push_channel_description),
                channel(STAFF_CHANNEL_ID, R.string.push_staff_channel_name, R.string.push_staff_channel_description)
            )
        )
    }

    /** Handles one FCM message (data, plus the notification part when the app was in the foreground). */
    fun handle(context: Context, data: Map<String, String>, brands: AdminBrands, title: String? = null, body: String? = null) {
        val brand = brands.find(data[DATA_TENANT] ?: AdminBrand.DEFAULT_ID)
        if (brand == null) {
            AunLog.w("push", "message for a brand this app does not have")
            return
        }
        if (data[DATA_KIND] == KIND_STAFF) {
            showStaff(context, brand.id, data, title, body)
            return
        }
        val reviewId = data["reviewId"]?.takeIf { SAFE_ID.matches(it) } ?: return
        when (data[DATA_KIND]) {
            KIND_ALERT -> show(context, brand.id, reviewId, title ?: data["title"], body ?: data["body"])
            KIND_CLEAR -> clear(context, brand.id, reviewId)
            else -> AunLog.w("push", "unknown message kind")
        }
    }

    /** Two brands may have the same review id: the tag tells them apart. */
    private fun tag(brandId: String, reviewId: String) = if (brandId == AdminBrand.DEFAULT_ID) reviewId else "$brandId:$reviewId"

    fun clear(context: Context, brandId: String, reviewId: String) {
        context.getSystemService(NotificationManager::class.java)?.cancel(tag(brandId, reviewId), NOTIFICATION_ID)
    }

    private fun isAllowed(context: Context): Boolean {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed) AunLog.w("push", "notifications not allowed")
        return allowed
    }

    /** What a staff alert opens, from its data: in the app's own intent, or in the one the system starts the app with. */
    fun pageOf(data: (String) -> String?): OpenTarget? {
        if (data(DATA_KIND) != KIND_STAFF) return null
        fun page(page: AdminPagePath) = OpenTarget.Page(AdminTap(page))
        return when (AdminPushAlert.entries.firstOrNull { it.wire == data(DATA_ALERT) }) {
            AdminPushAlert.OVERDUE_REPORTS -> page(AdminPagePath.Waiting(AdminWaitingKind.REPORTS))
            AdminPushAlert.APPROVALS -> page(AdminPagePath.Waiting(AdminWaitingKind.APPROVALS))
            AdminPushAlert.SITE_DOWN -> page(AdminPagePath.Site)
            AdminPushAlert.COSTS -> page(AdminPagePath.Figures(AdminFigure.COSTS))
            // Its address ends in the review
            AdminPushAlert.REVIEW_DECIDED ->
                data(DATA_URL)?.substringAfterLast('/')?.takeIf(SAFE_ID::matches)?.let { OpenTarget.Review(it, claim = false) }
            AdminPushAlert.REVIEW_WAITING, null -> null
        }
    }

    private fun showStaff(context: Context, brandId: String, data: Map<String, String>, title: String?, body: String?) {
        val alert = AdminPushAlert.entries.firstOrNull { it.wire == data[DATA_ALERT] }
        val heading = title ?: data["title"]
        if (alert == null || heading == null) {
            AunLog.w("push", "unknown staff alert")
            return
        }
        if (!isAllowed(context)) return
        ensureChannels(context)
        // The sender's tag, so that one shown by the system is replaced
        val tag = tag(brandId, "staff-${alert.wire}")
        val intent = Intent(context, MainActivity::class.java)
            .setAction("staff:$tag")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_BRAND, brandId)
            .putExtra(DATA_KIND, KIND_STAFF)
            .putExtra(DATA_ALERT, alert.wire)
            .putExtra(DATA_URL, data[DATA_URL])
        val notification = Notification.Builder(context, STAFF_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_review)
            .setContentTitle(heading.take(MAX_TEXT))
            .setContentText((body ?: data["body"])?.take(MAX_TEXT))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    tag.hashCode(),
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .build()
        context.getSystemService(NotificationManager::class.java)?.notify(tag, NOTIFICATION_ID, notification)
    }

    fun show(context: Context, brandId: String, reviewId: String, title: String?, body: String?) {
        if (!isAllowed(context)) return
        ensureChannels(context)
        val heading = title?.take(MAX_TEXT) ?: context.getString(R.string.push_channel_name)
        val text = body?.take(MAX_TEXT) ?: context.getString(R.string.push_body_default)
        val public = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_review)
            .setContentTitle(context.getString(R.string.push_channel_name))
            .build()
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_review)
            .setContentTitle(heading)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setAutoCancel(true)
            .setContentIntent(open(context, brandId, reviewId, claim = false))
            .addAction(
                Notification.Action.Builder(
                    null,
                    context.getString(R.string.push_action_open),
                    open(context, brandId, reviewId, claim = false)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    null,
                    context.getString(R.string.push_action_claim),
                    open(context, brandId, reviewId, claim = true)
                ).build()
            )
            .build()
        context.getSystemService(NotificationManager::class.java)?.notify(tag(brandId, reviewId), NOTIFICATION_ID, notification)
    }

    /** Opens the app on the item (after the device unlock); Claim also claims it. */
    private fun open(context: Context, brandId: String, reviewId: String, claim: Boolean): PendingIntent {
        val tag = tag(brandId, reviewId)
        val intent = Intent(context, MainActivity::class.java)
            .setAction(if (claim) "claim:$tag" else "open:$tag")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_REVIEW_ID, reviewId)
            .putExtra(EXTRA_BRAND, brandId)
            .putExtra(EXTRA_CLAIM, claim)
        return PendingIntent.getActivity(
            context,
            (tag + claim).hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private const val MAX_TEXT = 120
}
