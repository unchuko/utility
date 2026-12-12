import java.util.Base64
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.unchuko"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.unchuko"
        minSdk = 26
        targetSdk = 37
        versionCode = 5
        versionName = "1.1.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // GitHub repo for the release check + "Source code" link. Override with -Punchuko.githubOwner=… / -Punchuko.githubRepo=…
        val githubOwner = providers.gradleProperty("unchuko.githubOwner").getOrElse("unchuko")
        require(Regex("[A-Za-z0-9-]{1,39}").matches(githubOwner)) { "unchuko.githubOwner must be a GitHub user name" }
        buildConfigField("String", "GITHUB_OWNER", "\"$githubOwner\"")
        val githubRepo = providers.gradleProperty("unchuko.githubRepo").getOrElse("utility")
        require(Regex("[A-Za-z0-9._-]{1,100}").matches(githubRepo)) { "unchuko.githubRepo must be a GitHub repo name" }
        buildConfigField("String", "GITHUB_REPO", "\"$githubRepo\"")
    }

    signingConfigs {
        create("release") {
            // Read from UNCHUKO_KEYSTORE_B64 (CI decodes to temp) or UNCHUKO_KEYSTORE_FILE (local path).
            val keystoreB64 = System.getenv("UNCHUKO_KEYSTORE_B64")
            val keystoreFilePath = System.getenv("UNCHUKO_KEYSTORE_FILE")
            val keystorePassword = System.getenv("UNCHUKO_KEYSTORE_PASSWORD")
            val keyAliasEnv = System.getenv("UNCHUKO_KEY_ALIAS")
            val keyPasswordEnv = System.getenv("UNCHUKO_KEY_PASSWORD")

            // Only validate when actually signing (not on debug builds)
            val isReleaseBuild = gradle.startParameter.taskNames.any { it.contains("Release") }

            if (isReleaseBuild) {
                if (keystoreB64 != null) {
                    // CI: decode base64 to temp file
                    val tempKeystoreFile = File.createTempFile("unchuko-keystore-", ".jks")
                    tempKeystoreFile.deleteOnExit()
                    tempKeystoreFile.writeBytes(Base64.getDecoder().decode(keystoreB64))
                    storeFile = tempKeystoreFile
                } else if (keystoreFilePath != null) {
                    // Local: use path
                    storeFile = file(keystoreFilePath)
                } else {
                    // Neither set → fail clearly
                    throw GradleException(
                        "Release signing not configured: set UNCHUKO_KEYSTORE_B64 (CI) or UNCHUKO_KEYSTORE_FILE (local path), " +
                        "plus UNCHUKO_KEYSTORE_PASSWORD, UNCHUKO_KEY_ALIAS, UNCHUKO_KEY_PASSWORD"
                    )
                }

                storePassword = keystorePassword
                    ?: throw GradleException("Release signing: UNCHUKO_KEYSTORE_PASSWORD is required")
                keyAlias = keyAliasEnv
                    ?: throw GradleException("Release signing: UNCHUKO_KEY_ALIAS is required")
                keyPassword = keyPasswordEnv
                    ?: throw GradleException("Release signing: UNCHUKO_KEY_PASSWORD is required")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    packaging {
        jniLibs {
            // Python runs from nativeLibraryDir: libs must be extracted on install.
            useLegacyPackaging = true
            // The splits list only 3 ABIs, but the universal APK took every ABI the dependencies ship,
            // including 32-bit x86 (~54 MB). Excluded from every output.
            excludes += "lib/x86/**"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        jvmToolchain(17)
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

composeCompiler {
    // core:data has no Compose compiler: mark its immutable entities stable (see the file).
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("compose-stability.conf"))
    // -PcomposeReports=true writes stability reports to build/compose.
    if (providers.gradleProperty("composeReports").orNull == "true") {
        reportsDestination = layout.buildDirectory.dir("compose")
        metricsDestination = layout.buildDirectory.dir("compose")
    }
}

dependencies {
    implementation(project(":core:design"))
    implementation(project(":core:data"))
    implementation(project(":core:engine"))

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    // Thumbnails in the format sheet (media-site CDNs only).
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // Players: Media3 (music, background audio and video; ui for SubtitleView), WebView (sign-in), Palette (artwork tint)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.palette)
    // Holds the splash until the saved theme + onboarding flag are loaded (no default-theme flash).
    implementation(libs.androidx.core.splashscreen)

    // App lock: BiometricPrompt (needs a FragmentActivity host)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.appcompat)

    // Lifecycle
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)

    // WorkManager
    implementation(libs.androidx.work.runtime.ktx)

    // Koin
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)

    // Serialization
    implementation(libs.kotlinx.serialization.json)

    // Room runtime (database is built here), coroutines, OkHttp client type for YtDlpUpdater
    implementation(libs.androidx.room.runtime)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.koin.test)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation("androidx.test:core:1.6.1")
    testImplementation(kotlin("test"))
    testImplementation(testFixtures(project(":core:engine")))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    // Debug
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// APK-content check: the universal APK holds exactly the 3 supported ABIs (no 32-bit x86), each split only its own.
// Run: ./gradlew :app:checkDebugApkAbis (or checkReleaseApkAbis, which needs release signing).
listOf("debug", "release").forEach { variant ->
    val cap = variant.replaceFirstChar { it.uppercase() }
    tasks.register("check${cap}ApkAbis") {
        group = "verification"
        description = "Checks the lib/<abi> dirs of the $variant APKs."
        dependsOn("assemble$cap")
        val apkDir = layout.buildDirectory.dir("outputs/apk/$variant")
        doLast {
            val expected = setOf("arm64-v8a", "armeabi-v7a", "x86_64")
            val apks = apkDir.get().asFile.listFiles { f -> f.extension == "apk" }.orEmpty()
            check(apks.isNotEmpty()) { "No APKs in ${apkDir.get().asFile}" }
            apks.forEach { apk ->
                val abis = ZipFile(apk).use { zip ->
                    zip.entries().asSequence().map { it.name }
                        .filter { it.startsWith("lib/") && it.count { c -> c == '/' } >= 2 }
                        .map { it.split('/')[1] }.toSet()
                }
                val want = expected.firstOrNull { apk.name.contains("-$it-") }?.let(::setOf) ?: expected
                check(abis == want) { "${apk.name}: lib ABIs $abis, expected $want" }
                logger.lifecycle("${apk.name}: ${apk.length() / 1_000_000} MB, ABIs ${abis.sorted()}")
            }
        }
    }
}
