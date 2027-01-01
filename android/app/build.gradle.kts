plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val repoRoot = rootProject.projectDir.parentFile

// Rust engine inputs: sources + manifests + build script (not target/ or tests/).
val rustEngineSources = fileTree(repoRoot.resolve("engine-rs")) {
    include("**/*.rs", "**/Cargo.toml", "Cargo.toml", "Cargo.lock", "build-android.sh")
    exclude("**/target/**", "**/tests/**")
}

// -Pwebtor.abis=arm64-v8a (default, F-Droid reproducible), armeabi-v7a, or arm64-v8a,armeabi-v7a (Play bundle).
val targetAbis = providers.gradleProperty("webtor.abis").orElse("arm64-v8a").get()
    .split(",").map { it.trim() }.filter { it.isNotEmpty() }
val includeArm64 = "arm64-v8a" in targetAbis
val includeArmv7 = "armeabi-v7a" in targetAbis

val buildRustEngine by tasks.registering(Exec::class) {
    group = "build"
    description = "Compile Rust torrent engine into libengine.so for arm64-v8a"
    workingDir(repoRoot)
    commandLine("bash", repoRoot.resolve("engine-rs/build-android.sh").absolutePath)
    inputs.files(rustEngineSources)
    outputs.file(file("src/main/jniLibs/arm64-v8a/libengine.so"))
}

val buildRustEngineArmv7 by tasks.registering(Exec::class) {
    group = "build"
    description = "Compile Rust torrent engine into libengine.so for armeabi-v7a"
    workingDir(repoRoot)
    environment("ENGINE_ABI", "armeabi-v7a")
    commandLine("bash", repoRoot.resolve("engine-rs/build-android.sh").absolutePath)
    inputs.files(rustEngineSources)
    outputs.file(file("src/main/jniLibs/armeabi-v7a/libengine.so"))
}

// -Pwebtor.emulator=true also packages an x86_64 engine for the emulator.
val emulatorAbi = providers.gradleProperty("webtor.emulator").map { it.toBoolean() }.getOrElse(false)

val buildRustEngineEmulator by tasks.registering(Exec::class) {
    group = "build"
    description = "Compile Rust torrent engine into libengine.so for the x86_64 emulator"
    workingDir(repoRoot)
    environment("ENGINE_ABI", "x86_64")
    commandLine("bash", repoRoot.resolve("engine-rs/build-android.sh").absolutePath)
    inputs.files(rustEngineSources)
    outputs.file(file("src/main/jniLibs/x86_64/libengine.so"))
}

// Built-in player: mpv, FFmpeg (LGPL build) and their libraries, built from
// source by android/mpv/build.sh (skips itself when already up to date).
val playerLibs = listOf(
    "libavcodec.so", "libavfilter.so", "libavformat.so", "libavutil.so",
    "libswresample.so", "libswscale.so", "libmpv.so", "libplayer.so", "libc++_shared.so",
)
val buildPlayerLibs by tasks.registering(Exec::class) {
    group = "build"
    description = "Build the built-in player's native libraries from source for arm64-v8a"
    workingDir(repoRoot)
    commandLine("bash", repoRoot.resolve("android/mpv/build.sh").absolutePath)
    inputs.files(fileTree(repoRoot.resolve("android/mpv")) { include("build.sh", "wrapper/**") })
    outputs.files(playerLibs.map { file("src/main/jniLibs/arm64-v8a/$it") })
}

val buildPlayerLibsArmv7 by tasks.registering(Exec::class) {
    group = "build"
    description = "Build the built-in player's native libraries from source for armeabi-v7a"
    workingDir(repoRoot)
    environment("MPV_ABI", "armeabi-v7a")
    commandLine("bash", repoRoot.resolve("android/mpv/build.sh").absolutePath)
    inputs.files(fileTree(repoRoot.resolve("android/mpv")) { include("build.sh", "wrapper/**") })
    outputs.files(playerLibs.map { file("src/main/jniLibs/armeabi-v7a/$it") })
}

// Everything in jniLibs is packaged, so a library left by an older multi-engine
// build would ship in the APK.
val cleanOtherEngineLibs by tasks.registering(Delete::class) {
    group = "build"
    description = "Remove native libraries of engines the app no longer ships"
    listOf("arm64-v8a", "armeabi-v7a", "x86_64").forEach { abi ->
        listOf("libengine_go.so", "libengine_go.h", "libengine_rust.so", "libengine_rqbit.so", "libengine.h").forEach { name ->
            delete(file("src/main/jniLibs/$abi/$name"))
        }
    }
}

