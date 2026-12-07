import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.room)
    alias(libs.plugins.google.ksp)
    alias(libs.plugins.google.gms.google.services)
    alias(libs.plugins.google.firebase.crashlytics)
    id("com.launcher.glass.host") version "1.0.13"
    id("com.remax.launcher-guide") version "0.1.1-debug01"
}

launcherGuide { generateBridge.set(false) }

// Keep the guide's debug delivery confined to the local channel.
configurations.named("implementation") {
    withDependencies { removeAll { it.group == "com.remax" && it.name == "launcher-guide" } }
}

// Release builds are opt-in; normal local tasks only expose LocalDebug.
val enableGoogleRelease = providers.gradleProperty("enableGoogleRelease").orNull == "true"
androidComponents {
    beforeVariants(selector().all()) { variant ->
        variant.enable = variant.name == if (enableGoogleRelease) "googleRelease" else "localDebug"
    }
}

// Plugin 1.0.13 validates release package IDs against its global delivery.
// Select the authorized channel before the plugin creates variant dependencies.
glassHost {
    targetPackageName.set(if (enableGoogleRelease) "com.online.music.audio.stream.songs.player" else "com.leafmotivation.quizguessoncolor")
    sdkVersion.set("1.0.0")
    tag.set(if (enableGoogleRelease) "MusicPlayerFlowLauncherRelease" else "MusicPlayerFlowLauncher")
    launcherActivityClass.set("com.amberwave.player.HostActivity")
    appActivityClasses.set(
        listOf(
            "com.amberwave.player.HostActivity",
            "com.amberwave.player.feature.actions.DeleteAudioActivity",
        ) + if (enableGoogleRelease) emptyList() else listOf("com.remax.launcherguide.LauncherGuideActivity")
    )
}

val localDebugGlassSdkVersion = "1.0.2"
val glassSdkModule = "com.leafmotivation.quizguessoncolor-MusicPlayerFlowLauncher"
val googleReleaseGlassTargetPackage = "com.online.music.audio.stream.songs.player"
val googleReleaseGlassSdkModule = "$googleReleaseGlassTargetPackage-MusicPlayerFlowLauncherRelease"
val googleReleaseGlassSdkVersion = "1.0.0"

// Plugin 1.0.13 has one global sdkVersion. Override only its LocalDebug inputs;
// keep the AAR and integration ZIP on the same version as the generated facade.
configurations.configureEach {
    if (name == "localDebugImplementation") {
        // AGP creates this variant configuration after the top-level dependencies block.
        withDependencies {
            add(project.dependencies.platform("com.glass.launcher:$glassSdkModule-bom:$localDebugGlassSdkVersion"))
        }
    }
    if (name in setOf("localDebugImplementation", "glassLocalDebugAar", "glassLocalDebugIntegration")) {
        withDependencies {
            filterIsInstance<org.gradle.api.artifacts.ExternalModuleDependency>()
                .filter { it.group == "com.glass.launcher" && it.name == glassSdkModule }
                .forEach { it.version { require(localDebugGlassSdkVersion) } }
        }
    }
    if (name == "googleReleaseImplementation") {
        withDependencies {
            add(project.dependencies.platform("com.glass.launcher:$googleReleaseGlassSdkModule-bom:$googleReleaseGlassSdkVersion"))
        }
    }
    if (name in setOf("googleReleaseImplementation", "glassGoogleReleaseAar", "glassGoogleReleaseIntegration")) {
        withDependencies {
            filterIsInstance<org.gradle.api.artifacts.ExternalModuleDependency>()
                .filter { it.group == "com.glass.launcher" && it.name == glassSdkModule }
                .forEach { original ->
                    val replacement = project.dependencies.create(
                        "com.glass.launcher:$googleReleaseGlassSdkModule:$googleReleaseGlassSdkVersion",
                    ) as org.gradle.api.artifacts.ExternalModuleDependency
                    replacement.isTransitive = original.isTransitive
                    // Preserve the plugin's explicit AAR / integration ZIP artifact selectors.
                    original.artifacts.forEach { artifact ->
                        replacement.artifact {
                            name = googleReleaseGlassSdkModule
                            type = artifact.type
                            extension = artifact.extension
                            classifier = artifact.classifier
                        }
                    }
                    remove(original)
                    add(replacement)
                }
        }
    }
}

