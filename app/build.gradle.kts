plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystore = System.getenv("KEYSTORE_FILE")?.let(::file)

android {
    namespace = "io.github.ac50.pintodo"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.ac50.pintodo"
        minSdk = 31
        targetSdk = 36
        versionCode = System.getenv("VERSION_CODE")?.toInt() ?: 1
        versionName = System.getenv("VERSION_NAME")?.removePrefix("v") ?: "0.0.0"
    }
    signingConfigs {
        create("release") {
            if (keystore != null) {
                storeFile = keystore
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = "pintodo"
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (keystore != null) "release" else "debug")
        }
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
}

val specTests = file("src/test/resources/spec-tests").absolutePath

tasks.withType<Test>().configureEach {
    // SpecSupport.kt reads the spec-tests copy from the source tree; the files are test resources, so editing them reruns the tests.
    systemProperty("specTests", specTests)
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    val task = name
    afterSuite(KotlinClosure2<TestDescriptor, TestResult, Unit>({ suite, result ->
        if (suite.parent == null) {
            println("$task: ${result.testCount} tests, ${result.failedTestCount} failed, ${result.skippedTestCount} skipped")
        }
    }))
}
