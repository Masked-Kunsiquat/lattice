import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    // KMP Android libraries only create lint tasks for main code when this plugin is applied.
    alias(libs.plugins.android.lint)
}

kotlin {
    android {
        namespace = "com.lattice.features.settings"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.minSdk.get().toInt()

        withHostTestBuilder {}

        // Packs the Compose resources (composeResources/) into the Android build.
        androidResources { enable = true }

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            // Navigation (JetBrains; common toRoute)
            implementation(libs.jetbrains.navigation.compose)

            implementation(project(":core:ai"))
            implementation(project(":core:data"))
            implementation(project(":core:ui"))
            implementation(libs.jetbrains.navigationevent.compose)

            implementation(libs.compose.mp.runtime)
            implementation(libs.compose.mp.foundation)
            implementation(libs.compose.mp.ui)
            implementation(libs.compose.mp.material3)
            implementation(libs.compose.mp.components.resources)

            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.core)
            implementation(libs.koin.compose.viewmodel)

            implementation(libs.jetbrains.lifecycle.viewmodel)
            implementation(libs.jetbrains.lifecycle.runtime.compose)

            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)
            implementation(libs.kotlinx.coroutines.core)
        }
        androidMain.dependencies {
            // The tracker emoji picker (#37) and the AppCompat theme it needs.
            implementation(libs.androidx.emoji2.emojipicker)
            implementation(libs.androidx.appcompat)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            implementation(libs.room.runtime)
            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.test)
            // Headless Compose UI tests (runComposeUiTest) on the desktop JVM.
            implementation(libs.compose.mp.ui.test)
            // Compose 1.13 publishes desktop binaries for every OS in ui itself (replaces compose.desktop.currentOs).
            implementation(libs.compose.mp.ui)
            // A real Dispatchers.Main (Swing): Compose desktop (e.g. ModalBottomSheet) dispatches to Main,
            // and without it a late animation step crashes after the test ends and fails the next one.
            implementation(libs.kotlinx.coroutines.swing)
        }
    }
}

// Screen text lives in src/commonMain/composeResources/values/strings.xml.
compose.resources {
    packageOfResClass = "com.lattice.features.settings.resources"
    publicResClass = false
}

// KMP creates no `test` task here, so the root `./gradlew test` would skip features.settings.
// This lifecycle task runs the Android host tests and the JVM tests.
tasks.register("test") {
    group = "verification"
    description = "Runs features.settings's Android host tests and JVM tests."
    dependsOn("testAndroidHostTest", "jvmTest")
}
