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
}

jacoco {
    toolVersion = "0.8.12"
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
