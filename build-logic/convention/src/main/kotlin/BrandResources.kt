import com.android.build.api.dsl.CommonExtension
import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.api.variant.Variant
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.register
import org.w3c.dom.Element

/**
 * Fills the brand into a module's `src/main/brand` XML files, the resources that name the brand. They use
 * `{brand}`, `{brand_short}` (launcher), `{brand_li}` (Arabic «لـ» joined to the name) and the build's own values.
 */
object BrandTemplates {
    private val TOKEN = Regex("\\{([a-z_]+)\\}")

    /** An Arabic letter right before the name: a joined prefix, which changes a name that starts with «الـ». */
    private val JOINED = Regex("[\\u0621-\\u064A\\u0640]\\{brand(_short)?\\}")

    fun tokens(brand: Brand): Map<String, String> = mapOf(
        "en:brand" to escape(brand.nameEn),
        "ar:brand" to escape(brand.nameAr),
        "en:brand_short" to escape(brand.shortNameEn),
        "ar:brand_short" to escape(brand.shortNameAr),
        "en:brand_li" to escape(brand.nameEn),
        "ar:brand_li" to escape(withLam(brand.nameAr)),
        "color_window" to brand.windowColor,
        "color_accent" to brand.accentColor
    )

    /** The app's side of Digital Asset Links: one include per passkey domain. */
    fun assetStatements(domains: List<String>): String =
        domains.joinToString(",", "[", "]") { "{\\\"include\\\": \\\"https://$it/.well-known/assetlinks.json\\\"}" }

    /** Text as an Android string resource holds it. */
    fun escape(text: String): String = text.replace("\\", "\\\\").replace("&", "&amp;").replace("<", "&lt;").replace("'", "\\'").replace("\"", "\\\"")

    fun fill(text: String, language: String, tokens: Map<String, String>, where: String): String {
        JOINED.find(text)?.let { throw GradleException("$where: \"${it.value}\" joins a prefix to the brand name. Use {brand_li}, or a separate word.") }
        return TOKEN.replace(text) { m ->
            tokens["$language:${m.groupValues[1]}"] ?: tokens[m.groupValues[1]] ?: throw GradleException("$where: unknown placeholder ${m.value}")
        }
    }

    /** Every translatable string exists in English and Arabic. */
    fun missingTranslations(templates: File): List<String> {
        fun names(dir: String) = File(templates, dir).listFiles { f -> f.extension == "xml" }.orEmpty().flatMap { file ->
            val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            (0 until strings.length).map { strings.item(it) as Element }.filter { it.getAttribute("translatable") != "false" }.map { it.getAttribute("name") }
        }.toSet()
        val en = names("values")
        val ar = names("values-ar")
        return (en - ar).map { "$it has no Arabic" } + (ar - en).map { "$it has no English" }
    }
}

@CacheableTask
abstract class BrandResourcesTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val templates: DirectoryProperty

    @get:Input
    abstract val tokens: MapProperty<String, String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun generate() {
        val from = templates.get().asFile
        val to = output.get().asFile
        to.deleteRecursively()
        BrandTemplates.missingTranslations(from).takeIf { it.isNotEmpty() }?.let { throw GradleException("$from:\n" + it.joinToString("\n")) }
        from.walkTopDown().filter { it.isFile && it.extension == "xml" }.forEach { file ->
            val path = file.relativeTo(from).path
            val language = if ("ar" in file.parentFile.name.split('-')) "ar" else "en"
            val filled = BrandTemplates.fill(file.readText(Charsets.UTF_8), language, tokens.get(), "src/main/brand/$path")
            File(to, path).apply { parentFile.mkdirs() }.writeText(filled, Charsets.UTF_8)
        }
    }
}

/** Generates the module's brand resources for every variant, and adds the brand's own art (`src/brand-<id>/res`). */
internal fun Project.configureBrandResources(android: CommonExtension, brand: Brand, extra: (Variant) -> Map<String, String> = { emptyMap() }) {
    if (file("src/brand-$DEFAULT_BRAND/res").isDirectory) {
        // Never Al Ummah Now's art in another brand's app.
        if (!file("src/brand-${brand.id}/res").isDirectory) throw GradleException("$path has no art for brand \"${brand.id}\": add src/brand-${brand.id}/res")
        android.sourceSets.getByName("main").res.directories.add("src/brand-${brand.id}/res")
    }
    if (!file("src/main/brand").isDirectory) return
    (extensions.getByName("androidComponents") as AndroidComponentsExtension<*, *, *>).onVariants { variant ->
        val task = tasks.register<BrandResourcesTask>("generate${variant.name.replaceFirstChar(Char::uppercaseChar)}BrandResources") {
            templates.set(layout.projectDirectory.dir("src/main/brand"))
            tokens.set(BrandTemplates.tokens(brand) + extra(variant))
        }
        variant.sources.res?.addGeneratedSourceDirectory(task, BrandResourcesTask::output)
    }
}

/** Each brand but Al Ummah Now builds in a folder of its own, so the two never mix. */
internal fun Project.configureBrandBuildDirectory(brand: Brand) {
    if (!brand.isDefault) layout.buildDirectory.set(layout.projectDirectory.dir("build/brand-${brand.id}"))
}