// shared/policy.json holds the settings defaults and tuning both apps use (see
// shared/README.md). It is turned into the Kotlin object webtor.app.Policy at build
// time, so the values are compile-time constants and the app reads no file at startup.
// JSON objects become nested objects with the same names; keys starting with "_" are notes.
abstract class GeneratePolicy : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val policyJson: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        @Suppress("UNCHECKED_CAST")
        val root = groovy.json.JsonSlurper().parse(policyJson.get().asFile) as Map<String, Any?>
        val out = StringBuilder()
        out.append("// Generated from shared/policy.json by the generatePolicy task. Do not edit.\n")
        out.append("@file:Suppress(\"ClassName\", \"ObjectPropertyName\")\n\n")
        out.append("package webtor.app\n\n")
        writeObject(out, "Policy", root, "")
        val file = outputDir.get().asFile.resolve("webtor/app/Policy.kt")
        file.parentFile.mkdirs()
        file.writeText(out.toString())
    }

    private fun writeObject(out: StringBuilder, name: String, map: Map<String, Any?>, indent: String) {
        out.append("${indent}object $name {\n")
        for ((key, value) in map) {
            if (key.startsWith("_")) continue
            val inner = "$indent    "
            if (value is Map<*, *>) {
                @Suppress("UNCHECKED_CAST")
                writeObject(out, key, value as Map<String, Any?>, inner)
            } else if (value is List<*>) {
                val type = value.map { kotlinType(key, it) }.distinct().singleOrNull()
                    ?: error("policy.json: $key mixes types")
                out.append("${inner}val $key: List<$type> = listOf(${value.joinToString { literal(key, it) }})\n")
            } else {
                out.append("${inner}const val $key: ${kotlinType(key, value)} = ${literal(key, value)}\n")
            }
        }
        out.append("$indent}\n")
    }

    private fun kotlinType(key: String, value: Any?): String = when (value) {
        is Boolean -> "Boolean"
        is String -> "String"
        is Int -> "Int"
        is Long -> "Long"
        else -> error("policy.json: $key has unsupported value $value")
    }

    private fun literal(key: String, value: Any?): String = when (value) {
        is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + "\""
        is Long -> "${value}L"
        else -> { kotlinType(key, value); value.toString() }
    }
}

val generatePolicy by tasks.registering(GeneratePolicy::class) {
    group = "build"
    description = "Generate webtor.app.Policy from shared/policy.json"
    policyJson.set(repoRoot.resolve("shared/policy.json"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.java?.addGeneratedSourceDirectory(generatePolicy, GeneratePolicy::outputDir)
    }
}

tasks.named("preBuild") {
    dependsOn(cleanOtherEngineLibs)
    if (includeArm64) dependsOn(buildRustEngine, buildPlayerLibs)
    if (includeArmv7) dependsOn(buildRustEngineArmv7, buildPlayerLibsArmv7)
    if (emulatorAbi) dependsOn(buildRustEngineEmulator)
}

android {
    namespace = "webtor.app"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        // F-Droid and GitHub ship webtor.app; the Google Play listing is
        // torrentplayer.app (scripts/play-bundle.sh sets webtor.applicationId).
        applicationId = providers.gradleProperty("webtor.applicationId").getOrElse("webtor.app")
        minSdk = 26
        targetSdk = 36
        versionCode = 120
        versionName = "2.8.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            targetAbis.forEach { abiFilters.add(it) }
            if (emulatorAbi) abiFilters.add("x86_64")
        }
    }

    androidResources {
        localeFilters += listOf("en", "pt-rBR")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    val releaseStore = providers.environmentVariable("WEBTOR_KEYSTORE").orNull
    signingConfigs {
        if (!releaseStore.isNullOrBlank()) {
            create("production") {
                storeFile = file(releaseStore)
                storePassword = providers.environmentVariable("WEBTOR_STORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("WEBTOR_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("WEBTOR_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = when {
                !releaseStore.isNullOrBlank() -> signingConfigs.getByName("production")
                providers.gradleProperty("webtor.localSigning").orNull == "true" -> signingConfigs.getByName("debug")
                else -> null
            }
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
        // PlaybackProvider builds its content authority from APPLICATION_ID.
        buildConfig = true
    }

    lint {
        // The release lint pass took 32 s of every build; run ./gradlew lint when wanted.
        checkReleaseBuilds = false
    }
}

// Stamp versionName + SDK/NDK paths. Inlined (not a helper) so configuration
// cache can serialize these Exec tasks.
buildRustEngine.configure {
    inputs.property("versionName", android.defaultConfig.versionName)
    environment("ANDROID_HOME", android.sdkDirectory.absolutePath)
    environment("ANDROID_NDK_HOME", android.ndkDirectory.absolutePath)
}
buildRustEngineArmv7.configure {
    inputs.property("versionName", android.defaultConfig.versionName)
    environment("ANDROID_HOME", android.sdkDirectory.absolutePath)
    environment("ANDROID_NDK_HOME", android.ndkDirectory.absolutePath)
}
buildPlayerLibs.configure {
    environment("ANDROID_HOME", android.sdkDirectory.absolutePath)
    environment("ANDROID_NDK_HOME", android.ndkDirectory.absolutePath)
}
buildPlayerLibsArmv7.configure {
    environment("ANDROID_HOME", android.sdkDirectory.absolutePath)
    environment("ANDROID_NDK_HOME", android.ndkDirectory.absolutePath)
}
buildRustEngineEmulator.configure {
    inputs.property("versionName", android.defaultConfig.versionName)
    environment("ANDROID_HOME", android.sdkDirectory.absolutePath)
    environment("ANDROID_NDK_HOME", android.ndkDirectory.absolutePath)
}

dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")

    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
