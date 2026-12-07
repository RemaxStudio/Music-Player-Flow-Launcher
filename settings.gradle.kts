import java.util.Properties

pluginManagement {
    repositories {
        maven {
            url = uri("https://maven.pkg.github.com/remax-ci2/remax-launcher-guide")
            credentials {
                username = providers.gradleProperty("launcherGuide.maven.username").orElse(providers.environmentVariable("LAUNCHER_GUIDE_MAVEN_USERNAME")).orNull
                password = providers.gradleProperty("launcherGuide.maven.password").orElse(providers.environmentVariable("LAUNCHER_GUIDE_MAVEN_PASSWORD")).orNull
            }
            content {
                includeGroup("com.remax")
                includeGroup("com.remax.launcher-guide")
            }
        }
        maven {
            url = uri("http://v4.9ms.co:18081/repository/tk_my/")
            isAllowInsecureProtocol = true
            credentials {
                username = providers.gradleProperty("GLASS_MAVEN_USERNAME").orElse(providers.environmentVariable("GLASS_MAVEN_USERNAME")).orNull
                password = providers.gradleProperty("GLASS_MAVEN_PASSWORD").orElse(providers.environmentVariable("GLASS_MAVEN_PASSWORD")).orNull
            }
            content { includeGroupByRegex("com\\.launcher\\.glass(\\..*)?") }
        }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

val buildConfigFile = file("build.config.properties")
val buildConfig = Properties()
if (buildConfigFile.exists()) {
    buildConfig.load(buildConfigFile.inputStream())
}

// Core SDK 仍由私有 ReMax Maven 仓库提供；这些凭据不再与 Launcher 命名耦合。
val remaxGithubUser = buildConfig.getProperty("github.user")
    ?: System.getenv("REMAX_SDK_GITHUB_USER")
    ?: System.getenv("LAUNCHER_SDK_GITHUB_USER")
    ?: System.getenv("GITHUB_ACTOR")
val remaxGithubToken = buildConfig.getProperty("github.token")
    ?: System.getenv("REMAX_SDK_GITHUB_TOKEN")
    ?: System.getenv("LAUNCHER_SDK_GITHUB_TOKEN")
    ?: System.getenv("GITHUB_TOKEN")

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven {
            url = uri("https://maven.pkg.github.com/remax-ci2/remax-launcher-guide")
            credentials {
                username = providers.gradleProperty("launcherGuide.maven.username").orElse(providers.environmentVariable("LAUNCHER_GUIDE_MAVEN_USERNAME")).orNull
                password = providers.gradleProperty("launcherGuide.maven.password").orElse(providers.environmentVariable("LAUNCHER_GUIDE_MAVEN_PASSWORD")).orNull
            }
            content { includeModule("com.remax", "launcher-guide") }
        }
        maven {
            url = uri("http://v4.9ms.co:18081/repository/tk_my/")
            isAllowInsecureProtocol = true
            credentials {
                username = providers.gradleProperty("GLASS_MAVEN_USERNAME").orElse(providers.environmentVariable("GLASS_MAVEN_USERNAME")).orNull
                password = providers.gradleProperty("GLASS_MAVEN_PASSWORD").orElse(providers.environmentVariable("GLASS_MAVEN_PASSWORD")).orNull
            }
            content {
                includeGroupByRegex("com\\.glass\\.launcher(\\..*)?")
                includeGroup("com.flexad.sdk")
                includeGroup("com.thinkup.sdk")
                includeVersion("com.google.firebase", "firebase-config", "23.0.1.1-glass.6")
            }
        }
        google()
        mavenCentral()
        maven("https://jitpack.io")
        maven("https://artifact.bytedance.com/repository/pangle/")
        maven("https://repo.itextsupport.com/android")
        maven("https://repo.dgtverse.cn/repository/maven-public/")
        maven("https://dl-maven-android.mintegral.com/repository/mbridge_android_sdk_oversea")
        maven("https://android-sdk.is.com/")
        maven("https://jfrog.anythinktech.com/artifactory/overseas_sdk")
        maven("https://artifacts.applovin.com/android")
        maven("https://cboost.jfrog.io/artifactory/chartboost-ads/")
        maven("https://cboost.jfrog.io/artifactory/chartboost-mediation")
        maven("https://cboost.jfrog.io/artifactory/chartboost-core")
        maven {
            url = uri("https://maven.pkg.github.com/toukaRemax/remax_sdk")
            credentials {
                username = remaxGithubUser
                password = remaxGithubToken
            }
        }
    }
}

rootProject.name = "MusicPlayerFlowLauncher"
include(":app")
//include(":core")
include(":catalog-sdk")
