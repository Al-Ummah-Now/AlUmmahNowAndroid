import groovy.json.JsonSlurper
import java.io.File
import javax.imageio.ImageIO
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction

/**
 * Checks the Play store listings kept as files in Gradle Play Publisher's layout (`<app>/src/<set>/play/`):
 * Play's length limits, the same files in English (`en-US`) and Arabic (`ar`), nothing empty, and the copy-tone
 * words the platform never uses for itself (CLAUDE.md, wiki "Copy Tone Guide").
 */
object StoreListingRules {
    val LOCALES = setOf("en-US", "ar")
    val LIMITS = mapOf("title.txt" to 30, "short-description.txt" to 80, "full-description.txt" to 4000, "video-url.txt" to 500)
    val REQUIRED = setOf("title.txt", "short-description.txt", "full-description.txt")
    const val RELEASE_NOTES_LIMIT = 500

    /**
     * Checked-in graphics (GPP folder name to Play's required size), drawn by scripts/play-graphics.py. Screenshots are
     * generated and gitignored.
     */
    val GRAPHICS = mapOf("icon" to (512 to 512), "feature-graphic" to (1024 to 500), "tv-banner" to (1280 to 720))

    /** Every app's listing needs these in each language; a TV app also needs [TV_GRAPHICS]. */
    val REQUIRED_GRAPHICS = setOf("icon", "feature-graphic")
    val TV_GRAPHICS = setOf("tv-banner")

    /** Modules whose app is an Android TV app (Play shows a TV banner for them). */
    val TV_MODULES = setOf("viewer-tv")

    /** Play refuses an alpha channel in these, and an icon over 1 MB. */
    private val OPAQUE = setOf("feature-graphic", "tv-banner")
    private const val ICON_MAX_BYTES = 1024 * 1024

    /** Words the interface never uses for the platform (en, ar). Content categories don't appear in listings. */
    private val BANNED = listOf(
        "lesson", "lecture", "course", "library", "beneficial knowledge", "binge",
        "دروس", "درس", "محاضرات", "محاضرة", "مكتبة", "العلم النافع", "فيديو", "فيديوهات"
    )

    /** Problems found under one `play/` directory; empty when it is fine. */
    fun check(play: File): List<String> {
        val problems = mutableListOf<String>()
        fun rel(f: File) = f.relativeTo(play.parentFile.parentFile.parentFile).path
        fun text(f: File) = f.readText(Charsets.UTF_8).trim()

        val listings = File(play, "listings")
        val locales = listings.listFiles { f -> f.isDirectory }?.associateBy { it.name }.orEmpty()
        if (locales.keys != LOCALES) problems += "${rel(listings)}: locales ${locales.keys.sorted()} must be exactly ${LOCALES.sorted()}"
        val fileSets = locales.mapValues { (_, dir) -> dir.listFiles { f -> f.isFile && f.extension == "txt" }.orEmpty().map { it.name }.toSet() }
        fileSets.forEach { (locale, files) ->
            (REQUIRED - files).forEach { problems += "${rel(listings)}/$locale: missing $it" }
        }
        if (fileSets.values.distinct().size > 1) problems += "${rel(listings)}: en-US and ar must have the same files ($fileSets)"
        locales.values.forEach { dir ->
            dir.listFiles { f -> f.isFile && f.extension == "txt" }.orEmpty().forEach { f ->
                val t = text(f)
                val limit = LIMITS[f.name]
                when {
                    limit == null -> problems += "${rel(f)}: not a Play listing file (${LIMITS.keys.sorted()})"
                    t.isEmpty() -> problems += "${rel(f)}: empty"
                    t.codePointCount(0, t.length) > limit -> problems += "${rel(f)}: ${t.codePointCount(0, t.length)} characters, Play allows $limit"
                }
                if (f.name == "video-url.txt" && t.isNotEmpty() && !t.startsWith("https://")) problems += "${rel(f)}: must be an https URL"
                banned(t).forEach { problems += "${rel(f)}: copy tone, avoid \"$it\"" }
            }
        }

        val module = play.parentFile.parentFile.parentFile.name
        problems += graphics(locales, REQUIRED_GRAPHICS + if (module in TV_MODULES) TV_GRAPHICS else emptySet(), ::rel)

        val notes = File(play, "release-notes")
        if (notes.isDirectory) {
            val noteLocales = notes.listFiles { f -> f.isDirectory }.orEmpty().associateBy { it.name }
            if (noteLocales.keys != LOCALES) problems += "${rel(notes)}: locales ${noteLocales.keys.sorted()} must be exactly ${LOCALES.sorted()}"
            val tracks = noteLocales.mapValues { (_, d) -> d.listFiles { f -> f.isFile }.orEmpty().map { it.name }.toSet() }
            if (tracks.values.distinct().size > 1) problems += "${rel(notes)}: en-US and ar must have notes for the same tracks ($tracks)"
            noteLocales.values.flatMap { it.listFiles { f -> f.isFile }.orEmpty().toList() }.forEach { f ->
                val t = text(f)
                if (t.isEmpty()) problems += "${rel(f)}: empty"
                if (t.length > RELEASE_NOTES_LIMIT) problems += "${rel(f)}: ${t.length} characters, Play allows $RELEASE_NOTES_LIMIT"
                banned(t).forEach { problems += "${rel(f)}: copy tone, avoid \"$it\"" }
            }
        }
        return problems
    }

