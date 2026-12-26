
import mihon.gradle.getBuildTime
import mihon.gradle.getLatestCommitCount
import mihon.gradle.getLatestCommitSha
import mihon.gradle.tasks.ReplaceShortcutsPlaceholderTask

plugins {
    alias(mihonx.plugins.android.application)
    alias(mihonx.plugins.compose)
    alias(mihonx.plugins.spotless)

    kotlin("plugin.parcelize")

    alias(libs.plugins.aboutLibraries)
    alias(libs.plugins.androidx.baselineProfile)
    alias(libs.plugins.kotlin.serialization)

    id("com.github.ben-manes.versions")
}

// MihonSY: this fork does not ship Firebase telemetry (no google-services.json), so the
// Google services / Crashlytics plugins are intentionally not applied, even for Release builds.
// Komiho (2026-10-04): 依赖本身也一并删除了。原先只去掉插件、保留了 firebase-analytics /
// firebase-crashlytics，结果它们成了 APK 里**唯一**的 Google Play 服务来源 —— 无 GMS 的墨水屏
// 设备启动后会收到「需要 Google Play 服务」的系统通知。配置入口 `mihon.core.firebase.FirebaseConfig`
// 现在是 main 源集里的空实现（release/foss/debug 三份变体副本已删）。
// MihonSY <--

