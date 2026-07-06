plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.photostorage.tester"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.photostorage.tester"
        minSdk = 33
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        viewBinding = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.aws.s3)
    implementation(libs.smithy.okhttp)

    implementation(libs.androidx.exifinterface)

    testImplementation(libs.junit)
    testImplementation(libs.json)
}
