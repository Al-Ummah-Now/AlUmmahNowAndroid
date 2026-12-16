import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

abstract class VerifyReleaseAdvertisingId : DefaultTask() {
    @get:InputFile
    abstract val mergedManifest: RegularFileProperty

    @get:Input
    abstract val advertisingDependencies: ListProperty<String>

    @TaskAction
    fun verify() {
        val manifest = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder().parse(mergedManifest.get().asFile)
        val elements = manifest.getElementsByTagName("*")
        val permission = "com.google.android.gms.permission.AD_ID"
        val declaresPermission = (0 until elements.length).any { index ->
            val element = elements.item(index) as Element
            element.tagName.startsWith("uses-permission") &&
                element.getAttributeNS("http://schemas.android.com/apk/res/android", "name") == permission
        }
        val violations = buildList {
            if (declaresPermission) add("Merged manifest declares $permission.")
            val dependencies = advertisingDependencies.get()
            if (dependencies.isNotEmpty()) add("Release runtime dependencies: ${dependencies.joinToString()}.")
        }
        if (violations.isNotEmpty()) throw GradleException(violations.joinToString("\n"))
    }
}

internal fun Project.configureReleaseAdvertisingIdCheck() {
    extensions.configure<ApplicationAndroidComponentsExtension> {
        onVariants(selector().withBuildType("release")) { variant ->
            val variantName = variant.name.replaceFirstChar(Char::uppercaseChar)
            val verify = tasks.register<VerifyReleaseAdvertisingId>("verify${variantName}AdvertisingId") {
                mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                advertisingDependencies.set(variant.runtimeConfiguration.incoming.resolutionResult.rootComponent.map { root ->
                    val seen = mutableSetOf(root.id)
                    val pending = ArrayDeque(listOf(root))
                    val banned = mutableListOf<String>()
                    while (pending.isNotEmpty()) {
                        val component = pending.removeFirst()
                        val id = component.id
                        if (id is ModuleComponentIdentifier && isAdvertisingDependency(id)) {
                            banned.add(id.displayName)
                        }
                        component.dependencies.filterIsInstance<ResolvedDependencyResult>()
                            .filter { !it.isConstraint && seen.add(it.selected.id) }
                            .forEach { pending.addLast(it.selected) }
                    }
                    banned.sorted()
                })
            }
            val guardedTasks = setOf(
                "assemble$variantName",
                "package${variantName}Bundle",
                "publish${variantName}Bundle",
                "check",
            )
            tasks.matching { it.name in guardedTasks }.configureEach { dependsOn(verify) }
        }
    }
}

private fun isAdvertisingDependency(id: ModuleComponentIdentifier) = when (id.group) {
    "com.google.android.gms" ->
        id.module == "play-services-ads-identifier" || id.module.startsWith("play-services-measurement")
    "com.google.firebase" -> id.module == "firebase-analytics"
    else -> false
}
