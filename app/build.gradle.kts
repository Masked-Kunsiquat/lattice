import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.aboutlibraries.android)
}

// The open-source licences screen (#134): each variant's dependencies are written to res/raw at build
// time, so the list can't fall out of date. Never online: no licence or funding lookups.
aboutLibraries {
    offlineMode = true
    collect {
        // Material Symbols (not a dependency) and the licence texts, which an offline build cannot fetch.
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
        versionCode = 7
        versionName = "0.4.0"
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
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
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

// Every licence a release dependency names must carry its full text (#134: Apache 2.0 section 4(a)),
// except the terms that are links rather than licences. A new licence fails the build here until its
// text is added under app/aboutlibraries/licenses/. Runs with `lint` and `check`.
val checkLicenceTexts = tasks.register("checkLicenceTexts") {
    val export = layout.buildDirectory.file("generated/aboutLibraries/release/res/raw/aboutlibraries.json")
    // Google's ML Kit and Android SDK terms: links, not open-source licences.
    val termsOnly = setOf("ASDKL", "9962f44671a86e167c028415c7e21548")
    dependsOn("prepareLibraryDefinitionsRelease")
    inputs.file(export)
    doLast {
        @Suppress("UNCHECKED_CAST")
        val data = groovy.json.JsonSlurper().parse(export.get().asFile) as Map<String, Any?>
        val licences = data["licenses"] as Map<String, Map<String, Any?>>
        val used = (data["libraries"] as List<Map<String, Any?>>).flatMap { it["licenses"] as List<String> }.toSet()
        val missing = used.filter { id -> id !in termsOnly && (licences[id]?.get("content") as? String).isNullOrBlank() }
        check(missing.isEmpty()) { "Licences with no bundled text: $missing. Add each under app/aboutlibraries/licenses/." }
    }
}
tasks.matching { it.name == "lint" || it.name == "check" }.configureEach { dependsOn(checkLicenceTexts) }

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
    implementation(project(":core:ai"))
    implementation(project(":core:data"))
    implementation(project(":core:ui"))
    implementation(project(":features:journal"))
    implementation(project(":features:insights"))
    implementation(project(":features:people"))
    implementation(project(":features:settings"))
    implementation(project(":shared"))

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
    // Generates the GenerableProvider for the @Generable structured-output class (ai/NanoDetailReply).
    ksp(libs.mlkit.genai.schema.compiler)

    // Debug builds only: the sample-data seeder (debug/DebugModules.kt). Release never contains it.
    debugImplementation(project(":core:sample"))

    testImplementation(libs.junit)
    testImplementation(platform(libs.koin.bom))
    testImplementation(libs.koin.test.junit4)
}
