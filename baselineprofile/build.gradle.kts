plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
}

// ベースラインプロファイルを作るための計測用のモジュール。
// 作り方：エミュレータ（API 33 以上）をつないで
//   ANDROID_SERIAL=emulator-5554 ./gradlew :app:generateBaselineProfile -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
// できたもの（app/src/release/generated/baselineProfiles/）をコミットする。ふだんのビルドでは端末は要らない。
android {
    namespace = "io.github.lighttable.baselineprofile"
    compileSdk = 37

    defaultConfig {
        minSdk = 33
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    targetProjectPath = ":app"
}

baselineProfile {
    // つないである端末で作る（Gradle が管理する端末は使わない）
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}
