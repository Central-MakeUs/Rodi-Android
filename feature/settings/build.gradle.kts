plugins {
    id("dororong.rodi.android.feature")
}

android {
    testOptions.unitTests.isIncludeAndroidResources = true
    namespace = "com.dororong.rodi.feature.settings"
}

dependencies {
    implementation(project(":core:domain"))
    implementation(libs.aboutlibraries.compose.m3)
    testImplementation(libs.bundles.robolectric.test)
    testRuntimeOnly(libs.junit.vintage.engine)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.bundles.unit.test)
    testImplementation(libs.bundles.flow.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}
