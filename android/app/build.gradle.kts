import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

val defaultServerUrl: String = (
    providers.gradleProperty("POETRY_DEFAULT_SERVER_URL").orNull
        ?: localProps.getProperty("poetry.defaultServerUrl")
        ?: "http://47.105.114.38/poetry"
    ).trim().trimEnd('/')

val keystorePropsFile = rootProject.file("keystore.properties")
val envStoreFile = System.getenv("POETRY_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val envStorePassword = System.getenv("POETRY_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val envKeyAlias = System.getenv("POETRY_KEYSTORE_ALIAS")?.takeIf { it.isNotBlank() }
val envKeyPassword = System.getenv("POETRY_KEYSTORE_PASSWORD_KEY")
    ?: System.getenv("POETRY_KEY_PASSWORD")?.takeIf { it.isNotBlank() }

data class ReleaseSigningSpec(
    val storeFile: File,
    val storePassword: String,
    val keyAlias: String,
    val keyPassword: String
)

val releaseSigningSpec: ReleaseSigningSpec? = run {
    val hasEnvAny = listOf(envStoreFile, envStorePassword, envKeyAlias, envKeyPassword).any { it != null }
    when {
        keystorePropsFile.exists() -> {
            val props = Properties().apply {
                keystorePropsFile.inputStream().use { load(it) }
            }
            val sf = props.getProperty("storeFile")?.trim().orEmpty()
            val sp = props.getProperty("storePassword")?.trim().orEmpty()
            val ka = props.getProperty("keyAlias")?.trim().orEmpty()
            val kp = props.getProperty("keyPassword")?.trim().orEmpty()
            if (sf.isEmpty() || sp.isEmpty() || ka.isEmpty() || kp.isEmpty()) {
                throw GradleException(
                    "[PoetrySprout] android/keystore.properties 配置不完整，必须包含 storeFile, storePassword, keyAlias, keyPassword"
                )
            }
            val resolvedFile = rootProject.file(sf)
            if (!resolvedFile.exists()) {
                throw GradleException(
                    "[PoetrySprout] keystore.properties 指定的签名文件不存在: ${resolvedFile.absolutePath}"
                )
            }
            ReleaseSigningSpec(resolvedFile, sp, ka, kp)
        }
        hasEnvAny -> {
            if (envStoreFile == null || envStorePassword == null || envKeyAlias == null || envKeyPassword == null) {
                throw GradleException(
                    "[PoetrySprout] POETRY_KEYSTORE_* 环境变量配置不完整，必须同时提供 POETRY_KEYSTORE_FILE, POETRY_KEYSTORE_PASSWORD, POETRY_KEYSTORE_ALIAS, POETRY_KEY_PASSWORD"
                )
            }
            val resolvedFile = file(envStoreFile).let { if (it.isAbsolute) it else rootProject.file(envStoreFile) }
            if (!resolvedFile.exists()) {
                throw GradleException(
                    "[PoetrySprout] POETRY_KEYSTORE_FILE 指定的签名文件不存在: ${resolvedFile.absolutePath}"
                )
            }
            ReleaseSigningSpec(resolvedFile, envStorePassword, envKeyAlias, envKeyPassword)
        }
        else -> {
            logger.warn(
                "[PoetrySprout] 未检测到正式签名配置，Release 构建暂降级使用 debug 签名以便本地构建与自测；正式分发前请配置 android/keystore.properties"
            )
            null
        }
    }
}

android {
    namespace = "cn.falimora.poetry"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "cn.falimora.poetry"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "DEFAULT_SERVER_BASE_URL", "\"$defaultServerUrl\"")
    }

    val releaseSigning = releaseSigningSpec?.let { spec ->
        signingConfigs.create("release") {
            storeFile = spec.storeFile
            storePassword = spec.storePassword
            keyAlias = spec.keyAlias
            keyPassword = spec.keyPassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = releaseSigning ?: signingConfigs.getByName("debug")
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

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Room 本地离线优先数据库
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // 轻量网络与 JSON（对接阿里云 Fastify + Caddy HTTPS）
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