android {
    namespace = "eu.kanade.tachiyomi"

    defaultConfig {
        applicationId = "cn.ruzhe.komiho"

        // Komiho: 正式版按 `chore: 版本号 x.y.z 并同步 changelog [release]` 发 ——
        // 工作流用这里的 versionName 组 tag（v{versionName}）并从 CHANGELOG*.md 抽该版本段落当说明，所以两者必须一致。
        versionCode = 18
        versionName = "1.9.0"

        buildConfigField("String", "UPSTREAM_VERSION", """"0.20.1"""")

        buildConfigField("String", "COMMIT_COUNT", "\"${getLatestCommitCount()}\"")
        buildConfigField("String", "COMMIT_SHA", "\"${getLatestCommitSha()}\"")
        buildConfigField("String", "BUILD_TIME", "\"${getBuildTime(useLatestCommitTime = false)}\"")
        buildConfigField("boolean", "INCLUDE_UPDATER", "false")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("mihonsy") {
            storeFile = file("../keystore/mihonmod.jks")
            storePassword = System.getenv("MIHONSY_STORE_PASSWORD") ?: "mihonmod123"
            keyAlias = "mihonmod"
            keyPassword = System.getenv("MIHONSY_KEY_PASSWORD") ?: "mihonmod123"
        }
        // Komiho V2: fixed debug keystore so every CI build carries the same
        // signature and can be installed over the previous APK (no uninstall
        // required between builds). Falls back to the default debug signing
        // when the keystore file is absent (local dev without the file).
        create("komihoDebug") {
            val ks = file("../keystore/komiho-debug.jks")
            if (ks.exists()) {
                storeFile = ks
                storePassword = System.getenv("KOMIHO_DEBUG_KEYSTORE_PASSWORD") ?: "komihodbg"
                keyAlias = "komiho"
                keyPassword = System.getenv("KOMIHO_DEBUG_KEYSTORE_PASSWORD") ?: "komihodbg"
            }
        }
        // Komiho V2: independent release signing (PKCS12), distinct from MihonSY's
        // mihonmod keystore so the two apps can coexist without uninstalling.
        // Restored in CI from Secret KOMIHO_RELEASE_KEYSTORE_BASE64; falls back to
        // komihoDebug when the file is absent (local dev without the file).
        create("komihoRelease") {
            val ks = file("../keystore/komiho-release.jks")
            if (ks.exists()) {
                storeFile = ks
                storeType = "PKCS12"
                storePassword = System.getenv("KOMIHO_RELEASE_KEYSTORE_PASSWORD") ?: "komihorelease123"
                keyAlias = "komiho-release"
                keyPassword = System.getenv("KOMIHO_RELEASE_KEYSTORE_PASSWORD") ?: "komihorelease123"
            }
        }
    }

    // MihonSY: lightweight native enhancement (Anime4K GPU shaders + Lanczos3 CPU resampler)
    // Uses the locally installed NDK instead of the global one to avoid an extra SDK download.
    ndkVersion = "28.2.13676358"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            // ANDROID_STL defaults to c++_static in the NDK; passing it via `arguments`
            // is unnecessary on AGP 9 (DSL changed), so it is intentionally omitted.
        }
    }

    buildTypes {
        named("debug") {
            versionNameSuffix = "-${getLatestCommitCount()}"
            applicationIdSuffix = ".debug"
            isPseudoLocalesEnabled = true
            // Komiho V2: fixed signature across CI builds (fallback: default debug key)
            if (file("../keystore/komiho-debug.jks").exists()) {
                signingConfig = signingConfigs.getByName("komihoDebug")
            }
        }
        named("release") {
            val shrink = !project.hasProperty("disable-code-shrink")
            isMinifyEnabled = shrink
            isShrinkResources = shrink
            isProfileable = true
            // Komiho V2: independent release signing (PKCS12, alias komiho-release)
            // so it can coexist with MihonSY (different key) without uninstalling.
            signingConfig = signingConfigs.getByName("komihoRelease")
            setProguardFiles(listOf(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"))

            buildConfigField("String", "BUILD_TIME", "\"${getBuildTime(useLatestCommitTime = true)}\"")
            buildConfigField("boolean", "INCLUDE_UPDATER", "false")
        }
        create("foss") {
            initWith(getByName("release"))

            applicationIdSuffix = ".foss"

            matchingFallbacks.add("release")

            buildConfigField("boolean", "INCLUDE_UPDATER", "false")
        }
        create("benchmark") {
            initWith(getByName("release"))

            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks.add("release")
            versionNameSuffix = "-benchmark"
            applicationIdSuffix = ".benchmark"

            buildConfigField("boolean", "INCLUDE_UPDATER", "false")
        }
    }

    sourceSets {
        getByName("release").java.directories.add("src/release/java")
        getByName("foss").java.directories.add("src/foss/java")
        getByName("debug").java.directories.add("src/debug/java")
        getByName("benchmark").java.directories.add("src/debug/java")
        getByName("benchmark").res.directories.add("src/debug/res")
    }

    splits {
        abi {
            isEnable = true
            reset()
            // Komiho (2026-09-18): x86/x86_64 dropped. They only ever served emulators,
            // and no Android device we ship to runs them — meanwhile the QNN libraries
            // (14 .so, ~170 MB) live under jniLibs/arm64-v8a only, so the x86 splits were
            // carrying none of the AI backend anyway. Keeping the split list to the two
            // real phone ABIs halves the artifacts to build and upload.
            //
            // Komiho (2026-09-18, later): `-PkomihoAbi=arm64-v8a` narrows the splits to a
            // single ABI. The daily CI channel uses it because the build server spent
            // 5m26s compiling but 16m51s *uploading* (run 35248730805) — halving what is
            // produced cuts both halves. Default stays both ABIs so a plain
            // `assembleRelease` (and ci-npu.yml) keeps producing every artifact.
            //
            // NOTE: everything below runs after `reset()`, so it is the single source of
            // truth for both `include` and `isUniversalApk` — don't hoist an
            // `isUniversalApk = true` above the reset, it would be cleared.
            // Komiho (2026-09-19): `-PkomihoUniversal=true` asks for the merged APK even
            // when only one ABI was requested. Needed because the QNN runtime ships
            // arm64-v8a only — armeabi-v7a has no AI backend, so release builds are now
            // "arm64 + universal" rather than "v7a + arm64 + universal".
            val wantUniversal = (project.findProperty("komihoUniversal") as String?) == "true"
            val requestedAbis = (project.findProperty("komihoAbi") as String?)
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
            if (requestedAbis.isNullOrEmpty()) {
                include("armeabi-v7a", "arm64-v8a")
                isUniversalApk = true
            } else {
                include(*requestedAbis.toTypedArray())
                // A single-ABI request is a "just give me a phone APK" request — the
                // merged universal APK would be that same ABI, and it is the biggest,
                // slowest asset in the release. `komihoUniversal` opts back in.
                isUniversalApk = requestedAbis.size > 1 || wantUniversal
            }
        }
    }

    packaging {
        jniLibs {
            // Komiho (2026-09-18): the Qualcomm DSP loads `libQnnHtpV<arch>Skel.so`
            // itself, by *path*, through ADSP_LIBRARY_PATH — it cannot dlopen a library
            // mapped straight out of the APK. AGP's default `extractNativeLibs=false`
            // leaves `nativeLibraryDir` (…/lib/arm64) completely empty, and the root
            // cause of the original failure looked like exactly that:
            //     Failed to load skel, error: 4000
            //     Transport layer setup failed: 14001
            // ⚠️ Correction (same day): turning this on did NOT fix the 4000 chain by
            // itself — the on-device error log is byte-for-byte identical with the real
            // .so files sitting on disk. It is kept because the known-good reference
            // build (app.mihon 1.3.9, `dumpsys package` → extractNativeLibs=true) ships
            // the same layout, so at least the two are equivalent on this axis.
            // Cost: on-device storage for the QNN libraries. Trims since 2026-09-18/19:
            // libQnnModelDlc.so and the 79 MB libQnnHtpPrepare.so were both dropped
            // (neither is reached on the contextCreateFromBinary path), leaving
            // libQnnHtp + libQnnSystem + five Skel/stub pairs (v69..v81), now taken from
            // qnn-runtime 2.50.0; V85 (8 Elite Gen 6 / Extreme Gen 6) needs QAIRT >= 2.51
            // and its Skel/stub pair is not shipped yet. The APK download size is barely affected because
            // these .so files compress well.
            useLegacyPackaging = true
            keepDebugSymbols += listOf(
                "libandroidx.graphics.path",
                "libarchive-jni",
                "libconscrypt_jni",
                "libimagedecoder",
                "libquickjs",
                "libsqlite3x",
            )
                .map { "**/$it.so" }
        }
        resources {
            excludes += setOf(
                "kotlin-tooling-metadata.json",
                "LICENSE.txt",
                "META-INF/**/*.properties",
                "META-INF/**/LICENSE.txt",
                "META-INF/*.properties",
                "META-INF/*.version",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/NOTICE",
                // SY --> Komiho Phase7: smbj / bcprov 是多版本 JAR（Java 9+ 变体），
                // Android 只吃基础变体；留着会与基础类重复触发打包冲突。
                "META-INF/versions/**",
                // SY <--
                "META-INF/README.md",
            )
        }
    }

    dependenciesInfo {
        includeInApk = false
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        aidl = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
            "-opt-in=androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=coil3.annotation.ExperimentalCoilApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.coroutines.FlowPreview",
            "-opt-in=kotlinx.coroutines.InternalCoroutinesApi",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
        )
    }
}

