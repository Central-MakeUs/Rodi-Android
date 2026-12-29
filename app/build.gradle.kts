import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension
import com.google.gms.googleservices.GoogleServicesPlugin.GoogleServicesPluginConfig
import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import com.google.gms.googleservices.GoogleServicesTask
import groovy.json.JsonSlurper
import java.nio.file.Files
import java.util.Properties

plugins {
    id("dororong.rodi.android.application")
    alias(libs.plugins.aboutlibraries.android)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.firebase.crashlytics) apply false
    id("dororong.rodi.android.hilt")
    id("dororong.rodi.kover")
}

// JSON 1.13의 Kotlin 2.4 메타데이터를 Hilt의 Java 처리기에서도 읽을 수 있어야 한다.
val hiltMetadataVersion = libs.versions.kotlin.get()
configurations.matching { it.name.startsWith("hiltAnnotationProcessor") }.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin" && requested.name == "kotlin-metadata-jvm") {
            useVersion(hiltMetadataVersion)
        }
    }
}

val localProperties = Properties().apply {
    val localProps = rootProject.file("local.properties")
    if (localProps.exists()) localProps.inputStream().use { load(it) }
}

val releaseSigningProperties = Properties().apply {
    val signingProps = rootProject.file("keystore.properties")
    if (signingProps.exists()) signingProps.inputStream().use { load(it) }
}

fun Properties.requireNotBlank(key: String, source: String): String =
    getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
        ?: throw GradleException("${source}에 '$key'가 설정되지 않았습니다.")

val kakaoNativeAppKey: String = localProperties.requireNotBlank("KAKAO_NATIVE_APP_KEY", "local.properties")
val hasLocalReleaseSigning = releaseSigningProperties.isNotEmpty()

// debug와 벤치마크도 운영 패키지명을 쓰므로 설정 파일이 있는 dev·release에만 SDK를 넣는다.
val firebaseProjects = mapOf("dev" to "rodi-dev", "release" to "rodi-prod")
val canUploadMapping = providers.environmentVariable("GITHUB_ACTIONS").orNull == "true" &&
    providers.environmentVariable("GITHUB_JOB").orNull == "upload_mapping"
val crashlyticsBuildTypes = firebaseProjects.keys.filter {
    file("src/$it/google-services.json").isFile || (canUploadMapping && it == "release")
}

if (crashlyticsBuildTypes.isNotEmpty()) {
    pluginManager.apply(libs.plugins.google.services.get().pluginId)
    pluginManager.apply(libs.plugins.firebase.crashlytics.get().pluginId)
    // 로컬 릴리스도 매핑 ID를 생성하되, 전송은 게시 후 별도 작업에서만 실행한다.
    tasks.matching { it.name == "uploadCrashlyticsMappingFileRelease" }.configureEach {
        onlyIf("검증된 릴리스의 매핑 전송 작업에서만 허용") { canUploadMapping }
    }
    extensions.configure<GoogleServicesPluginConfig> {
        missingGoogleServicesStrategy = MissingGoogleServicesStrategy.IGNORE
    }
    androidComponents.onVariants { variant ->
        val buildType = variant.name
        val taskName = "process${buildType.replaceFirstChar(Char::uppercaseChar)}GoogleServices"
        tasks.named<GoogleServicesTask>(taskName) {
            if (buildType !in crashlyticsBuildTypes) {
                googleServicesJsonFiles.set(emptyList())
                // IGNORE는 설정이 사라져도 직전 빌드의 앱 ID와 리소스를 지우지 않는다.
                doFirst {
                    check(outputDirectory.get().asFile.deleteRecursively())
                    Files.deleteIfExists(gmpAppId.get().asFile.toPath())
                }
                return@named
            }
            val config = file("src/$buildType/google-services.json")
            val expectedProject = firebaseProjects.getValue(buildType)
            googleServicesJsonFiles.set(listOf(config))
            doFirst {
                val json = JsonSlurper().parse(config) as Map<*, *>
                val projectInfo = json["project_info"] as? Map<*, *>
                check(projectInfo?.get("project_id") == expectedProject) {
                    "src/$buildType/google-services.json은 $expectedProject 프로젝트의 설정이어야 합니다."
                }
            }
        }
    }
}

