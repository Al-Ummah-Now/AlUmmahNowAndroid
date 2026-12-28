package net.alummahnow.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import android.os.UserHandle
import android.view.View
import android.widget.RemoteViews
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAppWidgetManager

/**
 * The system's widget service for tests, one call at a time. On a phone it is another process and any thread may call it;
 * Robolectric's keeps the widgets in plain maps, which break when a test places a widget while an app's own work reads them.
 *
 * Every method that reads or changes what is kept is guarded here; the others only call these.
 */
@Implements(AppWidgetManager::class)
class ThreadSafeAppWidgetManager : ShadowAppWidgetManager() {
    // The placed widgets

    @Synchronized
    override fun createWidgets(provider: Class<out AppWidgetProvider>, layout: Int, count: Int): IntArray =
        super.createWidgets(provider, layout, count)

    @Synchronized
    @Implementation
    override fun getAppWidgetIds(provider: ComponentName): IntArray = super.getAppWidgetIds(provider)

    @Synchronized
    @Implementation
    override fun getAppWidgetInfo(id: Int): AppWidgetProviderInfo? = super.getAppWidgetInfo(id)

    @Synchronized
    @Implementation
    override fun getAppWidgetOptions(id: Int): Bundle = super.getAppWidgetOptions(id)

    @Synchronized
    @Implementation
    override fun updateAppWidgetOptions(id: Int, options: Bundle?) = super.updateAppWidgetOptions(id, options)

    @Synchronized
    @Implementation
    override fun updateAppWidget(id: Int, views: RemoteViews) = super.updateAppWidget(id, views)

    @Synchronized
    @Implementation
    override fun bindAppWidgetId(id: Int, provider: ComponentName?, options: Bundle?) = super.bindAppWidgetId(id, provider, options)

    @Synchronized
    @Implementation(minSdk = Build.VERSION_CODES.O)
    override fun requestPinAppWidget(provider: ComponentName, extras: Bundle?, done: PendingIntent?): Boolean =
        super.requestPinAppWidget(provider, extras, done)

    @Synchronized
    override fun addBoundWidget(id: Int, info: AppWidgetProviderInfo) = super.addBoundWidget(id, info)

    @Synchronized
    override fun reconstructWidgetViewAsIfPhoneWasRotated(id: Int) = super.reconstructWidgetViewAsIfPhoneWasRotated(id)

    @Synchronized
    override fun getViewFor(id: Int): View? = super.getViewFor(id)

    @Synchronized
    override fun getAppWidgetProviderFor(id: Int): AppWidgetProvider? = super.getAppWidgetProviderFor(id)

    // The kinds of widgets there are

    @Synchronized
    @Implementation
    override fun getInstalledProviders(): List<AppWidgetProviderInfo> = super.getInstalledProviders()

    @Synchronized
    @Implementation
    override fun getInstalledProvidersForProfile(profile: UserHandle?): List<AppWidgetProviderInfo> =
        super.getInstalledProvidersForProfile(profile)

    @Synchronized
    @Implementation(minSdk = Build.VERSION_CODES.O)
    override fun getInstalledProvidersForPackage(name: String, profile: UserHandle?): List<AppWidgetProviderInfo> =
        super.getInstalledProvidersForPackage(name, profile)

    @Synchronized
    override fun addInstalledProvider(info: AppWidgetProviderInfo) = super.addInstalledProvider(info)

    @Synchronized
    override fun removeInstalledProvider(info: AppWidgetProviderInfo): Boolean = super.removeInstalledProvider(info)

    @Synchronized
    override fun addInstalledProvidersForProfile(profile: UserHandle, info: AppWidgetProviderInfo) =
        super.addInstalledProvidersForProfile(profile, info)

    // Their pictures in the picker

    @Synchronized
    @Implementation(minSdk = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    override fun setWidgetPreview(provider: ComponentName, categories: Int, preview: RemoteViews): Boolean =
        super.setWidgetPreview(provider, categories, preview)

    @Synchronized
    @Implementation(minSdk = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    override fun getWidgetPreview(provider: ComponentName, user: UserHandle?, categories: Int): RemoteViews? =
        super.getWidgetPreview(provider, user, categories)

    @Synchronized
    @Implementation(minSdk = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    override fun removeWidgetPreview(provider: ComponentName, categories: Int) = super.removeWidgetPreview(provider, categories)
}
