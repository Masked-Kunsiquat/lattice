import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.aboutlibraries.android)
}

// The open-source licenses screen (#134): each variant's dependencies are written to res/raw at build
// time, so the list can't fall out of date. Never online: no license or funding lookups.
aboutLibraries {
    offlineMode = true
    collect {
        // Material Symbols (not a dependency) and the license texts, which an offline build cannot fetch.
        configPath = file("aboutlibraries")
        fetchRemoteLicense = false
        fetchRemoteFunding = false
    }
}

// kage (encrypted backups) names JUnit's version list in its published metadata. It holds no code, and
// the licenses page would show it as a library in the app.
configurations.matching { it.name.endsWith("RuntimeClasspath") && !it.name.contains("Test") }.configureEach {
    exclude(group = "org.junit", module = "junit-bom")
}

// Signing credentials, resolved in priority order:
//   1. Environment variables (set by `op run --env-file=.env.build` locally,
//      or by GitHub Actions secrets in CI)
//   2. keystore.properties fallback (gitignored local file)
// If neither is present the release build type has no signingConfig (unsigned).
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) keystorePropertiesFile.inputStream().use { load(it) }
}

fun signingProp(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(propKey)?.takeIf { it.isNotBlank() }

val signingStoreFile = signingProp("KEYSTORE_FILE_PATH", "storeFile")
val signingStorePass = signingProp("KEYSTORE_PASSWORD", "storePassword")
val signingKeyAlias = signingProp("KEY_ALIAS", "keyAlias")
val signingKeyPass = signingProp("KEY_PASSWORD", "keyPassword")
val canSign = listOf(signingStoreFile, signingStorePass, signingKeyAlias, signingKeyPass).all { it != null }

android {
    namespace = "com.lattice"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "com.lattice"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 10
        versionName = "0.6.0"
    }

    if (canSign) {
        signingConfigs {
            create("release") {
                storeFile = file(signingStoreFile!!)
                storePassword = signingStorePass
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPass
            }
        }
    }

    buildTypes {
        // A separate app beside the real one, so a debug install never touches the owner's journal.
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            // Phones only: for the emulators' processors, ONNX Runtime alone would add 45 MB. Debug builds have them.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
            )
            if (canSign) {
                signingConfig = signingConfigs.getByName("release")
            }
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
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Release APKs are also copied to build/outputs/lattice/lattice-<versionName>.apk (release.yml and
// tools/build-release.sh pick them up there). AGP 9's variant API cannot rename an output in place.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val apkDir = variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.APK)
        val versionName = variant.outputs.single().versionName
        val taskSuffix = variant.name.replaceFirstChar { it.uppercase() }
        val copyApk = tasks.register<Copy>("copy${taskSuffix}LatticeApk") {
            from(apkDir) { include("*.apk") }
            into(layout.buildDirectory.dir("outputs/lattice"))
            rename { "lattice-${versionName.get()}.apk" }
        }
        tasks.matching { it.name == "assemble$taskSuffix" }.configureEach { finalizedBy(copyApk) }
    }
}

// Every license a release dependency names must carry its full text (#134: Apache 2.0 section 4(a)),
// except the terms that are links rather than licenses. A new license fails the build here until its
// text is added under app/aboutlibraries/licenses/. Runs with `lint` and `check`.
val checkLicenseTexts = tasks.register("checkLicenseTexts") {
    val export = layout.buildDirectory.file("generated/aboutLibraries/release/res/raw/aboutlibraries.json")
    // Google's ML Kit and Android SDK terms: links, not open-source licenses.
    val termsOnly = setOf("ASDKL", "9962f44671a86e167c028415c7e21548")
    dependsOn("prepareLibraryDefinitionsRelease")
    inputs.file(export)
    doLast {
        @Suppress("UNCHECKED_CAST")
        val data = groovy.json.JsonSlurper().parse(export.get().asFile) as Map<String, Any?>
        val licenses = data["licenses"] as Map<String, Map<String, Any?>>
        val used = (data["libraries"] as List<Map<String, Any?>>).flatMap { it["licenses"] as List<String> }.toSet()
        val missing = used.filter { id -> id !in termsOnly && (licenses[id]?.get("content") as? String).isNullOrBlank() }
        check(missing.isEmpty()) { "Licenses with no bundled text: $missing. Add each under app/aboutlibraries/licenses/." }
    }
}
tasks.matching { it.name == "lint" || it.name == "check" }.configureEach { dependsOn(checkLicenseTexts) }

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.withType<Test>().configureEach {
    // PhoneBackupRulesTest reads what Android may copy off the phone, so a change to it runs the tests again.
    inputs.files(fileTree("src") { include("**/AndroidManifest.xml", "**/res/xml*/*.xml") })
        .withPropertyName("backupRules")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    constraints {
        implementation(libs.guava) {
            because("ML Kit brings Guava 32.0.0-jre, which has GHSA-xxph-c9ww-hj94; 33.7.2-android fixes it")
        }
    }
    implementation(project(":lattice:core:ai"))
    implementation(project(":shared:nano:mlkit"))
    implementation(project(":lattice:core:data"))
    implementation(project(":lattice:core:ui"))
    implementation(project(":lattice:features:journal"))
    implementation(project(":lattice:features:insights"))
    implementation(project(":lattice:features:people"))
    implementation(project(":lattice:features:settings"))
    implementation(project(":lattice:shared"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    // The key-lost recovery screen (recovery/KeyLostScreen.kt).
    implementation(libs.compose.mp.foundation)
    implementation(libs.compose.mp.material3)

    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.workmanager)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kermit)

    // ML Kit GenAI Prompt API: Gemini Nano on-device via AICore (ai/MlKitDetailSuggester).
    // Its transport library declares INTERNET and ACCESS_NETWORK_STATE; the manifest removes both.
    implementation(libs.mlkit.genai.prompt)
    // The Decisions API (alpha): multiple-choice questions, on Nano v4 phones only (ai/MlKitHeadingChooser).
    implementation(libs.mlkit.genai.decision)
    // Generates the GenerableProvider for the @Generable structured-output class (ai/NanoDetailReply).
    ksp(libs.mlkit.genai.schema.compiler)

    // Debug builds only: the sample-data seeder (debug/DebugModules.kt). Release never contains it.
    debugImplementation(project(":lattice:core:sample"))
    // Debug builds only: rounds of invented entries against Nano (tools/nano).
    debugImplementation(project(":shared:nano:lab"))

    testImplementation(libs.junit)
    testImplementation(platform(libs.koin.bom))
    testImplementation(libs.koin.test.junit4)
}
