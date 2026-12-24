import customization.ConfigurationFileImporter
import customization.Customization.isCustomizationEnabled
import customization.NormalizedFlavorSettings

/*
 * Wire
 * Copyright (C) 2024 Wire Swiss GmbH
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see http://www.gnu.org/licenses/.
 */

plugins {
    // Application Specific plugins
    id(libs.plugins.wire.android.application.get().pluginId)
    // id(BuildPlugins.kotlinAndroidExtensions)
    id(BuildPlugins.kotlinParcelize)
    id(BuildPlugins.junit5)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    id(libs.plugins.wire.compose.compiler.get().pluginId)
    alias(libs.plugins.compose.stability.analyzer)

    id(libs.plugins.aboutLibraries.get().pluginId)

    // Project script plugins
    id(ScriptPlugins.variants)
    id(ScriptPlugins.quality)
    id(ScriptPlugins.compilation)
    id(ScriptPlugins.testing)
    id(libs.plugins.wire.kover.get().pluginId)
    id(libs.plugins.wire.versionizer.get().pluginId)
    alias(libs.plugins.screenshot)
}

repositories {
    google()
}

val nonFreeFlavors = setOf("prod", "alpha", "beta", "dev")
val fossFlavors = setOf("fdroid")
val internalFlavors = setOf("alpha", "beta", "dev")
val allFlavors = nonFreeFlavors + fossFlavors

private fun getFlavorsSettings(): NormalizedFlavorSettings =
    try {
        val file = file("${project.rootDir}/default.json")
        val configurationFileImporter = ConfigurationFileImporter()
        configurationFileImporter.loadConfigsFromFile(file)
    } catch (e: Exception) {
        error(">> Error reading current flavors, exception: ${e.localizedMessage}")
    }

android {
    defaultConfig {
        val navigationDiagnosticsEnabled = providers
            .gradleProperty("wire.navigation.diagnostics")
            .orNull
            ?.toBooleanStrictOrNull()
            ?: false
        buildConfigField(
            "boolean",
            "NAVIGATION_DIAGNOSTICS_ENABLED",
            navigationDiagnosticsEnabled.toString(),
        )

        ndk {
            abiFilters.apply {
                add("armeabi-v7a")
                add("arm64-v8a")
                add("x86_64")
            }
        }

        val datadogApiKeyKey = "DATADOG_CLIENT_TOKEN"
        val datadogApiKey: String? = System.getenv(datadogApiKeyKey) ?: project.getLocalProperty(datadogApiKeyKey, null)
        buildConfigField("String", datadogApiKeyKey, datadogApiKey?.let { "\"$it\"" } ?: "null")

        val datadogAppIdKey = "DATADOG_APP_ID"
        val appId: String? = System.getenv(datadogAppIdKey) ?: project.getLocalProperty(datadogAppIdKey, null)
        buildConfigField("String", datadogAppIdKey, appId?.let { "\"$it\"" } ?: "null")

        // DOMAIN_REMOVAL_KEYS_FOR_REPAIR json format {"domain": ["some hex string key"]}
        val domainRemovalKeysForRepair = "DOMAIN_REMOVAL_KEYS_FOR_REPAIR"
        val domainKeysJson: String? = System.getenv(domainRemovalKeysForRepair) ?: project.getLocalProperty(domainRemovalKeysForRepair, null)
        val domainKeysHashMap = if (domainKeysJson != null) {
            try {
                val parsed = groovy.json.JsonSlurper().parseText(domainKeysJson)
                val jsonMap = (parsed as? Map<*, *>)?.mapNotNull { (domain, keys) ->
                    val domainName = domain as? String ?: return@mapNotNull null
                    val domainKeys = (keys as? List<*>)?.mapNotNull { it as? String } ?: return@mapNotNull null
                    domainName to domainKeys
                }?.toMap().orEmpty()
                val javaMapEntries = jsonMap.entries.joinToString("; ") { (domain, keys) ->
                    val keysList = keys.joinToString("\", \"", "\"", "\"")
                    "put(\"$domain\", java.util.Arrays.asList($keysList))"
                }
                "new java.util.HashMap<String, java.util.List<String>>(){{$javaMapEntries;}}"
            } catch (e: Exception) {
                println("Error parsing domain removal keys: ${e.message}")
                "new java.util.HashMap<String, java.util.List<String>>()"
            }
        } else {
            "new java.util.HashMap<String, java.util.List<String>>()"
        }
        buildConfigField(
            "java.util.Map<String, java.util.List<String>>",
            domainRemovalKeysForRepair,
            domainKeysHashMap
        )
    }
    // Most of the configuration is done in the build-logic
    // through the Wire Application convention plugin

    // Remove protobuf-java as dependencies, so we can get protobuf-lite
    configurations.implementation.configure {
        exclude(module = "protobuf-java")
    }

    packaging {
        resources.pickFirsts.add("google/protobuf/*.proto")
        jniLibs.pickFirsts.add("**/libsodium.so")
    }
    buildFeatures {
        buildConfig = true
    }
    experimentalProperties["android.experimental.enableScreenshotTest"] = true

    testOptions {
        unitTests.all { test ->
            // Robolectric loads multiple Android SDKs in the test JVM, separate from the Gradle daemon.
            test.maxHeapSize = "2g"
        }
        screenshotTests {
            imageDifferenceThreshold = 0.0001f // 0.01%
        }
        // One device on purpose: Gradle starts devices x shards emulators, see
        // -Pandroid.experimental.androidTest.numManagedDeviceShards.
        managedDevices {
            localDevices {
                create("pixel6Api31") {
                    device = "Pixel 6"
                    apiLevel = 31
                    systemImageSource = "aosp-atd"
                }
            }
        }
    }

    sourceSets {
        allFlavors.forEach { flavor ->
            getByName(flavor) {
                if (flavor in internalFlavors) {
                    kotlin.directories.add("src/private/kotlin")
                    println("Adding external datadog logger private sourceSets to '$flavor' flavor")
                } else {
                    kotlin.directories.add("src/public/kotlin")
                    println("Adding external datadog logger sourceSets to '$flavor' flavor")
                }

                if (flavor in fossFlavors) {
                    kotlin.directories.add("src/foss/kotlin")
                    kotlin.directories.add("src/prod/kotlin")
                    res.directories.add("src/prod/res")
                    println("Adding FOSS sourceSets to '$flavor' flavor")
                } else {
                    kotlin.directories.add("src/nonfree/kotlin")
                    println("Adding non-free sourceSets to '$flavor' flavor")
                }
            }
        }
        getByName("androidTest") {
            kotlin.directories.add("src/androidTest/kotlin")
        }
        create("screenshotTest") {
            java.directories.add("src/screenshotTest/kotlin")
            kotlin.directories.add("src/screenshotTest/kotlin")
            res.directories.add("src/main/res")
        }
    }

    lint {
        checkReleaseBuilds = false
    }
}