baselineProfile {
    baselineProfileOutputDir = "baselineProfiles"
    mergeIntoMain = true
}

dependencies {
    baselineProfile(projects.baselineProfile)

    implementation(projects.i18n)
    // SY -->
    implementation(projects.i18nSy)
    // SY <--
    implementation(projects.core.common)
    implementation(projects.coreMetadata)
    implementation(projects.sourceApi)
    implementation(projects.sourceLocal)
    implementation(projects.data)
    implementation(projects.domain)
    implementation(projects.presentationCore)
    implementation(projects.presentationWidget)
    // Komga client -->
    implementation(projects.komgaData)
    // Komga client <--

    // Compose
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.materialIcons)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.animationGraphics)
    debugImplementation(libs.androidx.compose.uiTooling)
    implementation(libs.androidx.compose.uiToolingPreview)
    implementation(libs.androidx.compose.uiUtil)

    implementation(libs.androidx.interpolator)

    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    implementation(libs.androidx.sqlite.bundled)
    // SY -->
    implementation(sylibs.sqlcipher)
    // SY <--

    implementation(libs.kotlin.reflect)

    implementation(libs.bundles.kotlinx.coroutines)

    implementation(libs.sqldelight.async)

    // AndroidX libraries
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appCompat)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.constraintLayout)
    implementation(libs.androidx.core)
    implementation(libs.androidx.coreSplashScreen)
    implementation(libs.androidx.recyclerView)
    implementation(libs.androidx.viewPager)
    implementation(libs.androidx.profileInstaller)

    implementation(libs.bundles.androidx.lifecycle)

    // Job scheduling
    implementation(libs.androidx.work)

    // RxJava
    implementation(libs.rxJava)

    // Networking
    implementation(libs.bundles.okhttp)
    implementation(libs.okio)
    implementation(libs.conscrypt) // TLS 1.3 support for Android < 10

    // Data serialization (JSON, protobuf, xml)
    implementation(libs.bundles.serialization)

    // HTML parser
    implementation(libs.jsoup)

    // Disk
    implementation(libs.diskLruCache)
    implementation(libs.unifile)

    // Preferences
    implementation(libs.androidx.preference)

    // Dependency injection
    implementation(libs.injekt)

    // Image loading
    implementation(libs.bundles.coil)
    implementation(libs.subsamplingScaleImageView) {
        exclude(module = "image-decoder")
    }
    implementation(libs.image.decoder)

    // UI libraries
    implementation(libs.material)
    implementation(libs.flexibleAdapter)
    implementation(libs.photoView)
    implementation(libs.directionalViewPager) {
        exclude(group = "androidx.viewpager", module = "viewpager")
    }
    implementation(libs.composeRichEditor)
    implementation(libs.aboutLibraries.compose)
    implementation(libs.bundles.voyager)
    implementation(libs.composeMaterialMotion)
    implementation(libs.swipe)
    implementation(libs.composeWebview)
    implementation(libs.composeGrid)
    implementation(libs.reorderable)
    implementation(libs.bundles.markdown)
    implementation(libs.materialKolor)

    // Logging
    implementation(libs.logcat)

    // Komiho (2026-10-27): MTK NPU 扩展后端（LiteRT + NeuroPilot）。
    // 纯增量：核心库带 libLiteRt.so（arm64 5.37MB），mediatek 包带
    // libLiteRtCompilerPlugin_MediaTek.so / libLiteRtDispatch_MediaTek.so（共 0.74MB，仅 arm64）。
    // 运行期由 litert-jni 用 dlopen 惰性加载 —— 非 MTK 设备永远不会打开它们。
    implementation(libs.litert)
    implementation(libs.litert.mediatek)

    // Crash reports/analytics: 已移除 —— 上游 Mihon 这条走 standard 变体的三个 firebase 依赖，
    // 本仓库不发布遥测（见文件顶部说明），依赖已整体删除。

    // Shizuku
    implementation(libs.bundles.shizuku)

    // String similarity
    implementation(libs.stringSimilarity)

    // Tests
    testImplementation(libs.bundles.test)
    testRuntimeOnly(libs.junit.platform.launcher)

    // For detecting memory leaks; see https://square.github.io/leakcanary/
    // debugImplementation(libs.leakCanary.android)
    implementation(libs.leakCanary.plumber)

    testImplementation(libs.kotlinx.coroutines.test)

    // SY -->
    // Firebase (EH): 已移除 —— 本仓库没有 google-services.json，这套遥测从未真正工作，
    // 却把 Google Play 服务的类/权限一起打进 APK（无 GMS 的墨水屏设备启动后会收到
    // 「需要 Google Play 服务」的系统通知）。配置入口保留为 `mihon.core.firebase.FirebaseConfig`
    // 的空实现，`App` 里的调用点不动。

    // Better logging (EH)

    // RatingBar (SY)
    implementation(sylibs.ratingbar)
    implementation(sylibs.composeRatingbar)


    // Koin
    implementation(sylibs.koin.core)
    implementation(sylibs.koin.android)


    // SY --> Komiho Phase7: SMB（smbj；BouncyCastle 随传递依赖引入，SMB3 加密/NTLMv2 需要）
    implementation(libs.smbj)
    // SY: DCERPC over SMB（srvsvc/NetShareEnum）——「路径留空 = 列出全部共享」用，
    // 质感文件（Material Files）同款配方；排除其传递 smbj，跟随本仓 0.14.0。
    implementation(libs.dcerpc) { exclude(group = "com.hierynomus", module = "smbj") }
    // SY: slf4j 绑定（stderr→logcat）——否则 smbj 内部的连接/协商/断连日志全部被吞，
    // SMB 慢/失败时无法从 logcat 看到发生在哪一环。
    implementation(libs.slf4j.simple)
    // SY <--

    // Komiho (2026-11-04): 打包 PDFium（io.legere/pdfiumandroid，Apache-2.0）。
    // 系统自带的 android.graphics.pdf.PdfRenderer 封装太薄：xref 损坏的 PDF 一律抛
    // SecurityException（被我们当成「需要密码」），页树解析失败就只能整本渲染。
    //
    // Komiho (2026-11-05): 直通也由 PDFium 做了 —— AAR 里的 libpdfium.so 动态导出了
    // fpdf_edit 的对象接口，我们在 cpp/pdfium_jni.cpp 里 dlopen + dlsym 调
    // FPDFImageObj_GetImageDataRaw 取内嵌 JPEG 原始字节（系统 PdfRenderer 没有这种能力）。
    // 自写 PdfParser 退为「PDFium 抽取不可用」时的兜底。
    implementation(libs.pdfium.android)
}

androidComponents {
    onVariants { variant ->
        val resSource = variant.sources.res ?: return@onVariants

        val variantName = variant.name.replaceFirstChar { it.uppercase() }
        val replaceShortcutsPlaceholderTask = tasks.register<ReplaceShortcutsPlaceholderTask>(
            "replace${variantName}ShortcutPlaceholder",
        ) {
            applicationId.set(variant.applicationId)
            shortcutsFile.set(projectDir.resolve("src/main/shortcuts.xml"))
        }
        resSource.addGeneratedSourceDirectory(replaceShortcutsPlaceholderTask) { it.outputDir }
    }

    onVariants(selector().withFlavor("default" to "standard")) {
        // Only excluding in standard flavor because this breaks
        // Layout Inspector's Compose tree
        it.packaging.resources.excludes.add("META-INF/*.version")
    }
}
