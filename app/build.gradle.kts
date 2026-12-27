import java.net.URI
import java.security.MessageDigest
import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
    jacoco
}

val base64File = rootProject.file("debug.keystore.base64")
val decodedKeystoreFile = layout.buildDirectory.file("signing/repo-debug.keystore").get().asFile
val hasRepoBase64Key = base64File.exists()
var decodedRepoKeySha256: String? = null
if (hasRepoBase64Key) {
    val base64Content = base64File.readText().trim().replace("\\s".toRegex(), "")
    val decoded = Base64.getDecoder().decode(base64Content)
    decodedRepoKeySha256 = MessageDigest.getInstance("SHA-256")
        .digest(decoded)
        .joinToString("") { "%02x".format(it) }
    decodedKeystoreFile.parentFile?.mkdirs()
    if (!decodedKeystoreFile.exists() || !decodedKeystoreFile.readBytes().contentEquals(decoded)) {
        decodedKeystoreFile.writeBytes(decoded)
    }
    logger.quiet("Prepared signing keystore from debug.keystore.base64 (SHA-256: $decodedRepoKeySha256)")
}

val releaseKeystore: String? = System.getenv("FILECLAW_KEYSTORE")?.takeIf { it.isNotBlank() }
if (releaseKeystore == null && !hasRepoBase64Key) {
    throw GradleException(
        "Missing signing key: add debug.keystore.base64 in the repo root or set FILECLAW_KEYSTORE environment variables."
    )
}

android {
    namespace = "com.example"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.aistudio.filesclaw.apxqzy"
        minSdk = 26
        targetSdk = 34
        val epochMinutesVersionCode = (System.currentTimeMillis() / 60000L).toInt().coerceAtLeast(1)
        versionCode = (project.findProperty("versionCode") ?: project.findProperty("appVersionCode"))?.toString()?.toIntOrNull()
            ?: epochMinutesVersionCode
        versionName = (project.findProperty("versionName") ?: project.findProperty("appVersionName"))?.toString() ?: "1.6.0"

        resourceConfigurations += listOf("en")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasRepoBase64Key) {
            register("debugSigning") {
                storeFile = decodedKeystoreFile
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (releaseKeystore != null) {
            register("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("FILECLAW_STORE_PASSWORD")
                keyAlias = System.getenv("FILECLAW_KEY_ALIAS")
                keyPassword = System.getenv("FILECLAW_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = when {
                hasRepoBase64Key -> signingConfigs.getByName("debugSigning")
                releaseKeystore != null -> signingConfigs.getByName("release")
                else -> throw GradleException("No signingConfig available for debug build.")
            }
            enableUnitTestCoverage = true
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = when {
                releaseKeystore != null -> signingConfigs.getByName("release")
                hasRepoBase64Key -> signingConfigs.getByName("debugSigning")
                else -> throw GradleException("No signingConfig available for release build.")
            }
            ndk {
                abiFilters += listOf("arm64-v8a")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=androidx.compose.foundation.ExperimentalFoundationApi")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.8"
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
    packaging {
        resources {
            pickFirsts.add("**/META-INF/DEPENDENCIES")
            pickFirsts.add("**/META-INF/LICENSE")
            pickFirsts.add("**/META-INF/LICENSE.txt")
            pickFirsts.add("**/META-INF/NOTICE")
            pickFirsts.add("**/META-INF/NOTICE.txt")
        }
        jniLibs {
            useLegacyPackaging = true
            pickFirsts.add("**/libc++_shared.so")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    // Room Database
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Navigation
    implementation(libs.androidx.navigation.compose)

    // Image loading (Coil)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.telephoto.zoomable.coil)

    // Paging 3
    implementation(libs.androidx.paging.runtime.ktx)
    implementation(libs.androidx.paging.compose)
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    implementation("com.github.mhiew:android-pdf-viewer:3.2.0-beta.3")
    implementation("org.jetbrains:markdown:0.7.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)
    implementation(libs.jellyfin.media3.ffmpeg.decoder)
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
    implementation(libs.libvlc.all)
    // libvlc-all transitively pulls legacy-support-v4:1.0.0 -> fragment:1.0.0, failing InvalidFragmentVersionForActivityResult lint.
    implementation("androidx.fragment:fragment:1.6.2")

    // Archives and Excel (read-only). CSV/TSV is parsed by com.example.core.csv.
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.fastexcel.reader)
    implementation(libs.zip4j)

    // Apache POI for DOCX manipulation is disabled for lightweight native alternative to speed up builds and avoid memory limit issues
    // implementation("org.apache.poi:poi-ooxml:5.2.5")
    // implementation("org.apache.poi:poi:5.2.5")
    // implementation("org.apache.xmlbeans:xmlbeans:5.1.1")
    // implementation("org.apache.commons:commons-compress:1.26.0")

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// ---- Room schema export (needed to write real migrations; see AppDatabase) ----------------------
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// ---- Static analysis: gates only the pure-Kotlin core for now ------------------------------------
detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    source.setFrom("src/main/java/com/example/core")
    // Advisory until the first green run on a machine with network access (tracked in docs/TODO.md).
    ignoreFailures = true
}

// ---- Coverage for the core package (target: 80% lines) --------------------------------------------
jacoco {
    toolVersion = "0.8.11"
}

val coreClasses = fileTree(layout.buildDirectory.dir("tmp/kotlin-classes/debug")) {
    include("com/example/core/**")
}
val coverageData = fileTree(layout.buildDirectory) {
    include("outputs/unit_test_code_coverage/**/*.exec", "jacoco/*.exec")
}

tasks.register<JacocoReport>("jacocoCoreReport") {
    group = "verification"
    description = "Coverage report for com.example.core (run after testDebugUnitTest)."
    dependsOn("testDebugUnitTest")
    classDirectories.setFrom(coreClasses)
    sourceDirectories.setFrom("src/main/java")
    executionData.setFrom(coverageData)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.register<JacocoCoverageVerification>("jacocoCoreVerify") {
    group = "verification"
    description = "Fails if line coverage of com.example.core drops below 80%."
    dependsOn("jacocoCoreReport")
    classDirectories.setFrom(coreClasses)
    sourceDirectories.setFrom("src/main/java")
    executionData.setFrom(coverageData)
    violationRules {
        rule {
            limit {
                counter = "LINE"
                minimum = "0.80".toBigDecimal()
            }
        }
    }
}

val fetchThreeTask = tasks.register("fetchThree") {
    group = "assets"
    description = "Ensures pinned three.js r160 module exists with expected SHA-256 checksum."
    val destFile = file("src/main/assets/mascot3d/three.module.min.js")
    val expectedSha256 = "3e690ac7d180b0aadf0891bea39eec643e29e2d3e75c99b18689518665f69ba6"
    val sourceUrl = "https://cdn.jsdelivr.net/npm/three@0.160.0/build/three.module.min.js"
    outputs.file(destFile)

    doLast {
        if (!destFile.exists()) {
            destFile.parentFile?.mkdirs()
            val conn = URI(sourceUrl).toURL().openConnection()
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.getInputStream().use { input ->
                destFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        val actualSha256 = MessageDigest.getInstance("SHA-256")
            .digest(destFile.readBytes())
            .joinToString("") { "%02x".format(it) }
        if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
            destFile.delete()
            throw GradleException(
                "three.module.min.js SHA-256 mismatch: expected $expectedSha256, got $actualSha256"
            )
        }
    }
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(fetchThreeTask)
}
