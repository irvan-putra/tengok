plugins {
    id("com.android.application")
    jacoco
}

val appVersionName = "0.8.1"
val appVersionCode = 23

base {
    archivesName.set("tengok-v$appVersionName")
}

android {
    namespace = "com.vanipy.tengok"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vanipy.tengok"
        minSdk = 26
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("TENGOK_KEYSTORE_FILE")
            if (ks != null) {
                storeFile = file(ks)
                storePassword = System.getenv("TENGOK_STORE_PASSWORD")
                keyAlias = System.getenv("TENGOK_KEY_ALIAS")
                keyPassword = System.getenv("TENGOK_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            if (System.getenv("TENGOK_KEYSTORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Robolectric's file-descriptor interceptor reaches into java.io on JDK 17, which is
                // closed by default; the app reads real files through ParcelFileDescriptor.
                it.jvmArgs("--add-opens=java.base/java.io=ALL-UNNAMED")
                // Robolectric defines the app's classes in its own sandbox classloader, which reports
                // no source location; without this every class a Robolectric test exercises is
                // measured as if it never ran.
                it.extensions.configure<JacocoTaskExtension>("jacoco") {
                    isIncludeNoLocationClasses = true
                    excludes = listOf("jdk.internal.*")
                }
            }
        }
    }
}

dependencies {
    // Media3 Transformer drives the phone's own hardware codecs for the
    // audio/video conversions (Apache-2.0). 1.9.4 is the newest stable whose
    // AAR metadata still allows compileSdk 35 (1.10+ requires 36); checked
    // against Google's Maven repo.
    val media3 = "1.9.4"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-transformer:$media3")
    implementation("androidx.media3:media3-effect:$media3")
    implementation("androidx.media3:media3-common:$media3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1") // test-only, not in the APK
    // Test-only. The MIDI framework classes in the SDK stub jar cannot be
    // instantiated in a JVM test (MidiOutputPort's constructor is not there at
    // all), so a real keyboard port cannot be built. Mockito's inline mock
    // maker allocates the instance without calling a constructor, which is
    // exactly the obstacle, and records the calls the real code makes.
    testImplementation("org.mockito:mockito-core:5.14.2")
}

jacoco {
    toolVersion = "0.8.12"
}

// The tooling comes from cacah, our fork of JaCoCo, pinned to the tag v0.8.17-cacah.9 so the
// version a measurement came from can be read back later. It differs from upstream only in three
// filters for bytecode the Kotlin and Compose compilers write and no call site can reach; nothing
// of ours is excluded. https://github.com/irvan-putra/cacah
//
// The agent stays on upstream. Filtering happens when the report is built, in core and report; the
// agent only records probes and applies no filter. The agent cacah publishes on JitPack does not
// instrument this app's own classes - the exec comes back with the library classes and none of
// com.vanipy - so pinning it empties the measurement while the build stays green.
configurations.configureEach {
    if (name.startsWith("jacoco")) {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jacoco" && requested.name != "org.jacoco.agent") {
                useTarget("com.github.irvan-putra.cacah:${requested.name}:v0.8.17-cacah.9")
            }
        }
    }
}

// Two shards, chosen by name, so no single run has to carry the whole suite.
// The coverage workflow runs both shards and then the report, so the numbers
// the gate checks come from this mode: refresh tools/coverage-baseline.json
// from a sharded run, not from a full one.
// `-Pshard=1` and `-Pshard=2` each run half the test classes and write their
// own exec under build/jacoco-parts/, which jacocoTestReport already merges
// (it reads jacoco-parts/*.exec). Without -Pshard the task behaves exactly as
// before: every class, one exec, which is what a plain `./gradlew
// :app:jacocoTestReport` does.
val shardCount = 2
val shardIndex = (findProperty("shard") as String?)?.toIntOrNull()
if (shardIndex != null) {
    require(shardIndex in 1..shardCount) { "-Pshard must be 1.." + shardCount }
    val testRoot = file("src/test/java")
    val shardClasses = fileTree(testRoot) { include("**/*Test.java", "**/*Test.kt") }
        .files
        .map {
            it.relativeTo(testRoot).path.removeSuffix(".java").removeSuffix(".kt")
                .replace('\\', '.').replace('/', '.')
        }
        .sorted()
        .filterIndexed { i, _ -> i % shardCount == shardIndex - 1 }
    tasks.withType<Test>().configureEach {
        if (name != "testDebugUnitTest") return@configureEach
        description = "Shard " + shardIndex + " of " + shardCount + " of the JVM unit tests."
        filter {
            shardClasses.forEach { includeTestsMatching(it) }
            isFailOnNoMatchingTests = true
        }
        extensions.configure<JacocoTaskExtension>("jacoco") {
            destinationFile = layout.buildDirectory
                .file("jacoco-parts/shard" + shardIndex + ".exec").get().asFile
        }
    }
}

val appClasses = files(
    fileTree(layout.buildDirectory.dir("intermediates/javac/debug/compileDebugJavaWithJavac/classes")) {
        include("com/vanipy/tengok/**")
        exclude("**/R.class", "**/R$*.class", "**/BuildConfig.class")
    },
    fileTree(layout.buildDirectory.dir("intermediates/javac/debug/classes")) {
        include("com/vanipy/tengok/**")
        exclude("**/R.class", "**/R$*.class", "**/BuildConfig.class")
    }
)

tasks.register<JacocoReport>("jacocoTestReport") {
    dependsOn("testDebugUnitTest")
    // A killed test run leaves a zero-byte exec behind, and merging it silently produces a report
    // that looks measured but is not: it simply carries no hits for the classes it was meant to
    // cover. Refuse to build the report rather than hand back that number.
    // JacocoReport skips itself when it finds no exec data, which leaves a stale report in place
    // and a green build. Run it every time and let the guard below say what is missing.
    setOnlyIf { true }
    doFirst {
        val parts = fileTree(layout.buildDirectory) {
            include(
                "outputs/unit_test_code_coverage/debugUnitTest/**/*.exec",
                "jacoco/testDebugUnitTest.exec",
                "jacoco-parts/*.exec"
            )
        }.files
        require(parts.isNotEmpty()) { "No coverage exec data found: run the tests first." }
        val empty = parts.filter { it.length() == 0L }
        require(empty.isEmpty()) {
            "Refusing to build a coverage report from empty exec data: " +
                empty.joinToString(", ") { it.name } +
                ". A killed run leaves a zero-byte exec; delete it and run the tests again."
        }
    }
    classDirectories.setFrom(appClasses)
    sourceDirectories.setFrom(files("src/main/java"))
    executionData.setFrom(fileTree(layout.buildDirectory) {
        include("outputs/unit_test_code_coverage/debugUnitTest/**/*.exec", "jacoco/testDebugUnitTest.exec", "jacoco-parts/*.exec")
    })
    reports {
        xml.required.set(true)
        html.required.set(true)
        csv.required.set(true)
    }
}
