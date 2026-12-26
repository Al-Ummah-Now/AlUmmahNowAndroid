package net.alummahnow.admin

import android.content.Context
import net.alummahnow.design.format.BrandText
import org.json.JSONArray
import org.json.JSONObject

/** One brand (tenant) the Admin app serves: where its APIs and sign-in are, and how its name reads. */
data class AdminBrand(
    val id: String,
    private val name: Map<String, String>,
    private val nameFor: Map<String, String>,
    val apiBaseUrl: String,
    val adminApiBaseUrl: String,
    val authIssuer: String,
    val authClientId: String,
    val siteTheme: String,
    /** The website. */
    val site: String,
    /** Every host of the brand. */
    val hosts: Set<String> = emptySet()
) {
    /** Al Ummah Now keeps the names the app has always used, so nobody is signed out and no setting is lost. */
    val isDefault: Boolean get() = id == DEFAULT_ID

    /** Where this brand keeps what [base] names: sign-in, settings, cache. Two brands never share one. */
    fun storageName(base: String): String = if (isDefault) base else "${base}_$id"

    fun text(language: String) = BrandText(name.getValue(language), nameFor.getValue(language))

    companion object {
        const val DEFAULT_ID = "default"

        /** The build's list (`BuildConfig.BRANDS`, from `brands/`). */
        fun parse(json: String): List<AdminBrand> {
            val array = JSONArray(json)
            return (0 until array.length()).map { array.getJSONObject(it) }.map {
                AdminBrand(
                    id = it.getString("id"),
                    name = it.names("name"),
                    nameFor = it.names("nameFor"),
                    apiBaseUrl = it.getString("apiBaseUrl"),
                    adminApiBaseUrl = it.getString("adminApiBaseUrl"),
                    authIssuer = it.getString("authIssuer"),
                    authClientId = it.getString("authClientId"),
                    siteTheme = it.getString("siteTheme"),
                    site = it.getString("site"),
                    hosts = it.getJSONArray("hosts").let { hosts -> (0 until hosts.length()).map(hosts::getString).toSet() }
                )
            }
        }

        private fun JSONObject.names(key: String) = getJSONObject(key).let { mapOf("en" to it.getString("en"), "ar" to it.getString("ar")) }
    }
}

/**
 * The brand this device has open, remembered across launches. [select] only records the choice: [AdminApplication]
 * locks the brand being left, and [MainActivity] starts over in the new one.
 */
class AdminBrands(context: Context, val all: List<AdminBrand> = AdminBrand.parse(BuildConfig.BRANDS)) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun find(id: String): AdminBrand? = all.firstOrNull { it.id == id }

    /** The remembered brand. One that left the app's list gives way to the first. */
    val open: AdminBrand get() = prefs.getString(KEY_OPEN, null)?.let(::find) ?: all.first()

    /** False for a brand this app does not have: the open one stays. */
    fun select(id: String): Boolean = find(id) != null && prefs.edit().putString(KEY_OPEN, id).commit()

    private companion object {
        const val PREFS = "aun_admin_brand"
        const val KEY_OPEN = "open"
    }
}