    /** The [required] graphics, one PNG or JPEG of Play's size per graphic folder, and the same graphics in en-US and ar. */
    private fun graphics(locales: Map<String, File>, required: Set<String>, rel: (File) -> String): List<String> {
        val problems = mutableListOf<String>()
        val kinds = locales.mapValues { (_, dir) ->
            File(dir, "graphics").listFiles { f -> f.isDirectory && !f.name.endsWith("-screenshots") }.orEmpty()
                .associateBy { it.name }
        }
        if (kinds.values.map { it.keys }.distinct().size > 1) {
            problems += "listings: en-US and ar must have the same graphics (${kinds.mapValues { it.value.keys.sorted() }})"
        }
        kinds.forEach { (locale, found) ->
            (required - found.keys).sorted().forEach {
                problems += "${rel(locales.getValue(locale))}/graphics: missing $it (scripts/play-graphics.py draws it)"
            }
        }
        kinds.values.flatMap { it.values }.forEach { dir ->
            val size = GRAPHICS[dir.name]
            val files = dir.listFiles { f -> f.isFile && !f.name.startsWith(".") }.orEmpty()
            when {
                size == null -> problems += "${rel(dir)}: not a checked-in Play graphic (${GRAPHICS.keys.sorted()})"
                files.size != 1 -> problems += "${rel(dir)}: needs exactly one image, has ${files.size}"
                else -> {
                    val f = files.single()
                    val image = if (f.extension.lowercase() in setOf("png", "jpg", "jpeg")) runCatching { ImageIO.read(f) }.getOrNull() else null
                    when {
                        image == null -> problems += "${rel(f)}: not a PNG or JPEG"
                        image.width to image.height != size ->
                            problems += "${rel(f)}: ${image.width}×${image.height}, Play needs ${size.first}×${size.second}"
                        dir.name in OPAQUE && image.colorModel.hasAlpha() -> problems += "${rel(f)}: has an alpha channel, Play refuses it"
                        dir.name == "icon" && f.length() > ICON_MAX_BYTES -> problems += "${rel(f)}: ${f.length()} bytes, Play allows 1 MB"
                    }
                }
            }
        }
        return problems
    }

    /** Said of an app, these claim it is made for children (owner decision E20-D1: 13 and over). */
    private val CHILDREN = Regex("""\bfor\s+(kids|children)\b|(?<![\u0621-\u064A])[وف]?لل?(أطفال|اطفال|صغار)""")

    private fun banned(text: String): List<String> {
        val lower = text.lowercase()
        return BANNED.filter { lower.contains(it) } + CHILDREN.findAll(lower).map { it.value }
    }
}

