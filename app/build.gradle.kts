import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing key, from keystore.properties in the project root (kept out of git). Without
// that file the release APK stays unsigned, which is how F-Droid builds it before copying over
// the signature of the published APK.
val keystoreProperties = rootProject.file("keystore.properties").takeIf { it.isFile }?.let { file ->
    Properties().apply { file.inputStream().use(::load) }
}

android {
    namespace = "com.umfluten.lighttimeclouds"
    // Compose asks for 37.1. targetSdk, which decides how Android treats the app, stays at 37.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.umfluten.lighttimeclouds"
        minSdk = 26
        targetSdk = 37
        // The version is the release date: (year - 2026).month.day-n, n counting that day's
        // releases. versionCode is (year - 2026) * 1000000 + month * 10000 + day * 100 + n, so it
        // keeps rising. Both stay literals, as F-Droid reads them from this file.
        versionCode = 123101
        versionName = "0.12.31-1"
    }

    signingConfigs {
        if (keystoreProperties != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            // R8 drops unused code from Compose and the other libraries, then unused resources.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // No encrypted dependency metadata in the APK signing block: F-Droid cannot verify it and
    // rejects builds that contain it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    androidResources {
        // Lists the translations (values-xx) for the per-app language setting from Android 13 on.
        generateLocaleConfig = true
        // Only the languages the app itself is translated into; the libraries' other translations
        // would only make a few system texts (e.g. for accessibility) foreign in an English app.
        localeFilters += listOf("en", "de", "es", "fr")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric reaches into JDK internals that newer JDKs no longer open by default.
            it.jvmArgs(
                "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--enable-native-access=ALL-UNNAMED",
            )
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime.ktx)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}

/** Copies the license files from the project root into the APK's assets, for the app's license page. */
abstract class CopyLicenseAssets : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val licenseFiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val dir = outputDir.get().asFile
        dir.deleteRecursively()
        dir.mkdirs()
        licenseFiles.forEach { it.copyTo(dir.resolve(it.name)) }
    }
}

val copyLicenseAssets = tasks.register<CopyLicenseAssets>("copyLicenseAssets") {
    licenseFiles.from(rootProject.file("LICENSE.md"), rootProject.file("THIRD_PARTY_NOTICES.md"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyLicenseAssets, CopyLicenseAssets::outputDir)
    }
}

// Every library compiled into the release APK must be named in THIRD_PARTY_NOTICES.md by its Maven
// group (`group` or a prefix as `prefix.*`), so a new dependency fails the tests until its license
// is listed there.
val checkThirdPartyNotices = tasks.register("checkThirdPartyNotices") {
    description = "Checks that THIRD_PARTY_NOTICES.md covers every library in the release APK."
    val notices = rootProject.layout.projectDirectory.file("THIRD_PARTY_NOTICES.md")
    val groups = configurations.named("releaseRuntimeClasspath").flatMap { configuration ->
        configuration.incoming.resolutionResult.rootComponent.map { root ->
            val seen = mutableSetOf<ResolvedComponentResult>()
            val queue = ArrayDeque(listOf(root))
            while (queue.isNotEmpty()) {
                val component = queue.removeFirst()
                if (!seen.add(component)) continue
                component.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { queue.add(it.selected) }
            }
            seen.mapNotNull { (it.id as? ModuleComponentIdentifier)?.group }.toSortedSet()
        }
    }
    inputs.file(notices)
    inputs.property("groups", groups)
    doLast {
        val named = Regex("`([A-Za-z0-9_.-]+?)(\\.\\*)?`").findAll(notices.asFile.readText())
            .map { it.groupValues[1] to it.groupValues[2].isNotEmpty() }.toList()
        val missing = groups.get().filterNot { group ->
            named.any { (name, isPrefix) -> group == name || (isPrefix && group.startsWith("$name.")) }
        }
        check(missing.isEmpty()) { "THIRD_PARTY_NOTICES.md names no license for: ${missing.joinToString()}" }
    }
}

tasks.withType<Test>().configureEach { dependsOn(checkThirdPartyNotices) }
