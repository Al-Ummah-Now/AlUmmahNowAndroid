import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.io.File
import org.gradle.api.GradleException
import org.gradle.api.Project

/** The brand every build is for unless `-Paun.brand=<id>` names another one. */
const val DEFAULT_BRAND = "default"

/** What one brand has in one environment. Hosts have no scheme. */
class BrandEnvironment(
    val name: String,
    private val brandId: String,
    val hosts: Map<String, String>,
    /** Support and legal pages, with `{lang}` for the language. */
    val links: Map<String, String>,
    private val passkeyDomainOrNull: String?,
    private val oauthClients: Map<String, String>
) {
    val passkeyDomain: String
        get() = passkeyDomainOrNull ?: throw GradleException("Brand \"$brandId\" has no passkeyDomain in $name (brands/$brandId/android.json)")
    fun host(key: String): String = hosts[key] ?: throw GradleException("Brand \"$brandId\" has no $key host in $name")
    fun url(key: String): String = "https://${host(key)}"
    fun oauthClient(app: String): String =
        oauthClients[app] ?: throw GradleException("Brand \"$brandId\" has no OAuth client for $app in $name (brands/$brandId/android.json)")
}

/**
 * One brand (tenant) of the platform: its entry in `brands/brands.json` (the checked copy of AlUmmahNow's
 * `packages/tenancy/brands.json`) and what only Android needs, in `brands/<id>/android.json`.
 */
class Brand(
    val id: String,
    /** A made-up brand CI compiles. It can never be published. */
    val isTest: Boolean,
    val nameEn: String,
    val nameAr: String,
    val shortNameEn: String,
    val shortNameAr: String,
    val fileName: String,
    val userAgent: String,
    val siteTheme: String,
    val windowColor: String,
    val accentColor: String,
    private val environments: Map<String, BrandEnvironment>,
    private val androidIds: Map<String, String>,
    private val urlSchemes: Map<String, String>,
    private val publishedApps: Set<String>
) {
    val isDefault: Boolean get() = id == DEFAULT_BRAND

    /** [env] is a key of the brand file (`production`, `stage`, `qa`). */
    fun environment(env: String): BrandEnvironment =
        environments[env] ?: throw GradleException("Brand \"$id\" has no environment $env")

    fun applicationId(app: String): String =
        androidIds[app] ?: throw GradleException("Brand \"$id\" has no Android application ID for $app (brands/brands.json)")

    /** Whether everyone can open [app]'s Google Play page: another app may then offer it. */
    fun isPublished(app: String): Boolean = app in publishedApps

    fun urlScheme(app: String): String =
        urlSchemes[app] ?: throw GradleException("Brand \"$id\" has no URL scheme for $app (brands/brands.json)")

    /** What the apps read at run time (`BuildBrand` in :core-bridge). */
    fun runtimeJson(): String = JsonOutput.toJson(
        mapOf(
            "id" to id,
            "name" to mapOf("en" to nameEn, "ar" to nameAr),
            "fileName" to fileName,
            "userAgent" to userAgent,
            "siteTheme" to siteTheme,
            "viewerScheme" to urlScheme("viewer"),
            "sites" to environments.values.map { env ->
                mapOf("web" to env.host("web"), "shortLinks" to env.hosts["shortLinks"], "hosts" to env.hosts.values.toList(), "links" to env.links)
            }
        )
    )
}

/** Every brand this repo knows: the real ones, and the test brand. */
class BrandCatalog(val brands: List<Brand>, private val sharedIds: Map<String, String>, private val sharedSchemes: Map<String, String>, val qaSuffix: String) {
    fun brand(id: String): Brand =
        brands.firstOrNull { it.id == id } ?: throw GradleException("Unknown brand \"$id\": brands/ has ${brands.map { it.id }}")

    val real: List<Brand> get() = brands.filterNot { it.isTest }

    /** Admin serves every brand, so its ID and scheme belong to none. */
    fun sharedApplicationId(app: String): String = sharedIds[app] ?: throw GradleException("brands.json has no shared application ID for $app")
    fun sharedUrlScheme(app: String): String = sharedSchemes[app] ?: throw GradleException("brands.json has no shared URL scheme for $app")

    /** The brands Admin offers in [env], in the registry's order. */
    fun adminJson(env: String): String = JsonOutput.toJson(
        real.map { brand ->
            val at = brand.environment(env)
            mapOf(
                "id" to brand.id,
                "name" to mapOf("en" to brand.nameEn, "ar" to brand.nameAr),
                "nameFor" to mapOf("en" to brand.nameEn, "ar" to withLam(brand.nameAr)),
                "apiBaseUrl" to at.url("api"),
                "adminApiBaseUrl" to at.url("adminApi"),
                "authIssuer" to at.url("auth"),
                "authClientId" to at.oauthClient("admin"),
                "siteTheme" to brand.siteTheme,
                "site" to at.url("web"),
                "hosts" to at.hosts.values.toList()
            )
        }
    )