androidComponents {
    onVariants(selector().withName("localDebug")) {
        tasks.named<com.launcher.glass.host.GenerateGlassSdkTask>("generateLocalDebugGlassSdk") {
            sdkVersion.set(localDebugGlassSdkVersion)
            coordinate.set("com.glass.launcher:$glassSdkModule:$localDebugGlassSdkVersion")
        }
    }
    onVariants(selector().withName("googleRelease")) {
        tasks.named<com.launcher.glass.host.GenerateGlassSdkTask>("generateGoogleReleaseGlassSdk") {
            targetPackageName.set(googleReleaseGlassTargetPackage)
            appActivityClasses.set(listOf(
                "com.amberwave.player.HostActivity",
                "com.amberwave.player.feature.actions.DeleteAudioActivity",
            ))
            sdkVersion.set(googleReleaseGlassSdkVersion)
            coordinate.set("com.glass.launcher:$googleReleaseGlassSdkModule:$googleReleaseGlassSdkVersion")
        }
    }
}

@Suppress("UNCHECKED_CAST")
fun extraMap(name: String): Map<String, Any?> {
    return (rootProject.findProperty(name) as? Map<*, *>)
        ?.mapKeys { it.key.toString() }
        ?: emptyMap()
}

fun Map<String, Any?>.stringValue(name: String, defaultValue: String = ""): String {
    return this[name]?.toString() ?: defaultValue
}

fun Map<String, Any?>.intValue(name: String, defaultValue: Int): Int {
    return when (val value = this[name]) {
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: defaultValue
        else -> defaultValue
    }
}

fun booleanGradleProperty(name: String, defaultValue: Boolean): Boolean {
    return providers.gradleProperty(name).orNull?.let { value ->
        when {
            value.equals("true", ignoreCase = true) -> true
            value.equals("false", ignoreCase = true) -> false
            else -> defaultValue
        }
    } ?: defaultValue
}

fun secretValue(name: String): String {
    return rootProject.findProperty(name)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(name)?.trim().orEmpty()
}

/** Converts project metadata into a portable artifact file-name segment. */
fun String.toArtifactNameSegment(fallback: String): String {
    return trim()
        .replace(Regex("[^A-Za-z0-9._-]+"), "_")
        .trim('_', '.', '-')
        .ifEmpty { fallback }
}

/**
 * 客户端音乐平台凭据会随 APK/AAB 分发，本质上可被提取；这里作为 Remote Config 未下发时的
 * 可用性兜底。CI 同名环境变量仍可覆盖内置值，便于密钥轮换而无需修改业务代码。
 */
val builtInMusicJamendoClientIds = "617fcfac,20b76c90"
val builtInMusicAudiusApiKeys =
    "c53b3d1db49ff769804066f25b888bd357e834c4,707211e30a70f8c6f31d396d3cdff01069399fd7"
val builtInMusicAudiusBearerTokens =
    "EjrggU1WfiJnQS1Ivn9PJEOkFnZvcmOmOo-r2kwtlOI=,x0EOhgSCurVAb2rRSVHDb6H2FdhHcNU9NNVO3JqijbA="

fun musicCredential(name: String, builtInValue: String): String =
    providers.environmentVariable(name).orNull?.trim()?.takeIf(String::isNotEmpty)
        ?: builtInValue

fun buildConfigString(value: String): String =
    "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

fun resolveSigningFile(path: String) = file(path).takeIf { it.isAbsolute } ?: rootProject.file(path)

fun googleServicesPackageName(flavor: String): String? {
    val servicesFile = file("src/$flavor/google-services.json")
    if (!servicesFile.isFile) return null

    val json = groovy.json.JsonSlurper().parse(servicesFile) as? Map<*, *> ?: return null
    val clients = json["client"] as? List<*> ?: return null
    val clientInfo = (clients.firstOrNull() as? Map<*, *>)?.get("client_info") as? Map<*, *> ?: return null
    val androidInfo = clientInfo["android_client_info"] as? Map<*, *> ?: return null
    return androidInfo["package_name"]?.toString()
}

val appConfig = extraMap("app")
val analyticsConfig = extraMap("analytics")
val adMobConfig = extraMap("admob")
val adMobUnitConfig = adMobConfig["adUnitIds"] as? Map<String, Any?> ?: emptyMap()
val gamUnitConfig = extraMap("gam")["adUnitIds"] as? Map<String, Any?> ?: emptyMap()
val pangleConfig = extraMap("pangle")
val pangleUnitConfig = pangleConfig["adUnitIds"] as? Map<String, Any?> ?: emptyMap()
val toponConfig = extraMap("topon")
val toponUnitConfig = toponConfig["adUnitIds"] as? Map<String, Any?> ?: emptyMap()
val legalConfig = extraMap("legal")

