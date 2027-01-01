import java.util.Properties
import org.gradle.jvm.toolchain.JavaLanguageVersion

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "in.caffeinelabs.cassettecat"
    compileSdk = 37
    // Lists the app's translations for Android 13+'s per-app language setting.
    androidResources.generateLocaleConfig = true
    // Texts a language lacks show in English.
    lint.disable += "MissingTranslation"
    // Extracts the native libraries' debug symbols for Play; CI installs this version.
    ndkVersion = "28.2.13676358"

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // The current release, used when the build isn't told one. F-Droid reads its version from these two lines, so a
    // release updates both.
    val releaseVersionName = "1.13.2"
    val releaseVersionCode = 37

    val appVersionName = System.getenv("GITHUB_REF_NAME")?.takeIf { it.startsWith("v") }?.removePrefix("v")
        ?: (project.findProperty("versionName") as? String)
        ?: releaseVersionName

    val isProductionRelease = System.getenv("REQUIRE_PRODUCTION_SIGNING") == "true" &&
        gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
    val explicitVersionCode = System.getenv("VERSION_CODE")
    val appVersionCode = if (explicitVersionCode != null) {
        val parsed = explicitVersionCode.toIntOrNull()
        if (isProductionRelease && (parsed == null || parsed !in 1..2_100_000_000)) {
            error("Production VERSION_CODE must be an integer from 1 through 2100000000")
        }
        parsed ?: (project.findProperty("versionCode") as? String)?.toIntOrNull() ?: releaseVersionCode
    } else {
        if (isProductionRelease) error("Production VERSION_CODE is required")
        (project.findProperty("versionCode") as? String)?.toIntOrNull() ?: releaseVersionCode
    }

    defaultConfig {
        applicationId = "in.caffeinelabs.cassettecat"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        // Last.fm needs the project's own API account; builds without one leave Last.fm out.
        listOf("LASTFM_API_KEY", "LASTFM_API_SECRET").forEach { name ->
            val value = ((project.findProperty(name) as? String) ?: System.getenv(name) ?: "").trim()
            buildConfigField("String", name, "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
        }
        // F-Droid updates the apps it builds itself, so its build (updateChecks=false) never asks GitHub for new versions.
        buildConfigField("boolean", "UPDATE_CHECKS", ((project.findProperty("updateChecks") as? String) != "false").toString())
    }

    signingConfigs {
        create("release") {
            // Load from keystore.properties file if it exists (local dev)
            val keystoreProps = Properties()
            val keystoreFile = rootProject.file("keystore.properties")
            if (keystoreFile.exists()) keystoreProps.load(keystoreFile.inputStream())

            val keystorePath = System.getenv("KEYSTORE_FILE")
                ?: keystoreProps.getProperty("RELEASE_STORE_FILE")
                ?: (project.findProperty("RELEASE_STORE_FILE") as? String)
            if (!keystorePath.isNullOrEmpty() && file(keystorePath).exists()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                    ?: keystoreProps.getProperty("RELEASE_STORE_PASSWORD")
                    ?: (project.findProperty("RELEASE_STORE_PASSWORD") as? String) ?: ""
                keyAlias = System.getenv("KEY_ALIAS")
                    ?: keystoreProps.getProperty("RELEASE_KEY_ALIAS")
                    ?: (project.findProperty("RELEASE_KEY_ALIAS") as? String) ?: ""
                keyPassword = System.getenv("KEY_PASSWORD")
                    ?: keystoreProps.getProperty("RELEASE_KEY_PASSWORD")
                    ?: (project.findProperty("RELEASE_KEY_PASSWORD") as? String) ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Puts the native libraries' debug symbols in the App Bundle, so Play can read native crashes and ANRs.
            ndk.debugSymbolLevel = "FULL"
            val releaseSigning = signingConfigs.getByName("release")
            val hasProductionSigning = releaseSigning.storeFile?.exists() == true &&
                !releaseSigning.storePassword.isNullOrBlank() &&
                !releaseSigning.keyAlias.isNullOrBlank() &&
                !releaseSigning.keyPassword.isNullOrBlank()
            if (isProductionRelease && !hasProductionSigning) {
                error("Release signing is required in CI")
            }
            if (hasProductionSigning) {
                signingConfig = releaseSigning
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Test builds are signed with another key, so they install beside the released app instead of over it.
        // The launcher shortcuts in res/xml/shortcuts.xml still open the released app.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
        }
    }
}

// What's New reads the release notes from the repository's changelog.
abstract class CopyChangelog : DefaultTask() {
    @get:InputFile
    abstract val changelog: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        changelog.get().asFile.copyTo(outputDir.get().file("CHANGELOG.md").asFile, overwrite = true)
    }
}

val copyChangelog = tasks.register<CopyChangelog>("copyChangelog") {
    changelog.set(rootProject.layout.projectDirectory.file("../CHANGELOG.md"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyChangelog, CopyChangelog::outputDir)
    }
}

tasks.withType<Test>().configureEach {
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(17))
        }
    )
}

dependencies {
    // Android lint runs with its own copies of the build libraries pinned in ../build.gradle.kts; keep these patched too.
    constraints {
        add("androidLintTool", "org.bouncycastle:bcprov-jdk18on:1.87")
        add("androidLintTool", "org.bouncycastle:bcpkix-jdk18on:1.87")
        add("androidLintTool", "org.bouncycastle:bcutil-jdk18on:1.87")
        add("androidLintTool", "org.apache.commons:commons-lang3:3.22.0")
        add("androidLintTool", "org.apache.httpcomponents:httpclient:4.5.14")
        add("androidLintTool", "com.google.guava:guava:33.8.0-android")
        // Media3 brings in Guava; this version fixes a deserialization flaw that can exhaust memory.
        implementation("com.google.guava:guava:33.8.0-android")
    }
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.media3.exoplayer)
    // Many internet radio stations stream as HLS (.m3u8).
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.mediarouter)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource)
    implementation(libs.androidx.media3.database)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.icons.lucide.android)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.mockito.core)
    testImplementation(libs.robolectric)
}