    companion object {
        private const val VERSION = 1
        private val LINKS = setOf("help", "contact", "guidelines", "privacy", "terms")
        private val ID = Regex("^[a-z][a-z0-9-]{1,30}$")

        /** Reads [dir] (`brands/`): `brands.json`, then each `<id>/brands.json`, which holds a test brand. */
        fun load(dir: File): BrandCatalog {
            val main = parse(File(dir, "brands.json"))
            val real = brands(main, dir, isTest = false)
            val test = dir.listFiles { f -> File(f, "brands.json").isFile }.orEmpty().sortedBy { it.name }
                .flatMap { brands(parse(File(it, "brands.json")), dir, isTest = true) }
            val all = real + test
            all.groupBy { it.id }.filterValues { it.size > 1 }.keys.firstOrNull()?.let { throw GradleException("Brand \"$it\" is listed twice in brands/") }
            if (all.none { it.isDefault }) throw GradleException("brands/brands.json has no \"$DEFAULT_BRAND\" brand")
            val shared = main.obj("sharedApps")
            return BrandCatalog(all, shared.obj("android").strings(), shared.obj("urlSchemes").strings(), main.text("qaAppIdSuffix"))
        }

        private fun parse(file: File): Map<*, *> {
            if (!file.isFile) throw GradleException("$file is missing")
            return JsonSlurper().parseText(file.readText(Charsets.UTF_8)) as Map<*, *>
        }

        private fun brands(json: Map<*, *>, dir: File, isTest: Boolean): List<Brand> {
            if (json["version"] != VERSION) throw GradleException("brands.json version ${json["version"]}: this build reads version $VERSION")
            return (json["brands"] as List<*>).map { brand(it as Map<*, *>, dir, isTest) }
        }

        private fun brand(json: Map<*, *>, dir: File, isTest: Boolean): Brand {
            val id = json.text("id")
            if (!ID.matches(id)) throw GradleException("Brand ID \"$id\" is not valid")
            val android = parse(File(dir, "$id/android.json"))
            val envs = json.obj("environments").keys.map { it.toString() }.associateWith { env ->
                val own = android.obj("environments")[env] as? Map<*, *>
                val shared = json.obj("environments").obj(env)
                val links = shared.obj("links").strings()
                (LINKS - links.keys).firstOrNull()?.let { throw GradleException("Brand \"$id\" has no $it link in $env") }
                BrandEnvironment(env, id, shared.obj("hosts").strings(), links, own?.text("passkeyDomain"), own?.obj("oauthClients")?.strings().orEmpty())
            }
            val apps = json.obj("apps")
            return Brand(
                id = id,
                isTest = isTest,
                nameEn = json.obj("name").text("en"),
                nameAr = json.obj("name").text("ar"),
                shortNameEn = android.obj("shortName").text("en"),
                shortNameAr = android.obj("shortName").text("ar"),
                fileName = android.text("fileName"),
                userAgent = android.text("userAgent"),
                siteTheme = android.text("siteTheme"),
                windowColor = android.obj("colors").text("window"),
                accentColor = android.obj("colors").text("accent"),
                environments = envs,
                androidIds = apps.obj("android").strings(),
                urlSchemes = apps.obj("urlSchemes").strings(),
                publishedApps = (android["publishedApps"] as? List<*>).orEmpty().map { it.toString() }.toSet()
            )
        }

        private fun Map<*, *>.obj(key: String): Map<*, *> = this[key] as? Map<*, *> ?: throw GradleException("brands: no \"$key\" in $keys")
        private fun Map<*, *>.text(key: String): String =
            (this[key] as? String)?.takeIf { it.isNotBlank() } ?: throw GradleException("brands: no \"$key\" in $keys")
        private fun Map<*, *>.strings(): Map<String, String> = entries.associate { it.key.toString() to it.value.toString() }
    }
}

/**
 * An Arabic name after the preposition «لـ»: «الأمة الآن» → «للأمة الآن» (the alif of «الـ» goes), «نور» → «لنور», and a
 * name in other letters stays apart («لـ Nimbus»).
 */
internal fun withLam(name: String): String = when {
    name.startsWith("ال") -> "لل" + name.removePrefix("ال").removePrefix("ل")
    name.first() in '\u0621'..'\u064A' -> "ل$name"
    else -> "لـ\u00A0$name"
}

/** A Java string literal, for `buildConfigField`. */
fun javaLiteral(text: String): String = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

fun Project.brandCatalog(): BrandCatalog = BrandCatalog.load(rootProject.file("brands"))

/** The brand this build is for: `-Paun.brand=<id>`, or Al Ummah Now. */
fun Project.activeBrand(): Brand = brandCatalog().brand(providers.gradleProperty("aun.brand").orNull?.takeIf { it.isNotBlank() } ?: DEFAULT_BRAND)

/**
 * Whether this app has its Firebase config (`google-services.json`: owner-supplied, never committed). Without it the
 * app builds and runs with push off. Another brand needs its own file: one that names its application ID.
 */
fun Project.firebaseConfigured(app: String): Boolean {
    val files = listOf("google-services.json", "src/qa/google-services.json", "src/prod/google-services.json").map { file(it) }.filter { it.exists() }
    val brand = activeBrand()
    return if (brand.isDefault) files.isNotEmpty() else files.any { brand.applicationId(app) in it.readText() }
}