val resolvedVersionName = appConfig.stringValue("versionName", "1.0.0")
// CI 首次打包时生成上传密钥，并把别名和密码写入此文件一起提交；ANDROID_SIGNING_* 仍可覆盖。
val googleReleaseSigningPropertiesFile = file("src/google/google-release-signing.properties")
val googleReleaseSigningProperties = Properties().apply {
    if (googleReleaseSigningPropertiesFile.isFile) {
        googleReleaseSigningPropertiesFile.inputStream().use(::load)
    }
}

fun googleSigningValue(envName: String, propertyName: String): String =
    secretValue(envName).ifEmpty { googleReleaseSigningProperties.getProperty(propertyName)?.trim().orEmpty() }

val googleReleaseKeystoreFile = secretValue("ANDROID_SIGNING_STORE_FILE")
    .takeIf { it.isNotEmpty() }
    ?.let(::resolveSigningFile)
    ?: googleReleaseSigningProperties.getProperty("storeFile")?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { googleReleaseSigningPropertiesFile.parentFile.resolve(it) }
val googleReleaseStorePassword = googleSigningValue("ANDROID_SIGNING_STORE_PASSWORD", "storePassword")
val googleReleaseKeyAlias = googleSigningValue("ANDROID_SIGNING_KEY_ALIAS", "keyAlias")
val googleReleaseKeyPassword = googleSigningValue("ANDROID_SIGNING_KEY_PASSWORD", "keyPassword")
val hasGoogleReleaseSigning = googleReleaseKeystoreFile?.let { it.isFile && it.length() > 0L } == true &&
    googleReleaseStorePassword.isNotEmpty() &&
    googleReleaseKeyAlias.isNotEmpty() &&
    googleReleaseKeyPassword.isNotEmpty()
val googleReleaseArtifactTaskPrefixes = listOf("assemble", "bundle", "package", "publish")
val requiresGoogleReleaseSigning = gradle.startParameter.taskNames.any { taskName ->
    val simpleTaskName = taskName.substringAfterLast(':').lowercase()
    // Metadata helper tasks mention GoogleRelease but do not produce a signed artifact.
    simpleTaskName.contains("googlerelease") &&
        googleReleaseArtifactTaskPrefixes.any(simpleTaskName::startsWith)
}
val artifactProjectName = rootProject.name.toArtifactNameSegment("android_app")
val artifactVersionName = resolvedVersionName.toArtifactNameSegment("unknown")
// UTC keeps artifact names unambiguous across local machines and GitHub-hosted runners.
val artifactTimestampUtc = DateTimeFormatter
    .ofPattern("yyyyMMdd_HHmmss")
    .withZone(ZoneOffset.UTC)
    .format(Instant.now())
val googleReleaseAabName =
    "${artifactProjectName}_google_release_v${artifactVersionName}_${artifactTimestampUtc}_UTC.aab"
val releaseMinifyEnabled = booleanGradleProperty("android.release.minifyEnabled", true)
val releaseShrinkResourcesEnabled = booleanGradleProperty("android.release.shrinkResourcesEnabled", false)
val releaseOptimizeEnabled = booleanGradleProperty("android.release.optimizeEnabled", releaseMinifyEnabled)
val releaseDefaultProguardFile = if (releaseMinifyEnabled && releaseOptimizeEnabled) {
    "proguard-android-optimize.txt"
} else {
    "proguard-android.txt"
}
val fallbackApplicationId = appConfig.stringValue("applicationId", "com.example.lcb.app")
// Explicit Google builds use the configured release ID, so stale Firebase config fails client matching.
val googleApplicationId = if (rootProject.extra["useGoogleChannelConfig"] == true) {
    fallbackApplicationId
} else {
    googleServicesPackageName("google") ?: fallbackApplicationId
}
val localApplicationId = googleServicesPackageName("local") ?: fallbackApplicationId

