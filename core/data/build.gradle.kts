import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    // BackupDocument and its row DTOs (export/import).
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    // KMP Android libraries only create lint tasks for main code when this plugin is applied.
    alias(libs.plugins.android.lint)
}

kotlin {
    compilerOptions {
        // Room KSP generates `actual object <Db>Constructor`; expect/actual classes are Beta.
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    android {
        namespace = "com.lattice.core.data"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.minSdk.get().toInt()

        withHostTestBuilder {}

        withDeviceTestBuilder {}.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }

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

    // javaSharedMain: code over java.* (zip reading) that Android and the desktop JVM share, so
    // the JVM tests run the very code the app ships. Main only: the test source sets are as before.
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("javaShared") {
                withCompilations {
                    it.compilationName == KotlinCompilation.MAIN_COMPILATION_NAME &&
                        (it.target.platformType == KotlinPlatformType.jvm || it.target.platformType == KotlinPlatformType.androidJvm)
                }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            // Flow and CancellationException (DataResult)
            implementation(libs.kotlinx.coroutines.core)
            // Instant, TimeZone and LocalDate; AppClock's signatures expose its types.
            api(libs.kotlinx.datetime)
            // Room KMP: entities, DAOs and the database live in commonMain.
            implementation(libs.room.runtime)
            // The export/import JSON codec; BackupDocument is public, so callers see its types.
            api(libs.kotlinx.serialization.json)
            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.core)
        }
        getByName("javaSharedMain").dependencies {
            // Encrypted backups (#195): used only by `backup/lock`.
            implementation(libs.kage)
        }
        jvmMain.dependencies {
            // Platform builders choose the driver; JVM and iOS use the plain bundled one.
            implementation(libs.sqlite.bundled)
        }
        iosMain.dependencies {
            implementation(libs.sqlite.bundled)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            // Module.verify() for DataKoinModuleTest.
            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.test)
            // MigrationTestHelper for MigrationTest.
            implementation(libs.room.testing)
        }
        androidMain.dependencies {
            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.android)
            // SQLCipher: Room's openHelperFactory path (SupportSQLite compat mode) encrypts the file.
            implementation(libs.sqlcipher.android)
            implementation(libs.androidx.sqlite)
            // EXIF orientation for photo processing.
            implementation(libs.androidx.exifinterface)
        }
        getByName("androidHostTest").dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.test.ext.junit)
            implementation(libs.androidx.test.runner)
            implementation(libs.kotlinx.coroutines.test)
            implementation(kotlin("test"))
        }
    }
}

// KMP creates no `test` task here, so the root `./gradlew test` would skip core/data.
// This lifecycle task runs the Android host tests and the JVM tests.
tasks.register("test") {
    group = "verification"
    description = "Runs core/data's Android host tests and JVM tests."
    dependsOn("testAndroidHostTest", "jvmTest")
}

// OfficialAgeTest runs the program found through AGE_HOME: Gradle must know, or a run without it would
// be reused once it is there.
tasks.named<Test>("jvmTest") {
    val ageHome = providers.environmentVariable("AGE_HOME")
    inputs.property("ageHome", ageHome.orElse(""))
    inputs.property("ci", providers.environmentVariable("CI").orElse(""))
    inputs.files(ageHome).withPropertyName("age").withPathSensitivity(PathSensitivity.RELATIVE).optional()
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    // Room KSP for every target; each generates its own `actual object LatticeDatabaseConstructor`.
    add("kspAndroid", libs.room.compiler)
    add("kspJvm", libs.room.compiler)
    add("kspIosArm64", libs.room.compiler)
    add("kspIosSimulatorArm64", libs.room.compiler)
}
