import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// sherpa-onnx 原生引擎为可选源码集：默认不编译，避免缺少 AAR 时构建失败。
// 打开：把 sherpa-onnx.aar 放到 app/libs/，用 -PenableSherpa=true 构建。
val enableSherpa: Boolean = (project.findProperty("enableSherpa") as String?)
    ?.toBoolean() ?: false

android {
    namespace = "com.readaloud.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.readaloud.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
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

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets {
        getByName("main") {
            if (enableSherpa) {
                java.srcDir("src/sherpa/java")
            }
        }
        // sherpa 设备测试依赖可选引擎与模型，默认构建时不参与编译。
        if (enableSherpa) {
            getByName("androidTest") {
                java.srcDir("src/sherpaAndroidTest/java")
            }
        }
    }

    // 内嵌模型归档已经是 bz2 压缩格式，跳过 aapt 二次压缩以避免大文件 OOM。
    androidResources {
        noCompress += "bz2"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "512m"
    systemProperty("robolectric.usePreinstrumentedJars", "false")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.common)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.documentfile)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.gson)
    implementation(libs.commons.compress)

    if (enableSherpa) {
        // 把 sherpa-onnx.aar 放到 app/libs/ 后此依赖生效
        implementation(files("libs/sherpa-onnx.aar"))
    }

    testImplementation(libs.junit)
    testImplementation(libs.gson)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    testImplementation(libs.androidx.ui.test.manifest)
    testImplementation(libs.robolectric)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
}