android {
    testOptions.unitTests.isIncludeAndroidResources = true
    namespace = "com.dororong.rodi"

    defaultConfig {
        applicationId = "com.dororong.rodi"
        versionCode = 30
        versionName = "1.5.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "KAKAO_NATIVE_APP_KEY", "\"$kakaoNativeAppKey\"")
        buildConfigField("String", "RODI_BASE_URL", "\"https://api.stillstar.store/api/v1/\"")
        buildConfigField("String", "CLARITY_PROJECT_ID", "\"\"")
        // 내부 테스트 트랙은 release 빌드라 BuildConfig.DEBUG로는 가를 수 없다. 릴리스 워크플로의
        // prerelease 판정과 같은 기준(-alpha/-beta/-rc)으로, 정식 버전에서는 빌드 시점에 빠진다.
        buildConfigField(
            "boolean",
            "SHOW_TEST_MENU",
            Regex("-(alpha|beta|rc)").containsMatchIn(checkNotNull(versionName)).toString(),
        )
        manifestPlaceholders["KAKAO_NATIVE_APP_KEY"] = kakaoNativeAppKey
    }

    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasLocalReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(
                    releaseSigningProperties.requireNotBlank("storeFile", "keystore.properties"),
                )
                storePassword = releaseSigningProperties.requireNotBlank("storePassword", "keystore.properties")
                keyAlias = releaseSigningProperties.requireNotBlank("keyAlias", "keystore.properties")
                keyPassword = releaseSigningProperties.requireNotBlank("keyPassword", "keystore.properties")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "SHOW_TEST_MENU", "true")
        }
        create("dev") {
            initWith(getByName("debug"))
            matchingFallbacks += "debug"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("String", "RODI_BASE_URL", "\"https://dev-api.stillstar.store/api/v1/\"")
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "CLARITY_PROJECT_ID", "\"xuepsqfoyk\"")
        }
        // Baseline Profile 플러그인이 release를 바탕으로 만드는 빌드 타입이다. benchmarkRelease는
        // Macrobenchmark 측정, nonMinifiedRelease는 Baseline Profile 생성에 쓰인다. 여기서 먼저 만들면
        // 플러그인이 release를 복사하지 않고 자기 강제 속성(debuggable·profileable 등)만 덮으므로,
        // release를 직접 복사한 뒤 release에서 물려받으면 안 되는 두 가지만 바꾼다.
        // - prod Clarity ID를 물려받으면 자동화된 실행까지 prod 세션으로 잡힌다.
        // - release 키 없이도 로컬·에뮬레이터에서 설치할 수 있도록 debug 키로 서명한다.
        listOf("benchmarkRelease", "nonMinifiedRelease").forEach { name ->
            create(name) {
                initWith(getByName("release"))
                signingConfig = signingConfigs.getByName("debug")
                buildConfigField("String", "CLARITY_PROJECT_ID", "\"\"")
            }
            // Baseline Profile 플러그인이 releaseImplementation 의존성도 복사한다.
            configurations.named("${name}Implementation") {
                exclude(group = "com.google.firebase", module = "firebase-crashlytics")
                exclude(group = "com.google.firebase", module = "firebase-bom")
            }
        }
        if (crashlyticsBuildTypes.isNotEmpty()) {
            configureEach {
                val uploadMapping = name == "release" && name in crashlyticsBuildTypes
                configure<CrashlyticsExtension> {
                    mappingFileUploadEnabled = uploadMapping
                }
            }
        }
    }
    buildFeatures {
        buildConfig = true
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:domain"))
    implementation(project(":core:ui"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:entry"))
    implementation(project(":feature:home"))
    implementation(project(":feature:mypage"))
    implementation(project(":feature:course-registration"))
    implementation(project(":feature:settings"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.bundles.navigation3)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.bundles.hilt.compose)
    implementation(libs.bundles.kakao.navigation)
    implementation(libs.clarity.compose)
    crashlyticsBuildTypes.forEach { buildType ->
        add("${buildType}Implementation", platform(libs.firebase.bom))
        add("${buildType}Implementation", libs.firebase.crashlytics)
    }
    // AndroidManifest.xml이 이 라이브러리의 AuthCodeHandlerActivity를 직접 참조한다.
    // feature:auth를 통해 transitive로 포함돼 런타임엔 문제없지만, lint의 MissingClass
    // 검사는 app 모듈의 직접 의존성만 보므로 명시적으로 추가한다.
    implementation(libs.kakao.user)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.timber)
    ksp(libs.hilt.compiler)
    testImplementation(libs.bundles.robolectric.test)
    testRuntimeOnly(libs.junit.vintage.engine)
    testImplementation(libs.bundles.unit.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.bundles.android.test)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    baselineProfile(project(":benchmark"))
}