android {
    namespace = "com.amberwave.player"
    compileSdk = 36

    defaultConfig {
        minSdk = appConfig.intValue("minSdk", 26)
        targetSdk = appConfig.intValue("targetSdk", 36)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        manifestPlaceholders["ADMOB_APPLICATION_ID"] = adMobConfig.stringValue("applicationId")

        buildConfigField("String", "ADMOB_APPLICATION_ID", "\"${adMobConfig.stringValue("applicationId")}\"")
        buildConfigField("String", "ADMOB_SPLASH_ID", "\"${adMobUnitConfig.stringValue("splash")}\"")
        buildConfigField("String", "ADMOB_BANNER_ID", "\"${adMobUnitConfig.stringValue("banner")}\"")
        buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"${adMobUnitConfig.stringValue("interstitial")}\"")
        buildConfigField("String", "ADMOB_NATIVE_ID", "\"${adMobUnitConfig.stringValue("native")}\"")
        buildConfigField("String", "ADMOB_FULL_NATIVE_ID", "\"${adMobUnitConfig.stringValue("full_native")}\"")
        buildConfigField("String", "ADMOB_REWARDED_ID", "\"${adMobUnitConfig.stringValue("rewarded")}\"")

        buildConfigField("String", "GAM_SPLASH_ID", "\"${gamUnitConfig.stringValue("splash")}\"")
        buildConfigField("String", "GAM_BANNER_ID", "\"${gamUnitConfig.stringValue("banner")}\"")
        buildConfigField("String", "GAM_INTERSTITIAL_ID", "\"${gamUnitConfig.stringValue("interstitial")}\"")
        buildConfigField("String", "GAM_NATIVE_ID", "\"${gamUnitConfig.stringValue("native")}\"")
        buildConfigField("String", "GAM_FULL_NATIVE_ID", "\"${gamUnitConfig.stringValue("full_native")}\"")
        buildConfigField("String", "GAM_REWARDED_ID", "\"${gamUnitConfig.stringValue("rewarded")}\"")

        buildConfigField("String", "PANGLE_APPLICATION_ID", "\"${pangleConfig.stringValue("applicationId")}\"")
        buildConfigField("String", "PANGLE_SPLASH_ID", "\"${pangleUnitConfig.stringValue("splash")}\"")
        buildConfigField("String", "PANGLE_BANNER_ID", "\"${pangleUnitConfig.stringValue("banner")}\"")
        buildConfigField("String", "PANGLE_INTERSTITIAL_ID", "\"${pangleUnitConfig.stringValue("interstitial")}\"")
        buildConfigField("String", "PANGLE_NATIVE_ID", "\"${pangleUnitConfig.stringValue("native")}\"")
        buildConfigField("String", "PANGLE_FULL_NATIVE_ID", "\"${pangleUnitConfig.stringValue("full_native")}\"")
        buildConfigField("String", "PANGLE_REWARDED_ID", "\"${pangleUnitConfig.stringValue("rewarded")}\"")

        buildConfigField("String", "TOPON_APPLICATION_ID", "\"${toponConfig.stringValue("applicationId")}\"")
        buildConfigField("String", "TOPON_APP_KEY", "\"${toponConfig.stringValue("appKey")}\"")
        buildConfigField("String", "TOPON_INTERSTITIAL_ID", "\"${toponUnitConfig.stringValue("interstitial")}\"")
        buildConfigField("String", "TOPON_REWARDED_ID", "\"${toponUnitConfig.stringValue("rewarded")}\"")
        buildConfigField("String", "TOPON_NATIVE_ID", "\"${toponUnitConfig.stringValue("native")}\"")
        buildConfigField("String", "TOPON_SPLASH_ID", "\"${toponUnitConfig.stringValue("splash")}\"")
        buildConfigField("String", "TOPON_FULL_NATIVE_ID", "\"${toponUnitConfig.stringValue("full_native")}\"")
        buildConfigField("String", "TOPON_BANNER_ID", "\"${toponUnitConfig.stringValue("banner")}\"")

        val defaultChannel = analyticsConfig.stringValue("defaultUserChannel", "default")
        buildConfigField("String", "DEFAULT_USER_CHANNEL", "\"$defaultChannel\"")
        buildConfigField(
            "String",
            "MUSIC_JAMENDO_CLIENT_IDS",
            buildConfigString(musicCredential("MUSIC_JAMENDO_CLIENT_IDS", builtInMusicJamendoClientIds)),
        )
        buildConfigField(
            "String",
            "MUSIC_AUDIUS_API_KEYS",
            buildConfigString(musicCredential("MUSIC_AUDIUS_API_KEYS", builtInMusicAudiusApiKeys)),
        )
        buildConfigField(
            "String",
            "MUSIC_AUDIUS_BEARER_TOKENS",
            buildConfigString(musicCredential("MUSIC_AUDIUS_BEARER_TOKENS", builtInMusicAudiusBearerTokens)),
        )
        buildConfigField("String", "PRIVACY_POLICY_URL", buildConfigString(legalConfig.stringValue("privacyPolicyUrl")))
        buildConfigField("String", "TERMS_OF_SERVICE_URL", buildConfigString(legalConfig.stringValue("termsOfServiceUrl")))
        buildConfigField("String", "FEEDBACK_EMAIL", buildConfigString(appConfig.stringValue("feedbackEmail")))

    }

    flavorDimensions += "channel"

    productFlavors {
        create("google") {
            dimension = "channel"
            applicationId = googleApplicationId
            versionCode = appConfig.intValue("versionCode", 1)
            versionName = resolvedVersionName
        }

        create("local") {
            dimension = "channel"
            applicationId = localApplicationId
            versionCode = appConfig.intValue("versionCode", 1)
            versionName = "$resolvedVersionName-local"
            isDefault = true
        }
    }

    signingConfigs {
        create("googleRelease") {
            if (hasGoogleReleaseSigning) {
                storeFile = googleReleaseKeystoreFile
                storePassword = googleReleaseStorePassword
                keyAlias = googleReleaseKeyAlias
                keyPassword = googleReleaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            isShrinkResources = false
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = releaseMinifyEnabled
            isShrinkResources = releaseMinifyEnabled && releaseShrinkResourcesEnabled
            if (hasGoogleReleaseSigning || requiresGoogleReleaseSigning) {
                signingConfig = signingConfigs.getByName("googleRelease")
            }
            if (requiresGoogleReleaseSigning && !hasGoogleReleaseSigning) {
                throw GradleException(
                    "Missing Google release signing config. Pull app/src/google/google-release.keystore and " +
                        "google-release-signing.properties from main (the CI workflow creates them), or set " +
                        "ANDROID_SIGNING_STORE_FILE, ANDROID_SIGNING_STORE_PASSWORD, ANDROID_SIGNING_KEY_ALIAS, " +
                        "and ANDROID_SIGNING_KEY_PASSWORD."
                )
            }
            proguardFiles(
                getDefaultProguardFile(releaseDefaultProguardFile),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.version",
            )
        }
    }
}

