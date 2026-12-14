import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.api.tasks.PathSensitivity
import java.util.Properties

// Apply your test library plugin
plugins {
    id(libs.plugins.wire.android.test.library.get().pluginId)
    alias(libs.plugins.kotlin.serialization)
    id(libs.plugins.wire.compose.compiler.get().pluginId)
}

// Map to store environment variables (secrets)
val env = Properties()

// File where secrets will be saved/generated
val secretsJson = rootProject.file("secrets.json")

val deviceSecretSections = setOf(
    "CALLINGSERVICE_BASIC_AUTH",
    "KEYCLOAK_QA_AUTOMATION",
    "LARGE_TEAM_MEMBER_LOGIN_DETAILS",
    "LARGE_TEAM_MEMBER2_LOGIN_DETAILS",
    "LARGE_TEAM_OWNER_LOGIN_DETAILS",
    "SOCKS_PROXY_PASSWORD"
)

fun Any?.asStringAnyMap(): Map<String, Any?> = when (this) {
    is Map<*, *> -> entries.mapNotNull { (key, value) ->
        val stringKey = key as? String ?: return@mapNotNull null
        stringKey to value
    }.toMap()
    else -> emptyMap()
}

fun Any?.asListOfStringAnyMaps(): List<Map<String, Any?>> = when (this) {
    is List<*> -> mapNotNull { it.asStringAnyMap().takeIf { map -> map.isNotEmpty() } }
    else -> emptyList()
}

// Function to sanitize keys by replacing spaces and dashes with underscores, and making uppercase
fun sanitize(text: String): String {
    return text.replace("[.\\-\\s]+".toRegex(), "_").uppercase()
}

// Function to escape special characters for BuildConfig string fields
fun escapeForBuildConfig(value: String): String {
    return value
        .replace("\\", "\\\\")  // Escape backslash
        .replace("\"", "\\\"")  // Escape quotes
        .replace("\n", "\\n")   // Escape new lines
        .replace("\r", "")      // Remove carriage returns (optional)
}

// CI can provide the test service URL through the environment, while local
// builds can set it once in the ignored local.properties file. A Gradle
// property remains useful for one-off overrides from the command line.
val testServiceUrl = providers.environmentVariable("TEST_SERVICE_URL").orNull
    ?: providers.gradleProperty("testServiceUrl").orNull
    ?: project.getLocalProperty("testServiceUrl", "")

// Local builds use a Gradle override or local.properties, defaulting to custom.
// CI overrides this compiled value through the callingServiceEnv instrumentation argument.
val callingServiceEnv = providers.gradleProperty("callingServiceEnv").orNull
    ?: project.getLocalProperty("callingServiceEnv", "custom")

// If secrets.json exists, parse and load values into env map
if (secretsJson.exists()) {
    // Parse secrets JSON as a map of item title -> item details
    val parsed = JsonSlurper().parse(secretsJson).asStringAnyMap()

    parsed.forEach { (title, item) ->
        val sectionName = sanitize(title)  // Sanitize the section/item title

        // TESTINY_API_KEY_ANDROID and any future host-only values must never be
        // compiled into the instrumentation APK installed on physical devices.
        val isDeviceSecret = sectionName.startsWith("BACKENDCONNECTION_") || sectionName in deviceSecretSections
        if (!isDeviceSecret) return@forEach

        // Get the fields as a map of label -> field details
        val fields = item.asStringAnyMap()["fields"].asStringAnyMap()

        // For each field, create env variable with sanitized key and store value
        for ((label, field) in fields) {
            val key = "${sectionName}_${sanitize(label)}"
            val value = field.asStringAnyMap()["value"]?.toString() ?: ""
            env[key] = value
        }
    }
}

android {
    namespace = "com.wire.android.testSupport"

    defaultConfig {
        buildConfigField(
            "String",
            "TEST_SERVICE_URL",
            "\"${escapeForBuildConfig(testServiceUrl)}\""
        )

        buildConfigField(
            "String",
            "CALLING_SERVICE_ENV",
            "\"${escapeForBuildConfig(callingServiceEnv)}\""
        )

        // Inject environment variables as BuildConfig fields
        env.forEach { (key, value) ->
            buildConfigField("String", key.toString(), "\"${escapeForBuildConfig(value.toString())}\"")
        }
    }

    buildFeatures {
        buildConfig = true  // Enable generation of BuildConfig class
    }
}

