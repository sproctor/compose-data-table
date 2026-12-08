import com.seanproctor.datatable.configureKotlinMultiplatform
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

class LibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("com.android.kotlin.multiplatform.library")
                apply("org.jetbrains.kotlin.multiplatform")
                apply("org.jetbrains.compose")
                apply("org.jetbrains.kotlin.plugin.compose")
            }
            extensions.configure<KotlinMultiplatformExtension> {
                configureKotlinMultiplatform(this)
            }
            // The library modules have no tests, so the Compose plugin's check that JS UI tests
            // can load Skiko (it requires an executable JS binary) doesn't apply.
            tasks.matching { it.name.startsWith("checkComposeUiTestConfiguration") }.configureEach {
                enabled = false
            }
        }
    }
}