baselineProfile {
    mergeIntoMain = false
    saveInSrc = true
    automaticGenerationDuringBuild = false
    dexLayoutOptimization = true
}

// Skip AboutLibraries configuration when running lint to reduce memory usage
if (!project.hasProperty("skip.aboutlibraries")) {
    aboutLibraries {
        export.excludeFields.add("generated")
    }
}

dependencies {
    implementation(libs.kermit.io)

    implementation("com.wire.kalium:kalium-logic")
    implementation("com.wire.kalium:kalium-network")
    implementation("com.wire.kalium:kalium-util")
    implementation("com.wire.kalium:kalium-cells")
    implementation("com.wire.kalium:kalium-core-libsodium")
    testRuntimeOnly(libs.libsodium.bindings.jvm)
    androidTestImplementation("com.wire.kalium:kalium-mocks")
    androidTestImplementation("com.wire.kalium:kalium-network")

    fun implementationWithCoverage(dependency: ProjectDependency) {
        implementation(dependency)
        kover(dependency)
    }
    implementationWithCoverage(projects.core.uiCommon)
    implementationWithCoverage(projects.core.datastore)
    implementationWithCoverage(projects.core.di)
    implementationWithCoverage(projects.core.media)
    implementationWithCoverage(projects.core.videoPlayer)
    implementationWithCoverage(projects.core.audioPlayer)
    implementationWithCoverage(projects.core.pdfViewer)
    implementationWithCoverage(projects.core.notification)
    implementationWithCoverage(projects.core.navigation)
    implementationWithCoverage(projects.core.search)
    implementationWithCoverage(projects.features.cells)
    implementationWithCoverage(projects.features.sketch)
    implementationWithCoverage(projects.features.meetings)
    implementationWithCoverage(projects.features.sync)

    // Anonymous Analytics
    val flavors = getFlavorsSettings()
    val isCustomBuild = isCustomizationEnabled(rootDir)
    flavors.flavorMap.entries.forEach { (key, configs) ->
        if (configs["analytics_enabled"] as? Boolean == true && !isCustomBuild) {
            println(">> Dependency Anonymous Analytics is enabled for [$key] flavor")
            add("${key}Implementation", project(":core:analytics-enabled"))
            add("test${key.replaceFirstChar(Char::titlecase)}Implementation", project(":core:analytics-disabled"))
        } else {
            println(">> Dependency Anonymous Analytics is disabled for [$key] flavor")
            add("${key}Implementation", project(":core:analytics-disabled"))
        }
    }

    // Application dependencies
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.dataStore)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.exifInterface)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.startup)

    implementation(libs.ktx.dateTime)
    implementation(libs.material)
    implementation(libs.coroutines.android)
    implementation(libs.visibilityModifiers)
    implementation(libs.ktx.serialization)
    implementation(libs.ktx.immutableCollections)

    // Image loading
    implementation(libs.coil.core)
    implementation(libs.coil.gif)
    implementation(libs.coil.video)
    implementation(libs.coil.compose)

    // RSS feed loading
    implementation(libs.rss.parser)

    // Androidx - Lifecycle
    implementation(libs.androidx.lifecycle.viewModel)
    implementation(libs.androidx.lifecycle.viewModelCompose)
    implementation(libs.androidx.lifecycle.liveData)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewModelSavedState)

    // Compose
    val composeBom = enforcedPlatform(libs.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.preview)
    implementation(libs.compose.activity)
    implementation(libs.compose.constraintLayout)
    implementation(libs.compose.runtime.liveData)

    implementation(libs.androidx.paging3)
    implementation(libs.androidx.paging3Compose)

    implementation(libs.androidx.profile.installer)
    "baselineProfile"(project(":benchmark"))

    // Compose iterative code, layout inspector, etc.
    debugImplementation(libs.compose.ui.tooling)

    // Emoji
    implementation(libs.androidx.emoji.picker)

    // smaller view models
    implementation(libs.resaca.core)
    implementation(libs.metrox.viewModelCompose)
    implementation(libs.bundlizer.core)

    allFlavors.forEach { flavor ->
        if (flavor in nonFreeFlavors) {
            println("Adding nonfree libraries to '$flavor' flavor")
            add("${flavor}Implementation", platform(libs.firebase.bom))
            add("${flavor}Implementation", libs.firebase.fcm)
            add("${flavor}Implementation", libs.googleGms.location)
        } else {
            println("Skipping nonfree libraries for '$flavor' flavor")
        }
    }
    implementation(libs.androidx.work)

    // commonMark
    implementation(libs.commonmark.core)
    implementation(libs.commonmark.strikethrough)
    implementation(libs.commonmark.tables)

    implementation(libs.aboutLibraries.core)
    implementation(libs.aboutLibraries.compose.core)
    implementation(libs.compose.qr.code)
    implementation(libs.enterprise.feedback)

    // screenshot testing
    screenshotTestImplementation(libs.compose.ui.tooling)
    screenshotTestImplementation(libs.screenshot.validation.api)

    // Unit/Android tests dependencies
    testImplementation(libs.androidx.test.archCore)
    testImplementation(libs.junit4) // Maybe migrate completely to Junit 5?
    testImplementation(libs.junit5.core)
    testImplementation(libs.junit5.params)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.mockk.core)
    testImplementation(libs.turbine)
    testImplementation(libs.okio.fakeFileSystem)
    testImplementation(libs.robolectric)
    testRuntimeOnly(libs.junit5.vintage.engine)
    testRuntimeOnly(libs.junit5.engine)
    testImplementation(libs.androidx.paging.testing)

    // Acceptance/Functional tests dependencies
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.espresso.intents)
    androidTestImplementation(libs.androidx.espresso.accessibility)
    androidTestImplementation(libs.hamcrest)

    androidTestImplementation(libs.androidx.test.extJunit)
    androidTestImplementation(libs.androidx.test.uiAutomator)
    androidTestImplementation(libs.androidx.test.work)

    androidTestImplementation(libs.coroutines.test)
    androidTestImplementation(libs.mockk.android)
    testImplementation(libs.compose.ui.test.junit)
    androidTestImplementation(libs.compose.ui.test.junit)
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestUtil(libs.androidx.test.orchestrator)

    // Development dependencies
    debugImplementation(libs.leakCanary)

    // oauth dependencies
    implementation(libs.openIdAppOauth)

    // Alpha, dev, and beta only tracking & logging
    devImplementation(libs.dataDog.core)
    alphaImplementation(libs.dataDog.core)
    betaImplementation(libs.dataDog.core)

    devImplementation(libs.dataDog.logs)
    alphaImplementation(libs.dataDog.logs)
    betaImplementation(libs.dataDog.logs)

    devImplementation(libs.dataDog.trace)
    alphaImplementation(libs.dataDog.trace)
    betaImplementation(libs.dataDog.trace)

    devImplementation(libs.dataDog.rum)
    alphaImplementation(libs.dataDog.rum)
    betaImplementation(libs.dataDog.rum)

    devImplementation(libs.dataDog.compose)
    alphaImplementation(libs.dataDog.compose)
    betaImplementation(libs.dataDog.compose)

    implementation(projects.ksp)
    ksp(project(":ksp"))

    testImplementation(testFixtures(projects.core.uiCommon))
}
