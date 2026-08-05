import java.util.Properties

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android.gradle.plugin)
}

android {
    namespace = "com.loopassistant.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.loopassistant.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        val anthropicApiKey = localProperties.getProperty("ANTHROPIC_API_KEY") ?: ""
        buildConfigField("String", "ANTHROPIC_API_KEY", "\"$anthropicApiKey\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Schema đã export là đầu vào bắt buộc của MigrationTestHelper — không có
    // nó thì không thể kiểm chứng migration giữ nguyên dữ liệu người dùng.
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

/**
 * Bake-off chỉ chạy khi được yêu cầu rõ ràng bằng `-Pbakeoff`:
 *
 *     ./gradlew :app:testDebugUnitTest --tests '*ModelBakeOffTest' -Pbakeoff
 *
 * Bug đã xảy ra thật: phiên bản đầu chỉ cần thấy key trong `local.properties` là
 * bơm vào mọi task Test. `./gradlew build` chạy cả testDebugUnitTest lẫn
 * testReleaseUnitTest, nên nó gọi thật 320 lượt LLM và tiêu $0.026 trước khi bị
 * ngắt. Cũng đúng cái bẫy đó với bất kỳ ai lỡ `export OPENROUTER_API_KEY` trong
 * shell của mình.
 *
 * Nên điều kiện phải là *ý định*, không phải *sự sẵn có của key*. `bakeoff.enabled`
 * đi kèm để harness từ chối chạy ngay cả khi biến môi trường vào được bằng đường
 * khác — xem `ModelBakeOffTest`.
 */
tasks.withType<Test>().configureEach {
    if (!project.hasProperty("bakeoff")) return@configureEach

    systemProperty("bakeoff.enabled", "true")
    (System.getenv("OPENROUTER_API_KEY") ?: localProperties.getProperty("OPENROUTER_API_KEY"))
        ?.takeIf { it.isNotBlank() }
        ?.let { environment("OPENROUTER_API_KEY", it) }
}

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.navigation.compose)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.retrofit.core)
    implementation(libs.retrofit.kotlinx.serialization.converter)
    implementation(libs.okhttp.core)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.work.runtime.ktx)
    implementation(libs.datastore.preferences)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
