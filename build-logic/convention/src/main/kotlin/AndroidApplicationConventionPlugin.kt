import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.VariantDimension
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.provider.ListProperty
import org.gradle.kotlin.dsl.configure

/**
 * Every app gets an `env` flavour dimension: `qa` talks to the brand's QA hosts, `prod` to production.
 * QA builds carry an applicationId suffix so both can be installed side by side.
 *
 * The brand (docs/BRANDS.md) is not a flavour: a flavour would rename every variant, task and artifact the release uses.
 * `-Paun.brand=<id>` picks it for the whole build, and without it the build is Al Ummah Now's.
 */
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        val catalog = brandCatalog()
        val brand = activeBrand()
        val app = BrandedApp.of(name)
        if (app.shared && !brand.isDefault) throw GradleException("$name is one app for every brand: build it without -Paun.brand")
        val applicationId = if (app.shared) catalog.sharedApplicationId(app.id) else brand.applicationId(app.id)
        configureBrandBuildDirectory(brand)
        pluginManager.apply("com.android.application")
        extensions.configure<ApplicationExtension> {
            configureAndroidCommon(this)
            defaultConfig.targetSdk = AunAndroid.TARGET_SDK
            // AGP needs llvm-objcopy for bundle metadata and llvm-strip for the runtime libraries.
            ndkVersion = "29.0.14206865"
            buildFeatures.buildConfig = true
            defaultConfig.applicationId = applicationId
            buildConfigField(defaultConfig, "BRAND_ID", brand.id)
            app.scheme?.let { key ->
                val scheme = if (app.shared) catalog.sharedUrlScheme(key) else brand.urlScheme(key)
                buildConfigField(defaultConfig, "URL_SCHEME", scheme)
                defaultConfig.manifestPlaceholders["urlScheme"] = scheme
            }
            flavorDimensions += "env"
            productFlavors {
                create("qa") {
                    dimension = "env"
                    applicationIdSuffix = catalog.qaSuffix
                    versionNameSuffix = "-qa"
                }
                create("prod") { dimension = "env" }
                ENVIRONMENTS.forEach { (flavor, environment) ->
                    getByName(flavor) {
                        val at = brand.environment(environment)
                        buildConfigField(this, "API_BASE_URL", at.url("api"))
                        buildConfigField(this, "WEB_BASE_URL", at.url("web"))
                        // admin-api: the site theme (`GET /public/site-theme`) every app shows, and the Admin app's API
                        buildConfigField(this, "ADMIN_API_BASE_URL", at.url("adminApi"))
                        // The site's live connection (`/ws`): the viewer hears the channel's decision on a waiting comment
                        buildConfigField(this, "REALTIME_HOST", at.host("realtime"))
                        buildConfigField(this, "ENV_NAME", flavor)
                        buildConfigField(this, "WEB_HOST", at.host("web"))
                        buildConfigField(this, "SHORT_LINK_HOST", at.host("shortLinks"))
                        // Public native OAuth clients (PKCE required; AlUmmahNowAuth migrations). Client ids are not secrets.
                        app.oauth?.let {
                            buildConfigField(this, "AUTH_ISSUER", at.url("auth"))
                            buildConfigField(this, "AUTH_CLIENT_ID", at.oauthClient(it))
                        }
                        // Studio and Upload open the Studio app of the same brand and environment
                        if (target.name == "viewer-mobile") {
                            val studio = brand.applicationId("studio") + if (flavor == "qa") catalog.qaSuffix else ""
                            buildConfigField(this, "STUDIO_APP_ID", studio)
                            buildConfigField("boolean", "STUDIO_PUBLISHED", (flavor == "prod" && brand.isPublished("studio")).toString())
                            manifestPlaceholders["studioAppId"] = studio
                        }
                        if (app.shared) buildConfigField(this, "BRANDS", catalog.adminJson(environment))
                        // Android App Links hosts, each verified against its assetlinks.json.
                        manifestPlaceholders["webHost"] = at.host("web")
                        manifestPlaceholders["shortLinkHost"] = at.host("shortLinks")
                    }
                }
            }
            configureBrandResources(this, brand) { variant ->
                val environment = ENVIRONMENTS.getValue(variant.productFlavors.first { it.first == "env" }.second)
                val brands = if (app.shared) catalog.real else listOf(brand)
                mapOf("asset_statements" to BrandTemplates.assetStatements(brands.map { it.environment(environment).passkeyDomain }))
            }
            // Release signing, in order: the owner's upload key (docs/RELEASE.md), else the pre-release
            // key CI keeps for GitHub pre-releases (installable, updatable, never accepted by Play), else
            // unsigned. Both come only from CI environment variables; nothing is in the repo. Another brand has its own
            // keys (AUN_UPLOAD_<BRAND>, AUN_PRERELEASE_<BRAND>) and is never signed with Al Ummah Now's.
            val keySuffix = if (brand.isDefault) "" else "_" + brand.id.uppercase().replace('-', '_')
            fun keystore(prefix: String, name: String) = System.getenv("${prefix}_KEYSTORE_PATH")
                ?.takeIf { it.isNotBlank() && file(it).exists() }
                ?.let { path ->
                    signingConfigs.create(name) {
                        storeFile = file(path)
                        storePassword = System.getenv("${prefix}_KEYSTORE_PASSWORD")
                        keyAlias = System.getenv("${prefix}_KEY_ALIAS")
                        keyPassword = System.getenv("${prefix}_KEY_PASSWORD")
                    }
                }
            val releaseSigning = keystore("AUN_UPLOAD$keySuffix", "upload") ?: keystore("AUN_PRERELEASE$keySuffix", "prerelease")
                // CI test artifacts: `-PaunDebugSignRelease=true` signs release builds with the debug key.
                ?: signingConfigs.getByName("debug").takeIf { providers.gradleProperty("aunDebugSignRelease").orNull == "true" }
            // Every install carries both languages. Split by language, Play installs only those of the device, and the app's
            // own language switch then showed English texts in an Arabic layout until Play had fetched the Arabic ones.
            // scripts/check-bundle-languages.py checks the built bundles.
            bundle.language.enableSplit = false
            buildTypes {
                getByName("release") {
                    ndk.debugSymbolLevel = "FULL"
                    if (releaseSigning != null) signingConfig = releaseSigning
                    isMinifyEnabled = true
                    isShrinkResources = true
                    proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
                }
            }
        }
        if (name in setOf("viewer-mobile", "viewer-tv", "studio-mobile", "admin-mobile")) {
            configureReleaseAdvertisingIdCheck()
        }
        configurePlayBrand(brand)
    }

    private fun buildConfigField(target: VariantDimension, name: String, value: String) = target.buildConfigField("String", name, javaLiteral(value))

    private companion object {
        /** Env flavour to the environment's key in the brand file. */
        val ENVIRONMENTS = mapOf("qa" to "qa", "prod" to "production")
    }
}

