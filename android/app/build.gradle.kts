import java.net.URI
import java.net.URLDecoder

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
// TVBox Python sites are included in normal builds. Set -Pidj.python=false only for constrained builds.
val withPython = providers.gradleProperty("idj.python").orNull != "false"
if (withPython) apply(plugin = "com.chaquo.python")
// Android 5.0 (API 21): every bundled library and native .so declares minSdk 21 or lower.
val MIN_SDK_VERSION = 21
val isolatedAudiobook = providers.gradleProperty("idjIsolatedQa").orNull == "audiobook"

android {
    // Local color-bar fixture is Debug-only; no sample media is added to a Release artifact.
    sourceSets.getByName("debug").assets.srcDir("../../STVTests/Fixtures")
    // Exact user collection supplied locally for native QA, never bundled in a release APK.
    sourceSets.getByName("androidTest").assets.srcDir(layout.buildDirectory.dir("generated/novel-qa-assets"))
    sourceSets.getByName("androidTest").assets.srcDir("../../STVTests/Fixtures")

    namespace = "com.iduanju.jiebudiao"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "com.iduanju.jiebudiao"
        minSdk = MIN_SDK_VERSION
        targetSdk = 35
        // The parallel audiobook QA app needs a visibly higher version so an install cannot be mistaken for the previous build.
        versionCode = if (isolatedAudiobook) 148 else 147
        versionName = "1.0.31-android"
        manifestPlaceholders["appLabel"] = "戒不掉"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Chaquopy requires an explicit ABI list (each one costs about 17 MB): ARM by default, emulators with
        // -Pidj.abis=arm64-v8a,armeabi-v7a,x86_64. Without Python every ABI of the native dependencies is packaged.
        if (withPython) ndk { abiFilters += providers.gradleProperty("idj.abis").orElse("arm64-v8a,armeabi-v7a").get().split(',').map { it.trim() } }
    }
    val localKeystore = rootProject.file("../local-plugins/iduanju-local.jks")
    val debugKeystore = rootProject.file("../local-plugins/iduanju-debug.jks")
    val envKeystore = System.getenv("ANDROID_KEYSTORE_PATH")
    signingConfigs {
        if (debugKeystore.isFile) {
            create("debugFixed") {
                storeFile = debugKeystore
                storePassword = "iduanju-debug"
                keyAlias = "iduanju-debug"
                keyPassword = "iduanju-debug"
            }
        }
        if (isolatedAudiobook) {
            create("audiobookTest") {
                storeFile = file(providers.gradleProperty("idjAudiobookKeystore")
                    .orElse("${System.getProperty("user.home")}/.local/share/iduanju/signing/audiobook-test.jks").get())
                val password = providers.environmentVariable("IDJ_AUDIOBOOK_KEYSTORE_PASSWORD").orNull
                    ?: throw GradleException("听书独立测试包需要设置 IDJ_AUDIOBOOK_KEYSTORE_PASSWORD")
                storePassword = password
                keyPassword = password
                keyAlias = "audiobook-test"
            }
        }
        create("distribution") {
            if (!envKeystore.isNullOrBlank()) {
                storeFile = file(envKeystore)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = "iduanju"
                keyPassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            } else if (localKeystore.isFile) {
                storeFile = localKeystore
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: "iduanju-local-sign"
                keyAlias = "iduanju"
                keyPassword = System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: "iduanju-local-sign"
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Release artifacts must never silently fall back to the debug certificate.
            signingConfig = signingConfigs.getByName("distribution")
        }
        debug {
            // Fixed local debug signer so successive debug APKs share one certificate; absent keystore keeps AGP default.
            if (!isolatedAudiobook && debugKeystore.isFile) {
                signingConfig = signingConfigs.getByName("debugFixed")
            }
            // Opt-in parallel QA install; never re-sign/uninstall or overwrite the owner's existing app.
            when (providers.gradleProperty("idjIsolatedQa").orNull) {
                "true" -> applicationIdSuffix = ".legadoport"
                "mac" -> applicationIdSuffix = ".legadoportmac" // separate local signer; preserve existing QA/user apps
                "audiobook" -> {
                    applicationIdSuffix = ".audiobooktest"
                    versionNameSuffix = "-music-fix-r9"
                    manifestPlaceholders["appLabel"] = "戒不掉·听书测试"
                    signingConfig = signingConfigs.getByName("audiobookTest")
                }
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Android 5.x lacks java.time / java.nio.file / collection default methods; D8 rewrites them (see desugar_jdk_libs_nio).
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { buildConfig = true; compose = true }
    testOptions {
        unitTests {
            // Robolectric offscreen Compose rendering (HomeTopBarPreviewScreenshotTest)
            // needs the merged manifest/resources on the unit-test classpath.
            isIncludeAndroidResources = true
            all {
                // Forward -Didj.preview.out=<dir> from the Gradle invocation to the test JVM.
                providers.gradleProperty("idj.preview.out").orNull?.let { out ->
                    it.systemProperty("idj.preview.out", out)
                }
                // Editorial previews land in workspace/your_files by default
                // (rootProject is workspace/JieBuDiao/android), with fixed
                // editorial-{page}-{dark,light}.png names in the test, so the
                // plain test command produces spec-compliant artifacts with
                // no caller parameters. -Didj.editorial.out=<dir> (or
                // -Pidj.editorial.out=<dir>) overrides the directory only.
                it.systemProperty(
                    "idj.editorial.out",
                    providers.gradleProperty("idj.editorial.out").orNull
                        ?: System.getProperty("idj.editorial.out")
                        ?: rootProject.file("../../your_files").absolutePath,
                )
                // Robolectric downloads its android-all runtime from Maven Central
                // inside the test JVM; in proxied sandboxes the daemon's proxy
                // settings do not reach the test worker, so forward the standard
                // https_proxy/http_proxy environment variables as JVM proxy
                // system properties (no-op when unset, e.g. on a normal dev box).
                val proxyEnv = System.getenv("https_proxy") ?: System.getenv("HTTPS_PROXY")
                    ?: System.getenv("http_proxy") ?: System.getenv("HTTP_PROXY")
                if (!proxyEnv.isNullOrBlank()) {
                    runCatching {
                        val uri = URI(proxyEnv)
                        if (uri.host != null && uri.port > 0) {
                            for (scheme in listOf("http", "https")) {
                                it.systemProperty("$scheme.proxyHost", uri.host)
                                it.systemProperty("$scheme.proxyPort", uri.port.toString())
                                uri.userInfo?.let { info ->
                                    val parts = info.split(":", limit = 2)
                                    it.systemProperty("$scheme.proxyUser", URLDecoder.decode(parts[0], "UTF-8"))
                                    if (parts.size > 1) {
                                        it.systemProperty("$scheme.proxyPassword", URLDecoder.decode(parts[1], "UTF-8"))
                                    }
                                }
                            }
                            it.systemProperty("http.nonProxyHosts", "localhost|127.0.0.1")
                            it.systemProperty("https.nonProxyHosts", "localhost|127.0.0.1")
                        }
                    }
                }
            }
        }
    }
    lint {
        // lifecycle 2.9.x lint detector crashes under AGP 8.7.3 Kotlin Analysis API
        disable += "NullSafeMutableLiveData"
        // minSdk 21 起 lintVital 对工程自带的 org.json 报 DuplicatePlatformClasses（APK 内的类优先于平台，运行时无影响），
        // 连同两条已在版本判断之后的常量内联警告一起记入基线；新增的问题仍会报出
        baseline = file("lint-baseline.xml")
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // 推荐插件: the same .idjplugin bundles the iOS app ships (STV/Resources/Plugins), copied at build time
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/idj-assets"))
    sourceSets["main"].java.srcDir(if (withPython) "src/python/java" else "src/nopython/java")
}
// Keep AGP's standard debug APK and add a clearly named copy without changing release artifact names.
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        if (variant.name == "debug") {
            val copyDebugApk = tasks.register<Copy>("copy${variant.name.replaceFirstChar { it.uppercase() }}Apk") {
                from(variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.APK)) {
                    include("*.apk")
                }
                into(layout.buildDirectory.dir("outputs/recognized-apk"))
                rename {
                    val releaseVersion = checkNotNull(android.defaultConfig.versionName)
                        .removeSuffix("-android")
                    "JieBuDiao-Android-v$releaseVersion-debug.apk"
                }
            }
            tasks.configureEach { if (name == "assembleDebug") finalizedBy(copyDebugApk) }
        }
    }
}
// The script runtimes are shared with iOS (shared/tvbox); ios_site is the iOS-only replacement for the pip packages below.
val copyTVBoxScripts by tasks.registering(Sync::class) {
    from(rootProject.file("../shared/tvbox/js"))
    into(layout.buildDirectory.dir("generated/idj-assets/tvbox/js"))
}
val copyTVBoxPython by tasks.registering(Sync::class) {
    from(rootProject.file("../shared/tvbox/py")) { exclude("ios_site/**", "**/__pycache__/**") }
    from("src/python/py")
    into(layout.buildDirectory.dir("generated/tvbox-py"))
}
if (withPython) {
    extensions.configure<com.chaquo.python.ChaquopyExtension> {
        defaultConfig {
            // Python 3.8: the only interpreter for which Chaquopy 15.0.x still ships android_21 wheels (minSdk 21) of
            // lxml / pycryptodome; 3.9+ wheels are android_24 only and fall back to source builds that cannot compile.
            version = "3.8"
            pip {
                // Chaquopy 的仓库放主索引：PyPI 上 lxml / pycryptodome 的更新版本只有源码包，Android 上编译不过；
                // pypi-13.1 是 Chaquopy 15.0.x 对应的仓库地址，升级 Chaquopy 时同步修改。PyPI 与 Chaquo 在慢网络下常超时，放宽 pip 超时与重试。
                options("--index-url", "https://chaquo.com/pypi-13.1", "--extra-index-url", "https://pypi.org/simple", "--timeout", "120", "--retries", "10")
                // lxml / pycryptodome 锁定在 Chaquopy 仓库提供 android_21 wheel 的版本：更新的版本只有源码包，Android 上编译不过
                listOf("requests", "lxml==4.6.3", "pycryptodome==3.9.4", "pyquery==1.4.3", "beautifulsoup4").forEach { install(it) }
            }
        }
        sourceSets.getByName("main") { setSrcDirs(listOf(layout.buildDirectory.dir("generated/tvbox-py").get().asFile)) }
    }
    tasks.configureEach { if (name.contains("Python") && name != "copyTVBoxPython") dependsOn(copyTVBoxPython) }
}
val copyBundledPlugins by tasks.registering {
    val srcDir = rootProject.file("../STV/Resources/Plugins")
    val outDir = layout.buildDirectory.dir("generated/idj-assets/plugins")
    outputs.dir(outDir)
    doLast {
        val dst = outDir.get().asFile
        dst.deleteRecursively()
        val files = srcDir.takeIf { it.isDirectory }?.listFiles { f -> f.isFile && f.name.endsWith(".idjplugin") }.orEmpty()
        if (files.isNotEmpty()) {
            dst.mkdirs()
            files.forEach { it.copyTo(dst.resolve(it.name), overwrite = true) }
        }
    }
}
val copySharedLicenses by tasks.registering(Sync::class) {
    from(rootProject.file("../STV/Resources/Licenses")) { include("HGCurrentPlayer-*", "Rhino-*", "legado-E-*", "FFmpeg-LGPL-2.1.txt") }
    into(layout.buildDirectory.dir("generated/idj-assets/licenses"))
}
tasks.named("preBuild") { dependsOn(copyBundledPlugins, copySharedLicenses, copyTVBoxScripts, copyTVBoxPython) }
dependencies {
    // QR login URLs can exceed the old fixed Version 5 encoder's 106-byte capacity.
    implementation("com.google.zxing:core:3.5.3")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui:1.9.4")
    implementation("androidx.compose.ui:ui-tooling-preview:1.9.4")
    implementation("androidx.compose.foundation:foundation:1.9.4")
    implementation("androidx.compose.animation:animation:1.9.4")
    implementation("androidx.compose.runtime:runtime:1.9.4")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.webkit:webkit:1.13.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-effect:1.5.1")
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    // TVBox sources: DASH / SmoothStreaming / RTSP / RTMP, picked by format or content type
    implementation("androidx.media3:media3-exoplayer-dash:1.5.1")
    implementation("androidx.media3:media3-exoplayer-smoothstreaming:1.5.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.5.1")
    implementation("androidx.media3:media3-datasource-rtmp:1.5.1")
    // OkHttp (HTTP/2) for player requests: some CDNs behind Cloudflare 403 HttpURLConnection (HTTP/1.1 only)
    implementation("androidx.media3:media3-datasource-okhttp:1.5.1")
    // Haze (Apache-2.0): backdrop blur for sticky bars/sheets
    implementation("dev.chrisbanes.haze:haze:1.5.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("wang.harlon.quickjs:wrapper-android:3.2.3")
    // Host API of TVBox jars (com.github.catvod.utils.Json and jars compiled against the host's gson)
    implementation("com.google.code.gson:gson:2.11.0")
    // Android TV 正式端（com.iduanju.jiebudiao.ui.tv）：tv-material 1.0.x 与 Compose BOM 2024.12.01（Compose 1.7.6）兼容
    implementation("androidx.tv:tv-material:1.0.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    // CLI offscreen rendering of Compose previews (native graphics captureToImage);
    // versions match the pinned Compose ui 1.9.4 / androidTest junit ext above.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.9.4")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    // 电视端同步流程测试在插桩进程内模拟 WebDAV 服务器，版本与工程里的 OkHttp 一致
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}

// Same self-owned Legado port fixtures used by core JVM and iOS tests.
android.sourceSets.getByName("androidTest").assets.srcDir("../../shared/legado-port")



// Kotlin 2.4: kotlinOptions.jvmTarget is an error; use the compilerOptions DSL.
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
