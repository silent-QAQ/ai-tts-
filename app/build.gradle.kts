plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val qwenOpenmp = providers.gradleProperty("qwen.openmp")
    .map { it.equals("true", ignoreCase = true) }
    .orElse(false)
val qwenVulkan = providers.gradleProperty("qwen.vulkan")
    .map { it.equals("true", ignoreCase = true) }
    .orElse(false)
val qwenOpencl = providers.gradleProperty("qwen.opencl")
    .map { it.equals("true", ignoreCase = true) }
    .orElse(false)
val qwenOpenclSdkDir = providers.gradleProperty("qwen.opencl.sdkDir")
    .orElse(layout.projectDirectory.dir("../build/opencl-sdk").asFile.absolutePath)
val qwenArmArch = providers.gradleProperty("qwen.armArch").orElse("")
val qwenUniversal = qwenArmArch.get().isEmpty() && !qwenVulkan.get() && !qwenOpencl.get()
val qwenAbis = if (qwenUniversal) listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a")
val generatedOpenmpJniLibs = layout.buildDirectory.dir("generated/openmpJniLibs")

val copyOpenmpLibs by tasks.registering {
    val sdkDir = providers.environmentVariable("ANDROID_HOME")
        .orElse(providers.environmentVariable("ANDROID_SDK_ROOT"))
        .orElse("${System.getProperty("user.home")}\\AppData\\Local\\Android\\Sdk")
    inputs.property("qwenOpenmp", qwenOpenmp)
    inputs.property("qwenAbis", qwenAbis)
    outputs.dir(generatedOpenmpJniLibs)
    doLast {
        delete(generatedOpenmpJniLibs)
        if (qwenOpenmp.get()) {
            for (abi in qwenAbis) {
                val arch = if (abi == "arm64-v8a") "aarch64" else abi
                val libomp = fileTree("${sdkDir.get()}/ndk/28.2.13676358") {
                    include("**/toolchains/llvm/prebuilt/*/lib/clang/*/lib/linux/$arch/libomp.so")
                }.singleFile
                copy {
                    from(libomp)
                    into(generatedOpenmpJniLibs.get().dir(abi))
                }
            }
        }
    }
}

android {
    namespace = "com.qwen.tts.android"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.qwen.tts.android"
        minSdk = 31
        targetSdk = 36
        versionCode = 14
        versionName = "0.8.5"
        buildConfigField("boolean", "VULKAN_ENABLED", qwenVulkan.get().toString())

        ndk {
            abiFilters += qwenAbis
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    androidResources {
        noCompress += "gguf"
    }

    packaging {
        jniLibs.useLegacyPackaging = qwenUniversal
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    defaultConfig {
        externalNativeBuild {
            cmake {
                if (!qwenUniversal) targets += listOf("qwen3_tts_jni")
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DGGML_CPU_ARM_ARCH=${qwenArmArch.get()}",
                    "-DQWEN3_ANDROID_CPU_DISPATCH=${if (qwenUniversal) "ON" else "OFF"}",
                    "-DQWEN3_ANDROID_OPENMP=${if (qwenOpenmp.get()) "ON" else "OFF"}",
                    "-DQWEN3_ANDROID_VULKAN=${if (qwenVulkan.get()) "ON" else "OFF"}",
                    "-DQWEN3_ANDROID_OPENCL=${if (qwenOpencl.get()) "ON" else "OFF"}",
                    "-DOpenCL_INCLUDE_DIR=${qwenOpenclSdkDir.get()}/OpenCL-Headers",
                    "-DOpenCL_LIBRARY=${qwenOpenclSdkDir.get()}/lib/arm64-v8a/libOpenCL.so",
                )
            }
        }
    }

    sourceSets {
        getByName("main") {
            jniLibs.srcDir(generatedOpenmpJniLibs.get().asFile)
        }
    }
}

tasks.matching {
    it.name.startsWith("merge") && (it.name.endsWith("NativeLibs") || it.name.endsWith("JniLibFolders"))
}.configureEach {
    dependsOn(copyOpenmpLibs)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("de.sciss:jump3r:1.0.5")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