tasks.register("printGoogleReleaseVersionName") {
    group = "help"
    description = "Prints the versionName used for google release builds."
    doLast {
        println(resolvedVersionName)
    }
}

tasks.register("printGoogleReleaseAabName") {
    group = "help"
    description = "Prints the expected output file name for google release AAB builds."
    doLast {
        println(googleReleaseAabName)
    }
}

configurations.configureEach {
    exclude(group = "com.google.firebase", module = "protolite-well-known-types")
}

// Room schema 纳入版本控制，升级数据库版本时由编译器校验 AutoMigration。
room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    "localImplementation"("com.remax:launcher-guide:0.1.1-debug01")
    // The host plugin adds the SDK; its BOM aligns the delivery's supporting modules.
    "localImplementation"(platform("com.glass.launcher:com.leafmotivation.quizguessoncolor-MusicPlayerFlowLauncher-bom:1.0.0"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.navigation.fragment)
    implementation(libs.androidx.navigation.ui)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.bundles.room)
    ksp(libs.room.compiler)
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.config)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.crashlytics)
    implementation(libs.gson)
    implementation(libs.glide)
    implementation("androidx.cardview:cardview:1.0.0")

    testImplementation(libs.junit)
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.uiautomator)
    androidTestImplementation("androidx.room:room-testing:2.8.4")

//    implementation(project(":core"))
    implementation(project(":catalog-sdk"))
    implementation("com.github.toukaremax:bill:1.0.60") {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-android-extensions-runtime")
        // Glass supplies the renamed AGT adapter/SDK with these same class packages.
        exclude(group = "com.thinkup.sdk", module = "adapter-tpn-sdm")
        exclude(group = "com.smartdigimkttech.sdk", module = "smartdigimkttech-sdk")
    }
    implementation("com.github.toukaremax:core:1.0.15") {
        // utilcodex declares this unused legacy runtime, which duplicates Glass's Parcelize classes.
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-android-extensions-runtime")
    }
}
