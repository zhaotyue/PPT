import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

fun sanitizeAppName(raw: String?): String {
    val cleaned = (raw ?: "")
        .replace(Regex("[\\p{Cntrl}]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
    return cleaned.ifEmpty { "SlimApp" }
}

fun normalizeAbiMode(raw: String?): String = when (raw?.trim()?.lowercase()) {
    "both" -> "both"
    "armeabi-v7a" -> "armeabi-v7a"
    else -> "arm64-v8a"
}

val appIdOverride = (findProperty("APP_ID") as String?)?.takeIf { it.isNotBlank() } ?: "com.example.slimapp"
val appNameOverride = sanitizeAppName(findProperty("APP_NAME") as String?)
val abiMode = normalizeAbiMode(findProperty("ABI_MODE") as String?)

val keystoreFile = file("${rootDir}/release-keystore.jks")
val keystorePropsFile = file("${rootDir}/keystore.properties")
val hasKeystoreFile = keystoreFile.exists()
val hasKeystoreProps = keystorePropsFile.exists()
val hasReleaseKey = hasKeystoreFile && hasKeystoreProps
val keystoreProps = Properties().apply {
    if (hasKeystoreProps) {
        load(keystorePropsFile.inputStream())
    }
}

android {
    namespace = appIdOverride
    compileSdk = 35

    defaultConfig {
        applicationId = appIdOverride
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        resValue("string", "app_name", appNameOverride)
    }

    signingConfigs {
        create("releaseConfig") {
            if (hasReleaseKey) {
                storeFile = keystoreFile
                storePassword = keystoreProps.getProperty("storePassword", "")
                keyAlias = keystoreProps.getProperty("keyAlias", "")
                keyPassword = keystoreProps.getProperty("keyPassword", "")
            }
        }
    }

    buildTypes {
        release {
            // 面向极简原生无重反射模板启用 R8 与资源缩减；后续引入反射、序列化或三方库时需同步审视 proguard-rules.pro
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseKey) {
                signingConfigs.getByName("releaseConfig")
            } else {
                val reason = when {
                    !hasKeystoreFile && !hasKeystoreProps -> "未检测到 release-keystore.jks 与 keystore.properties"
                    !hasKeystoreFile -> "未检测到 release-keystore.jks"
                    else -> "未检测到 keystore.properties"
                }
                val fallbackDebug = signingConfigs.findByName("debug") ?: signingConfigs.maybeCreate("debug")
                if (fallbackDebug.storeFile == null) {
                    logger.warn("[SlimApp] $reason，且当前 debug signingConfig 未配置 storeFile，release 签名回退可能不完整。")
                } else {
                    logger.warn("[SlimApp] $reason，release 构建将回退使用 debug 签名（非正式发布签名，发布前请配置正式签名）。")
                }
                fallbackDebug
            }
        }
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            when (abiMode) {
                "both" -> include("arm64-v8a", "armeabi-v7a")
                "armeabi-v7a" -> include("armeabi-v7a")
                else -> include("arm64-v8a")
            }
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = false
        buildConfig = false
    }

    packaging {
        resources {
            // 极简原生构建剥离 Kotlin 元数据与调试探针以压体积；若引入反射或依赖元数据读取的库，需酌情放宽
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.version",
                "META-INF/proguard/*",
                "kotlin/**",
                "**.kotlin_builtins",
                "**.kotlin_metadata",
                "DebugProbesKt.bin"
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
}
