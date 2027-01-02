plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kover)
    id("jacoco")
    id("maven-publish")
}
jacoco {
    toolVersion = libs.versions.jacoco.get()
}

val syncCatalogResource by tasks.registering(Copy::class) {
    from(rootProject.file("catalog/tinyasr-catalog.json"))
    from(rootProject.file("catalog/tinytranslate-catalog.json"))
    into(layout.buildDirectory.dir("generated/tinyasrResources/com/tinyasr/android"))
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
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        getByName("debug") {
            enableAndroidTestCoverage = true
            enableUnitTestCoverage = true
        }
    }
    buildFeatures {
        buildConfig = false
    }
    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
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
    inputs.dir(File(root, "native/third_party/tinytranslate/src"))
    outputs.file(File(root, "native/target/release/libtinyasr.so"))
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    dependsOn(buildHostNative)
    val libDir = rootProject.file("native/target/release").absolutePath
    systemProperty("java.library.path", libDir)
    systemProperty("tinyasr.native.lib", libDir)
    val assets = System.getenv("TINYASR_TEST_ASSETS") ?: (System.getProperty("user.home") + "/.cache/tinyasr-android")
    systemProperty("tinyasr.test.assets", assets)
    System.getenv("LLVM_PROFILE_FILE")?.let { environment("LLVM_PROFILE_FILE", it) }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.uiautomator)
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation(libs.androidx.core.ktx)
}

tasks.register<JacocoReport>("jacocoMergedReport") {
    group = "verification"
    description = "Merged Kotlin coverage from JVM unit tests and connected instrumentation tests"
    val unitExec = layout.buildDirectory.file("outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec")
    val connectedDir = layout.buildDirectory.dir("outputs/code_coverage/debugAndroidTest/connected")
    executionData(unitExec.get().asFile, fileTree(connectedDir) { include("**/coverage.ec") })
    sourceDirectories.setFrom(files("src/main/kotlin"))
    classDirectories.setFrom(files("build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"))
    reports {
        xml.required.set(true)
        html.required.set(true)
        csv.required.set(true)
        xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/merged/report.xml"))
        html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco/merged/html"))
        csv.outputLocation.set(layout.buildDirectory.file("reports/jacoco/merged/report.csv"))
    }
}

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                groupId = (project.findProperty("GROUP") as String?) ?: "com.github.abbasnaqdi"
                artifactId = "tinyasr-android"
                version = (project.findProperty("VERSION_NAME") as String?) ?: "1.10.0"
                from(components["release"])
                pom {
                    name.set("tinyasr-android")
                    description.set("On-device multilingual speech recognition and optional translation for Android powered by TinyASR and TinyTranslate")
                    url.set("https://github.com/abbasnaqdi/tinyasr-android")
                    licenses {
                        license {
                            name.set("The Apache License, Version 2.0")
                            url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                        }
                    }
                    scm {
                        connection.set("scm:git:https://github.com/abbasnaqdi/tinyasr-android.git")
                        developerConnection.set("scm:git:ssh://git@github.com/abbasnaqdi/tinyasr-android.git")
                        url.set("https://github.com/abbasnaqdi/tinyasr-android")
                    }
                }
            }
        }
    }
}