/** What one app module is called in the brand file. */
private class BrandedApp(
    val id: String,
    val oauth: String? = id,
    val scheme: String? = id,
    /** One app for every brand. */
    val shared: Boolean = false
) {
    companion object {
        private val modules = mapOf(
            "viewer-mobile" to BrandedApp("viewer"),
            // Google Play Instant shares the installed viewer's application ID, and has no sign-in.
            "viewer-instant" to BrandedApp("viewer", oauth = null, scheme = null),
            // Signs in with a code on another device: no redirect.
            "viewer-tv" to BrandedApp("tv", scheme = null),
            "studio-mobile" to BrandedApp("studio"),
            "admin-mobile" to BrandedApp("admin", shared = true)
        )

        fun of(module: String): BrandedApp = modules[module] ?: throw GradleException("$module is not in BrandedApp: add its names in the brand file")
    }
}

/**
 * Another brand's Play listing is `src/brand-<id>/play`, read instead of Al Ummah Now's `src/main/play`. The test
 * brand is never published.
 */
private fun Project.configurePlayBrand(brand: Brand) {
    if (brand.isDefault) return
    val listing = layout.projectDirectory.dir("src/brand-${brand.id}/play")
    tasks.matching { it.javaClass.name.startsWith("com.github.triplet.gradle.play.tasks.GenerateResources") }.configureEach {
        @Suppress("UNCHECKED_CAST")
        (property("resSrcDirs") as ListProperty<Directory>).set(listOf(listing))
        (property("resSrcTree") as ConfigurableFileCollection).setFrom(listing)
    }
    if (brand.isTest) {
        val id = brand.id
        tasks.matching { task -> listOf("publish", "promote", "upload").any(task.name::startsWith) }.configureEach {
            doFirst { throw GradleException("Brand \"$id\" is a test brand: it is never published") }
        }
    }
}
