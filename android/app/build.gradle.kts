import java.io.File
import java.util.Properties

plugins {
    id("com.android.application") version "9.5.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21"
}

val ndkRelease = "28.2.13676358"
val supportedAbis = listOf("arm64-v8a", "x86_64")

android {
    sourceSets.getByName("main").kotlin.directories.add("../../shared/android")
    sourceSets.getByName("main").res.directories.add("../../shared/android/res")
    namespace = "com.guzhengsvt.livewatcher"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    ndkVersion = ndkRelease

    defaultConfig {
        applicationId = "com.guzhengsvt.livewatcher"
        minSdk = 33
        targetSdk = 36
        versionCode = 7
        versionName = "1.0.6"
        ndk { abiFilters.addAll(supportedAbis) }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:0.9.5-rc03")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:0.9.5-rc03")
    implementation("org.jetbrains.compose.foundation:foundation-android:1.13.0-rc01")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.work:work-runtime:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
}

val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use(::load)
}
val sdkPath = localProperties.getProperty("sdk.dir")
    ?: providers.environmentVariable("ANDROID_HOME").orNull
    ?: providers.environmentVariable("ANDROID_SDK_ROOT").orNull

androidComponents.onVariants { variant ->
    val profile = if (variant.buildType == "release") "release" else "debug"
    val workspaceDir = rootProject.layout.projectDirectory.dir("..")
    val rustLibraries = tasks.register<BuildRust>("build${variant.name.replaceFirstChar { it.uppercase() }}Rust") {
        sourceDirectory.set(workspaceDir)
        sourceFiles.from(
            workspaceDir.file("Cargo.toml"),
            workspaceDir.file("Cargo.lock"),
            workspaceDir.file("linux/Cargo.toml"),
            workspaceDir.dir("shared/rust"),
              workspaceDir.dir("shared/commands"),
              workspaceDir.file("windows/native/Cargo.toml"),
            workspaceDir.dir("android/native"),
        )
        sdkDirectory.set(sdkPath ?: "")
        ndkVersion.set(ndkRelease)
        cargoProfile.set(profile)
        abiFilters.set(supportedAbis)
        cargoTargetDirectory.set(layout.buildDirectory.dir("cargo-target/${variant.name}"))
        outputDirectory.set(layout.buildDirectory.dir("generated/rustJni/${variant.name}"))
    }
    variant.sources.jniLibs?.addGeneratedSourceDirectory(rustLibraries, BuildRust::outputDirectory)
}

abstract class BuildRust @Inject constructor(
    private val execOperations: org.gradle.process.ExecOperations
) : DefaultTask() {
    @get:Internal abstract val sourceDirectory: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceFiles: ConfigurableFileCollection
    @get:Input abstract val sdkDirectory: Property<String>
    @get:Input abstract val ndkVersion: Property<String>
    @get:Input abstract val cargoProfile: Property<String>
    @get:Input abstract val abiFilters: ListProperty<String>
    @get:LocalState abstract val cargoTargetDirectory: DirectoryProperty
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun compile() {
        require(sdkDirectory.get().isNotEmpty()) { "Set ANDROID_HOME or sdk.dir." }
        val prebuilt = File("${sdkDirectory.get()}/ndk/${ndkVersion.get()}/toolchains/llvm/prebuilt")
        val tools = prebuilt.listFiles()?.singleOrNull { it.isDirectory && it.resolve("bin").isDirectory }
            ?.resolve("bin") ?: error("Install Android NDK ${ndkVersion.get()} with sdkmanager.")
        val windows = System.getProperty("os.name").startsWith("Windows")
        for (abi in abiFilters.get()) {
            val target = when (abi) {
                "arm64-v8a" -> "aarch64-linux-android"
                "x86_64" -> "x86_64-linux-android"
                else -> error("Unsupported Rust ABI: $abi")
            }
            val cargoTarget = cargoTargetDirectory.get().asFile
            val clang = tools.resolve("${target}33-clang${if (windows) ".cmd" else ""}")
            val targetEnv = target.replace('-', '_')
            execOperations.exec {
                workingDir(sourceDirectory.get().asFile)
                environment("CARGO_TARGET_DIR", cargoTarget)
                environment("CARGO_TARGET_${targetEnv.uppercase()}_LINKER", clang)
                environment("CC_$targetEnv", clang)
                environment("AR_$targetEnv", tools.resolve(if (windows) "llvm-ar.exe" else "llvm-ar"))
                val args = mutableListOf("cargo", "build", "--locked", "-p", "livewatcher-android", "--target", target)
                if (cargoProfile.get() == "release") args += "--release"
                commandLine(args)
            }
            val output = outputDirectory.get().dir(abi).asFile
            output.mkdirs()
            cargoTarget.resolve("$target/${cargoProfile.get()}/liblivewatcher_android.so")
                .copyTo(output.resolve("liblivewatcher_android.so"), overwrite = true)
        }
    }
}
