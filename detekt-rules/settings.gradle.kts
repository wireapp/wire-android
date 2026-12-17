// Not `detekt-rules`, the name of Kalium's rules build, so the two artifacts are not confused.
rootProject.name = "wire-android-detekt-rules"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
    // Use Kalium's versions so the rules compile against the same detekt that runs them.
    versionCatalogs {
        create("libs") {
            from(files("../kalium/gradle/libs.versions.toml"))
        }
    }
}