/** Always runs (a few small files): its inputs span the repo, so no up-to-date tracking. */
abstract class CheckStoreListingsTask : DefaultTask() {
    @get:Internal
    abstract val root: DirectoryProperty

    @TaskAction
    fun check() {
        val dirs = root.get().asFile.walkTopDown()
            .onEnter { it.name != "build" && it.name != ".gradle" && !it.name.startsWith(".") }
            .filter { it.isDirectory && it.name == "play" && it.parentFile.parentFile.name == "src" }
            .toList()
        if (dirs.isEmpty()) throw GradleException("No store listings found (expected <app>/src/main/play/)")
        val problems = dirs.flatMap { StoreListingRules.check(it) } + dataSafetySources(root.get().asFile) +
            contentRatingProblems(root.get().asFile)
        if (problems.isNotEmpty()) throw GradleException("Store listings:\n" + problems.joinToString("\n") { "  - $it" })
        logger.lifecycle("Store listings OK: ${dirs.joinToString { it.relativeTo(root.get().asFile).path }}")
    }
}

/** Every source file cited in `store/play/data-safety.csv` must still exist, so a refactor flags the answers for review. */
internal fun dataSafetySources(root: File): List<String> {
    val csv = File(root, "store/play/data-safety.csv")
    if (!csv.isFile) return listOf("store/play/data-safety.csv is missing")
    return csv.readLines().drop(1).filter { it.isNotBlank() }.flatMap { line ->
        line.substringAfterLast(',').split(';').map { it.trim().trim('"') }.filter { it.isNotEmpty() }
            .filterNot { File(root, it).exists() }
            .map { "store/play/data-safety.csv cites $it, which no longer exists: re-check that answer" }
    }
}

private val RATED_APPS = setOf("viewer", "viewer-tv", "studio")

/** `store/play/content-rating.json` (wiki E20 §4.1): every question answered for every public app, 13 and over, cited files exist. */
internal fun contentRatingProblems(root: File): List<String> {
    val name = "store/play/content-rating.json"
    val file = File(root, name)
    if (!file.isFile) return listOf("$name is missing")
    val json = runCatching { JsonSlurper().parse(file) as Map<*, *> }.getOrElse { return listOf("$name is not valid JSON: ${it.message}") }
    val questions = (json["questions"] as? List<*>).orEmpty().map { it.toString() }.toSet()
    val apps = (json["apps"] as? Map<*, *>).orEmpty()
    val problems = mutableListOf<String>()
    if (questions.isEmpty()) problems += "$name: no questions"
    if (apps.keys != RATED_APPS) problems += "$name: apps ${apps.keys} must be exactly $RATED_APPS"
    apps.forEach { (app, value) ->
        val entry = value as? Map<*, *> ?: emptyMap<Any, Any>()
        val answers = (entry["answers"] as? Map<*, *>).orEmpty().entries.associate { it.key.toString() to it.value?.toString().orEmpty() }
        (questions - answers.keys).forEach { problems += "$name: $app has no answer for $it" }
        (answers.keys - questions).forEach { problems += "$name: $app answers $it, which is not a question" }
        answers.filterValues { it.isBlank() }.keys.forEach { problems += "$name: $app has an empty answer for $it" }
        if (answers["targetAudience"].orEmpty().split(',').any { (it.trim().takeWhile(Char::isDigit).toIntOrNull() ?: 0) < 13 }) {
            problems += "$name: $app targets an audience under 13 (owner decision E20-D1: 13 and over)"
        }
        val sources = (entry["sources"] as? List<*>).orEmpty().map { it.toString() }
        if (sources.isEmpty()) problems += "$name: $app cites no source"
        sources.filterNot { File(root, it).exists() }.forEach { problems += "$name: $app cites $it, which no longer exists: re-check that answer" }
    }
    return problems
}

/** Root-project plugin: `./gradlew checkStoreListings` (run by CI's static checks). */
class StoreListingsPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.tasks.register("checkStoreListings", CheckStoreListingsTask::class.java) {
            group = "verification"
            description = "Checks Play store listing files: limits, en/ar parity, copy tone."
            root.set(target.layout.projectDirectory)
        }
    }
}
