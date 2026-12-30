plugins {
    alias(libs.plugins.android.library)
}

val syncCatalogResource by tasks.registering(Copy::class) {
    from(rootProject.file("catalog/tinyasr-catalog.json"))
    into(layout.buildDirectory.dir("generated/tinyasrResources/com/tinyasr/android"))
    rename { "tinyasr-catalog.json" }
}

tasks.named("preBuild") {
    dependsOn(syncCatalogResource)
}

android {
    namespace = "com.tinyasr.android"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = false
    }
    sourceSets {
        getByName("main") {
            java.srcDirs("src/main/kotlin")
            resources.srcDirs("build/generated/tinyasrResources")
        }
        getByName("test") {
            java.srcDirs("src/test/kotlin")
        }
        getByName("androidTest") {
            java.srcDirs("src/androidTest/kotlin")
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    packaging {
        resources {
            excludes += setOf("META-INF/{AL2.0,LGPL2.1}")
        }
    }
}

val buildHostNative by tasks.registering(Exec::class) {
    val root = rootProject.projectDir.absolutePath
    val cargo = File(System.getProperty("user.home"), ".cargo/bin/cargo").takeIf { it.isFile }?.absolutePath ?: "cargo"
    workingDir = File(root)
    environment("PATH", File(cargo).parent + File.pathSeparator + (System.getenv("PATH") ?: ""))
    commandLine(cargo, "build", "--release", "--locked", "--manifest-path", "native/Cargo.toml")
    inputs.dir(File(root, "native/src"))
    inputs.file(File(root, "native/Cargo.toml"))
    inputs.file(File(root, "native/Cargo.lock"))
    inputs.dir(File(root, "native/third_party/tinyasr/src"))
    outputs.file(File(root, "native/target/release/libtinyasr.so"))
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    dependsOn(buildHostNative)
    val libDir = rootProject.file("native/target/release").absolutePath
    systemProperty("java.library.path", libDir)
    systemProperty("tinyasr.native.lib", libDir)
    val assets = System.getenv("TINYASR_TEST_ASSETS") ?: (System.getProperty("user.home") + "/.cache/tinyasr-android")
    systemProperty("tinyasr.test.assets", assets)
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.uiautomator)
}