// Regenerate BuildConfig when backend secrets change, for example when a new backend is added.
if (secretsJson.exists()) {
    tasks.matching { it.name.startsWith("generate") && it.name.endsWith("BuildConfig") }.configureEach {
        inputs.file(secretsJson)
            .withPropertyName("secretsJson")
            .withPathSensitivity(PathSensitivity.RELATIVE)
    }
}

dependencies {
    // Android test dependencies
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.extJunit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.test.uiAutomator)
    implementation(libs.datafaker)
    implementation(libs.ktx.serialization)
}

// Register a custom Gradle task 'fetchSecrets' to fetch secrets from 1Password CLI and generate secrets.json
tasks.register("fetchSecrets") {
    // Only run if secrets.json doesn't exist or needs updating
    outputs.file(rootProject.file("secrets.json"))

    doLast {
        val secretsFile = rootProject.file("secrets.json")
        if (!secretsFile.exists()) {
            val vaultName = "Test Automation"

            // Helper function to execute shell commands and capture output
            fun runCommand(command: List<String>): String {
                val process = ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start()
                val output = process.inputStream.bufferedReader().use { it.readText() }
                val exitCode = process.waitFor()
                check(exitCode == 0) {
                    "Command failed (${command.joinToString(" ")}): $output"
                }
                return output.trim()
            }

            // 1. List all items in the vault, output in JSON format
            val listOutput = runCommand(listOf("op", "item", "list", "--vault", vaultName, "--format", "json"))

            // Parse the list output into a List of maps
            val items = JsonSlurper().parseText(listOutput).asListOfStringAnyMaps()

            // Mutable map to combine all fetched secrets into one JSON object
            val combinedSecrets = mutableMapOf<String, Any>()

            items.forEach { item ->
                val itemId = item["id"] as? String ?: return@forEach
                val itemTitle = item["title"] as? String ?: return@forEach

                // 2. Fetch each secret item's full details
                val itemOutput = runCommand(listOf("op", "item", "get", itemId, "--format", "json"))
                val itemData = JsonSlurper().parseText(itemOutput).asStringAnyMap()

                // 3. Convert fields from List to Map where label is the key (simplify structure)
                val rawFields = itemData["fields"].asListOfStringAnyMaps()
                val fieldsMap = mutableMapOf<String, Map<String, Any?>>()
                rawFields.forEachIndexed { index, field ->
                    val label = field["label"] as? String ?: return@forEachIndexed
                    // If label already exists, append index to make it unique
                    val uniqueLabel = if (fieldsMap.containsKey(label)) "${label}_$index" else label

                    fieldsMap[uniqueLabel] = mapOf(
                        "type" to field["type"],
                        "value" to field["value"]
                    )
                }

                // Replace original fields list with simplified map
                val simplifiedItemData = itemData.toMutableMap()
                simplifiedItemData["fields"] = fieldsMap

                combinedSecrets[itemTitle] = simplifiedItemData
            }

            // Ensure directory exists and write combined secrets to secrets.json with pretty formatting
            secretsFile.parentFile.mkdirs()
            secretsFile.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(combinedSecrets)))

            println("✅ Simplified secrets saved to ${secretsFile.path}")
        } else {
            println("ℹ️ secrets.json already exists - skipping fetch")
        }
    }

}
// workaround for now, we should configure the action https://github.com/1Password/install-cli-action when running tests on CI
// By default, fetchSecrets is disabled. Enable it by setting enableFetchSecrets=true in local.properties or gradle.properties
val enableFetchSecrets = project.getLocalProperty("enableFetchSecrets", "false").toBoolean()
if (enableFetchSecrets) {
    println("> fetchSecrets is ENABLED")
    // Make sure fetchSecrets runs automatically before building
    tasks.named("preBuild") {
        dependsOn("fetchSecrets")
    }
}
