import java.io.File
import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.aral.vpn"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.aral.vpn"
        minSdk = 26
        targetSdk = 34
        versionCode = 32
        versionName = "2.18.0"
        ndk {
            // arm64-v8a only: keeps the APK much smaller for real phones.
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file("aral-release.jks")
            storePassword = "AralVpn2026"
            keyAlias = "aral"
            keyPassword = "AralVpn2026"
        }
    }

    buildTypes {
        release {
            // Minification disabled: memory-constrained build environments fail
            // on R8 with the bundled 33MB gojni core. Safe to re-enable locally.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Lint's whole-app analysis needs far more RAM than the release build on
    // low-memory machines; it is still available via `gradle lint`.
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        jniLibs.useLegacyPackaging = true
    }

    sourceSets {
        getByName("main") {
            jniLibs.srcDirs("libs")
        }
    }
}

// ---------------------------------------------------------------------------
// Xray core (libv2ray.aar)
// The prebuilt gomobile binding is ~60 MB, so it is not stored in git. It is
// fetched once into app/libs/ the first time the project is configured; if the
// download is blocked, put the AAR there manually (any 2dust release works).
// ---------------------------------------------------------------------------
val libV2RayVersion = "v26.12.2"
val libV2RayAar = layout.projectDirectory.file("libs/libv2ray.aar").asFile

// ---------------------------------------------------------------------------
// Fox core (Arman VPN / Firefox VPN, GPL-3.0). Two static Go binaries from the
// project's release, bundled as libfoxcore.so in jniLibs. Like libv2ray.aar
// they are fetched once into app/libs/ at configuration time (app/libs is in
// .gitignore); the download is skipped when the files are already there.
// ---------------------------------------------------------------------------
val foxCoreVersion = "v1.0.24"
for ((abi, asset) in listOf(
    "arm64-v8a" to "arman-vpn-core-linux-arm64.tar.gz",
    "x86_64" to "arman-vpn-core-linux-amd64.tar.gz"
)) {
    val out = layout.projectDirectory.file("libs/$abi/libfoxcore.so").asFile
    if (out.exists() && out.length() > 1_000_000L) continue
    out.parentFile?.mkdirs()
    val url = "https://github.com/armanlife/arman-vpn-client/releases/download/$foxCoreVersion/$asset"
    logger.lifecycle("ARAL: downloading Fox core $asset")
    try {
        val gz = File(out.parentFile, "fox-core.tgz")
        URI(url).toURL().openStream().use { input ->
            gz.outputStream().use { output -> input.copyTo(output) }
        }
        val stage = File(out.parentFile, "fox-core-stage")
        stage.deleteRecursively()
        copy {
            from(tarTree(gz)) { include("**/arman-vpn-core") }
            into(stage)
        }
        val found = stage.walkTopDown().firstOrNull { it.isFile && it.name == "arman-vpn-core" }
        if (found != null) found.copyTo(out, overwrite = true)
        stage.deleteRecursively()
        gz.delete()
        if (out.length() < 1_000_000L) {
            out.delete()
            throw GradleException("Fox core binary was not found in $url")
        }
    } catch (e: Exception) {
        throw GradleException(
            "Could not download $url\n" +
                "Download it manually and save it as ${out.path}.",
            e
        )
    }
}

// ---------------------------------------------------------------------------
// WARP engine (Aether, AGPL-3.0): the engine the reference app ships as
// libaether.so. The FOX core reaches Mozilla through it when Mozilla's
// servers are blocked (Iran). Downloaded from its pinned release and checked
// against its SHA-256; app/libs is in .gitignore like the cores above.
// ---------------------------------------------------------------------------
val aetherVersion = "arman-v2.4.0-1"
val aetherSha256 = "abf96a03b09835538d934de05ce3eda42535f2b0a7441b8f99bc0ad7c854d934"
run {
    val out = layout.projectDirectory.file("libs/arm64-v8a/libaether.so").asFile
    if (out.exists() && out.length() > 1_000_000L) return@run
    out.parentFile?.mkdirs()
    val url = "https://github.com/arman-org/Aether/releases/download/" +
        "$aetherVersion/aether-android-arm64-v8a.tar.gz"
    logger.lifecycle("ARAL: downloading WARP engine $aetherVersion")
    try {
        val gz = File(out.parentFile, "aether.tgz")
        URI(url).toURL().openStream().use { input ->
            gz.outputStream().use { output -> input.copyTo(output) }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        gz.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        val got = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (got != aetherSha256) {
            gz.delete()
            throw GradleException("WARP engine checksum mismatch: $got (wanted $aetherSha256)")
        }
        val stage = File(out.parentFile, "aether-stage")
        stage.deleteRecursively()
        copy {
            from(tarTree(gz)) { include("**/aether") }
            into(stage)
        }
        val found = stage.walkTopDown().firstOrNull { it.isFile && it.name == "aether" }
        if (found != null) found.copyTo(out, overwrite = true)
        stage.deleteRecursively()
        gz.delete()
        if (out.length() < 1_000_000L) {
            out.delete()
            throw GradleException("WARP engine binary was not found in $url")
        }
    } catch (e: Exception) {
        throw GradleException(
            "Could not download the WARP engine from $url\n" +
                "Download it manually and save it as ${out.path}.",
            e
        )
    }
}

dependencies {
    if (!libV2RayAar.exists() || libV2RayAar.length() < 1_000_000L) {
        libV2RayAar.parentFile?.mkdirs()
        val url = "https://github.com/2dust/AndroidLibXrayLite/releases/" +
            "download/$libV2RayVersion/libv2ray.aar"
        logger.lifecycle("ARAL: downloading Xray core $libV2RayVersion")
        try {
            URI(url).toURL().openStream().use { input ->
                libV2RayAar.outputStream().use { output -> input.copyTo(output) }
            }
        } catch (e: Exception) {
            throw GradleException(
                "Could not download $url\n" +
                    "Download it manually and save it as ${libV2RayAar.path}.",
                e
            )
        }
    }

    // libv2ray.aar — the SAME prebuilt gomobile binding v2rayNG 2.3.x ships
    // (2dust/AndroidLibXrayLite release): in-process Xray-core with the
    // gVisor `tun` inbound + go.Seq bridge. Also provides libgojni.so.
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))

    // AndroidX core
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.activity:activity-compose:1.9.0")

    // Jetpack Compose
    implementation(platform("androidx.compose:compose-bom:2024.05.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // DataStore (settings persistence)
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.0")

    // OkHttp (panel + subscription fetch)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // WebView proxy override for the Fox login page
    implementation("androidx.webkit:webkit:1.11.0")

    // QR scanner for importing share links (graceful, optional at runtime)
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
}
