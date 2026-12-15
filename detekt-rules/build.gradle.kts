import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version libs.versions.kotlin
}

// Resolved by the app as `com.wire.android:wire-android-detekt-rules` through Gradle's included-build substitution.
// Neither `com.wire:detekt-rules` (the old external jar) nor `com.wire.kalium:detekt-rules` (Kalium's rules).
group = "com.wire.android"

dependencies {
    compileOnly(libs.detekt.api)

    testImplementation(libs.detekt.test)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
