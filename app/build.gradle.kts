plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.baselineprofile)
}

android {
    namespace = "io.github.lighttable"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.lighttable"
        minSdk = 33
        targetSdk = 36
        versionCode = 3
        versionName = "1.1.0"
        // 地図の API キー（SPEC 8.7）。local.properties の MAPS_API_KEY から読む（キーはコミットしない）。
        // ないときはダミーを入れる。地図の絵が出ないだけで、アプリは落ちない
        manifestPlaceholders["mapsApiKey"] = mapsApiKey()
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 手元の確認用に debug の鍵で署名する。配布用は tools/sign-release.ps1 が、配布用の鍵で署名し直す
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        // Robolectric で Android のリソースと Room を JVM 上で動かす
        unitTests.isIncludeAndroidResources = true
        // Robolectric が JDK の内部（FileDescriptor など）に触れるため。JDK 17 以降で要る
        unitTests.all {
            it.jvmArgs(
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
            )
        }
    }
    androidResources {
        // アプリごとの言語設定（Android 13 以降）に locales_config を使う
        generateLocaleConfig = true
    }
}

ksp {
    // Room のスキーマを残し、将来の Migration（位置情報のテーブル追加など）で使う
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.exifinterface)
    implementation(libs.coil.compose)
    implementation(libs.maps.compose)
    implementation(libs.androidx.work.runtime)
    // ベースラインプロファイルを、入れた直後に端末へ渡す（ストアを通さずに入れたときも効くように）
    implementation(libs.androidx.profileinstaller)
    "baselineProfile"(project(":baselineprofile"))
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}

/** local.properties の MAPS_API_KEY。ファイルやキーがなければダミー（地図の絵だけが出ない） */
fun mapsApiKey(): String {
    val none = "NO_MAPS_API_KEY"
    val text = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.orNull ?: return none
    // local.properties は「名前=値」の行。MAPS_API_KEY の行だけを読む
    return text.lineSequence().map { it.trim() }
        .firstOrNull { it.startsWith("MAPS_API_KEY") && it.substringBefore('=').trim() == "MAPS_API_KEY" }
        ?.substringAfter('=')?.trim()?.takeIf { it.isNotEmpty() } ?: none
}
