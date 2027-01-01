import java.util.Properties
import java.nio.file.Files
import java.security.MessageDigest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import groovy.json.JsonOutput
import groovy.json.JsonSlurper

// Gson's reflective wire DTOs must survive the actual release optimizer, not just JVM tests.
val replayWireFields = mapOf(
    "ReplaySummary" to "distanceM activeMs elapsedMs movingMs elevationGainM",
    "ReplayObservation" to "sequence atMs segment position altitudeM usable geometryBreakBefore",
    "ReplayEdge" to "fromSequence toSequence distanceM",
    "ReplayInterval" to "startMs endMs kind",
    "ReplayEvidence" to "protocolVersion sourceId generation sport metricsVersion durationMs privacy savedSummary observations edges intervals",
)

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.kapt")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose") // Kotlin 2.x Compose compiler plugin
}
apply(plugin = "io.objectbox")

// Inspect actual declared DEX fields: R8 omits unchanged fields from mapping.txt.
fun verifyReplayDexWire(dexFiles: List<ByteArray>, requiredFields: Map<String, String>) {
    require(dexFiles.isNotEmpty()) { "Release archive contains no DEX files" }
    val declared = mutableMapOf<String, Set<String>>()
    dexFiles.forEach { bytes ->
        require(bytes.size >= 112 && String(bytes, 0, 4, Charsets.US_ASCII) == "dex\n") { "Unsupported release DEX" }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun range(offset: Int, size: Int) {
            require(offset >= 0 && size >= 0 && offset.toLong() + size <= bytes.size) { "Truncated or invalid release DEX" }
        }
        fun number(offset: Int): Int { range(offset, 4); return buffer.getInt(offset) }
        fun unsignedShort(offset: Int): Int { range(offset, 2); return buffer.getShort(offset).toInt() and 65535 }
        fun table(header: Int, width: Int): Pair<Int, Int> {
            val count = number(header)
            val offset = number(header + 4)
            require(count >= 0 && count.toLong() * width <= bytes.size) { "Invalid release DEX table" }
            range(offset, count * width)
            return count to offset
        }
        require(number(32) == bytes.size && number(40) == 0x12345678) { "Unsupported release DEX header" }
        val (stringCount, stringOffset) = table(56, 4)
        val (typeCount, typeOffset) = table(64, 4)
        val (fieldCount, fieldOffset) = table(80, 8)
        val (classCount, classOffset) = table(96, 32)
        fun uleb(cursor: IntArray): Int {
            var value = 0
            for (shift in 0..28 step 7) {
                range(cursor[0], 1)
                val part = bytes[cursor[0]++].toInt() and 255
                require(shift < 28 || part < 8) { "Invalid release DEX integer" }
                value = value or ((part and 127) shl shift)
                if (part and 128 == 0) return value
            }
            error("Invalid release DEX integer")
        }
        val strings = mutableMapOf<Int, String>()
        fun string(index: Int): String {
            require(index in 0 until stringCount) { "Invalid release DEX string index" }
            return strings.getOrPut(index) {
                val cursor = intArrayOf(number(stringOffset + index * 4))
                uleb(cursor) // UTF-16 length; protocol identifiers below are ASCII.
                val start = cursor[0]
                while (true) {
                    range(cursor[0], 1)
                    if (bytes[cursor[0]].toInt() == 0) break
                    cursor[0]++
                }
                String(bytes, start, cursor[0] - start, Charsets.UTF_8)
            }
        }
        fun type(index: Int): String {
            require(index in 0 until typeCount) { "Invalid release DEX type index" }
            return string(number(typeOffset + index * 4))
        }
        val prefix = "Lcom/ironlog/app/ui/screens/cardio/replay/"
        repeat(classCount) { index ->
            val offset = classOffset + index * 32
            val descriptor = type(number(offset))
            val short = descriptor.removePrefix(prefix).removeSuffix(";")
            if (descriptor.startsWith(prefix) && short in requiredFields) {
                require(short !in declared) { "Duplicate release replay DTO: $short" }
                val cursor = intArrayOf(number(offset + 24))
                require(cursor[0] > 0) { "Release replay DTO has no fields: $short" }
                val staticCount = uleb(cursor)
                val instanceCount = uleb(cursor)
                uleb(cursor); uleb(cursor) // method counts
                val names = mutableSetOf<String>()
                for (count in listOf(staticCount, instanceCount)) {
                    require(count <= fieldCount) { "Invalid release DEX field count" }
                    var fieldIndex = 0
                    repeat(count) {
                        val delta = uleb(cursor)
                        require(delta < fieldCount && fieldIndex.toLong() + delta < fieldCount) { "Invalid release DEX field index" }
                        fieldIndex += delta
                        uleb(cursor) // access flags
                        val dexFieldOffset = fieldOffset + fieldIndex * 8
                        require(type(unsignedShort(dexFieldOffset)) == descriptor) { "Invalid release DEX field owner" }
                        names += string(number(dexFieldOffset + 4))
                    }
                }
                declared[short] = names
            }
        }
    }
    requiredFields.forEach { (type, fields) ->
        fields.split(' ').forEach { field ->
            require(field in declared[type].orEmpty()) { "Release replay JSON field removed or renamed: $type.$field" }
        }
    }
}

fun replayArchiveDex(archive: File, bundle: Boolean): List<ByteArray> = ZipFile(archive).use { zip ->
    val pattern = if (bundle) Regex("base/dex/classes[0-9]*\\.dex") else Regex("classes[0-9]*\\.dex")
    zip.entries().asSequence().filter { it.name.matches(pattern) }.map { entry ->
        zip.getInputStream(entry).use { it.readBytes() }
    }.toList()
}

val verifyReplayReleaseWire by tasks.registering {
    dependsOn("packageRelease")
    val apk = layout.buildDirectory.file("outputs/apk/release/app-release.apk")
    inputs.file(apk)
    doLast {
        verifyReplayDexWire(replayArchiveDex(apk.get().asFile, bundle = false), replayWireFields)
        logger.lifecycle("Verified all replay protocol DTO fields in the signed release APK DEX")
    }
}

val verifyReplayReleaseBundleWire by tasks.registering {
    // Depend on the signed artifact producer, never bundleRelease (which depends on this guard).
    dependsOn("signReleaseBundle")
    val aab = layout.buildDirectory.file("outputs/bundle/release/app-release.aab")
    inputs.file(aab)
    doLast {
        verifyReplayDexWire(replayArchiveDex(aab.get().asFile, bundle = true), replayWireFields)
        logger.lifecycle("Verified all replay protocol DTO fields in the signed release AAB DEX")
    }
}

// Validate a preserved APK/AAB without rebuilding or overwriting it.
val verifyReplayArchiveWire by tasks.registering {
    val archivePath = providers.gradleProperty("IRONLOG_REPLAY_ARCHIVE")
    inputs.property("archivePath", archivePath.orElse(""))
    doLast {
        val archive = file(archivePath.orNull ?: error("Set -PIRONLOG_REPLAY_ARCHIVE to an APK or AAB"))
        require(archive.extension.lowercase() in setOf("apk", "aab")) { "Expected an APK or AAB archive" }
        verifyReplayDexWire(replayArchiveDex(archive, bundle = archive.extension.equals("aab", ignoreCase = true)), replayWireFields)
        logger.lifecycle("Verified all replay protocol DTO fields in ${archive.name}")
    }
}

tasks.matching { it.name == "assembleRelease" }.configureEach { dependsOn(verifyReplayReleaseWire) }
tasks.matching { it.name == "bundleRelease" }.configureEach { dependsOn(verifyReplayReleaseBundleWire) }

// Ordinary Android builds verify their checked-in player without Node or a sibling checkout.
val verifyReplayAssets by tasks.registering {
    val root = layout.projectDirectory.dir("src/main/assets/replay")
    inputs.dir(root)
    doLast {
        val directory = root.asFile.canonicalFile
        val manifestFile = directory.resolve("manifest.json")
        require(manifestFile.isFile) { "Missing bundled replay player; run Web sync:replay" }
        val manifest = JsonSlurper().parse(manifestFile) as Map<*, *>
        require(manifest["protocolVersion"] == 1 && manifest.keys == setOf("protocolVersion", "sourceDigest", "files")) { "Unsupported replay manifest" }
        require((manifest["sourceDigest"] as? String)?.matches(Regex("[a-f0-9]{64}")) == true) { "Invalid replay source digest" }
        val files = manifest["files"] as? Map<*, *> ?: error("Invalid replay file inventory")
        require(files.size in 1..2000 && "replay.html" in files && "LICENSE-maplibre.txt" in files)
        files.forEach { (key, value) ->
            val name = key as? String ?: error("Invalid replay path")
            require(!name.contains('\\') && !name.contains(':') && name.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "Unsafe replay path" }
            val path = directory.resolve(name)
            require(path.isFile && path.canonicalFile.toPath().startsWith(directory.toPath()) && !Files.isSymbolicLink(path.toPath())) { "Missing or unsafe replay asset: $name" }
            val actual = MessageDigest.getInstance("SHA-256").digest(path.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
            require(actual == value) { "Stale or tampered replay asset: $name" }
        }
        val actualFiles = directory.walkTopDown().filter { it.isFile }.map { it.relativeTo(directory).invariantSeparatorsPath }.toSet()
        require(actualFiles == files.keys + "manifest.json") { "Unlisted replay assets" }
    }
}
tasks.named("preBuild").configure { dependsOn(verifyReplayAssets) }

// Pin Kotlin/serialization artifacts to 2.1.0 (Kotlin 2.x baseline).
configurations.all {
    resolutionStrategy.force(
        "org.jetbrains.kotlin:kotlin-stdlib:2.1.0",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.1.0",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.1.0",
        "org.jetbrains.kotlin:kotlin-stdlib-common:2.1.0",
        "org.jetbrains.kotlinx:kotlinx-serialization-core:1.7.3",
        "org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3"
    )
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) load(f.inputStream())
}

// Release versions must be an explicit invocation decision; local defaults are for debug only.
val releaseVersionCode = providers.gradleProperty("IRONLOG_VERSION_CODE").orNull
val releaseVersionName = providers.gradleProperty("IRONLOG_VERSION_NAME").orNull
val androidMaxVersionCode = 2_100_000_000
// The completed graph also covers aggregate tasks and Android Studio's package/sign entry points.
gradle.taskGraph.whenReady {
    val releaseArtifacts = setOf("assembleRelease", "bundleRelease", "packageRelease", "packageReleaseBundle", "signReleaseBundle", "installRelease")
    if (allTasks.any { it.project == project && it.name in releaseArtifacts }) {
        require(releaseVersionCode?.toIntOrNull()?.let { it in 1..androidMaxVersionCode } == true) {
            "Release requires explicit -PIRONLOG_VERSION_CODE in 1..$androidMaxVersionCode"
        }
        require(!releaseVersionName.isNullOrBlank()) {
            "Release requires explicit nonblank -PIRONLOG_VERSION_NAME"
        }
    }
}

android {
    namespace = "com.ironlog.app"
    compileSdk = 36

    // Keep the historical illustration in the checkout for provenance only.
    androidResources { ignoreAssetsPatterns += "body_map_paths.json" }

    defaultConfig {
        applicationId = "com.ironlogpro.app"
        minSdk = 26
        targetSdk = 36
        versionCode = releaseVersionCode?.toIntOrNull()?.takeIf { it in 1..androidMaxVersionCode }
            ?: localProps.getProperty("version.code", "9").toInt()
        versionName = releaseVersionName?.takeIf { it.isNotBlank() }
            ?: localProps.getProperty("version.name", "0.1.0-pre-alpha.8")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "CARDIO_MAP_LIGHT_STYLE", "\"https://tiles.openfreemap.org/styles/liberty\"")
        buildConfigField("String", "CARDIO_MAP_DARK_STYLE", "\"https://tiles.openfreemap.org/styles/dark\"")
    }

    buildFeatures { compose = true; buildConfig = true }
    // composeOptions.kotlinCompilerExtensionVersion is no longer needed with the
    // org.jetbrains.kotlin.plugin.compose plugin (Kotlin 2.x). The compiler is
    // bundled with the plugin and automatically matches the Kotlin version.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    signingConfigs {
        create("release") {
            storeFile = file("ironlog-release.jks")
            storePassword = localProps.getProperty("signing.storePassword", "")
            keyAlias = "Ironlog"
            keyPassword = localProps.getProperty("signing.keyPassword", "")
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-qa"
            resValue("string", "app_name", "IronLog QA")
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }

    sourceSets.getByName("debug").assets.srcDir(layout.buildDirectory.dir("generated/ironlogQaAssets"))
    // Shared search fixture, snapshot and golden file for on-device parity and the AppSearch benchmark.
    sourceSets.getByName("androidTest").assets.srcDir(rootProject.layout.projectDirectory.dir("docs/search"))

}

val generateIronLogQaFixture by tasks.registering {
    val outputDir = layout.buildDirectory.dir("generated/ironlogQaAssets")
    val fixturePath = localProps.getProperty("ironlog.debugFixturePath")?.trim().orEmpty()
    inputs.property("fixturePath", fixturePath)
    if (fixturePath.isNotBlank()) inputs.file(file(fixturePath))
    outputs.dir(outputDir)
    doLast {
        val destination = outputDir.get().file("ironlog_qa_fixture.json").asFile
        destination.delete()
        val configured = localProps.getProperty("ironlog.debugFixturePath")?.trim().orEmpty()
        if (configured.isBlank()) return@doLast
        val source = file(configured)
        require(source.isFile) { "Configured IronLog QA fixture does not exist: $configured" }

        @Suppress("UNCHECKED_CAST")
        val root = JsonSlurper().parse(source) as MutableMap<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val data = root["data"] as? MutableMap<String, Any?>
            ?: error("Configured IronLog QA fixture has no data object")
        fun rows(key: String): List<Map<*, *>> =
            (data[key] as? List<*>)?.filterIsInstance<Map<*, *>>() ?: emptyList()
        fun id(row: Map<*, *>, key: String = "id") = row[key]?.toString().orEmpty()

        val exercises = rows("exercises")
        val exerciseIds = exercises.map { id(it) }.filter(String::isNotBlank).toSet()
        val plans = rows("plans")
        val planIds = plans.map { id(it) }.toSet()
        val planDays = rows("plan_days").filter { id(it, "plan_id") in planIds }
        val dayIds = planDays.map { id(it) }.toSet()
        val planExercises = rows("plan_exercises").filter {
            id(it, "plan_day_id") in dayIds && id(it, "exercise_id") in exerciseIds
        }
        val workouts = rows("workouts").filter { it["status"]?.toString() == "completed" }
        val workoutIds = workouts.map { id(it) }.toSet()
        val workoutExercises = rows("workout_exercises").filter {
            id(it, "workout_id") in workoutIds && id(it, "exercise_id") in exerciseIds
        }
        val workoutExerciseIds = workoutExercises.map { id(it) }.toSet()
        val workoutSets = rows("workout_sets").filter { id(it, "workout_exercise_id") in workoutExerciseIds }

        val now = System.currentTimeMillis()
        val safeSettings = listOf(
            mutableMapOf<String, Any?>("id" to "exercise_seed_complete", "key" to "exercise_seed_complete", "value" to "true", "value_type" to "boolean", "updated_at" to now),
            mutableMapOf<String, Any?>("id" to "onboarding_complete", "key" to "onboarding_complete", "value" to "true", "value_type" to "boolean", "updated_at" to now),
            mutableMapOf<String, Any?>(
                "id" to "ironlog_settings", "key" to "ironlog_settings", "value_type" to "json", "updated_at" to now,
                "value" to JsonOutput.toJson(mapOf(
                    "theme" to "dark", "weightUnit" to "kg", "hapticFeedback" to true,
                    "effortTracking" to "off", "defaultRestSeconds" to 90,
                    "defaultRestHeavySeconds" to 180, "barWeightKg" to 20,
                    "weeklyGoalDays" to 4, "goalMode" to "hypertrophy",
                    "progressionStyle" to "balanced", "userName" to "QA Athlete",
                    "performanceMode" to "balanced", "intelligenceMode" to "built_in",
                )),
            ),
        )
        val safeCalibration = listOf(mutableMapOf<String, Any?>(
            "offline_user_id" to "local", "training_age_months" to 6,
            "historical_training_days_per_week" to 3, "first_verified_session_at" to 0,
            "weight_unit" to "kg", "bodyweight_kg" to 70, "goal_mode" to "hypertrophy",
            "weekly_goal_days" to 4, "imported_history" to false, "confidence" to 0.5,
            "updated_at" to now, "has_past_training" to true, "has_gym_access" to true,
            "baseline_pushups" to 0, "baseline_pullups" to 0, "baseline_bench_kg" to 0,
            "baseline_lat_pulldown_kg" to 0, "baseline_mile_run_seconds" to 0,
        ))

        data["exercises"] = exercises
        data["exercise_muscles"] = rows("exercise_muscles").filter { id(it, "exercise_id") in exerciseIds }
        data["plans"] = plans
        data["plan_days"] = planDays
        data["plan_exercises"] = planExercises
        data["workouts"] = workouts
        data["workout_exercises"] = workoutExercises
        data["workout_sets"] = workoutSets
        data["body_measurements"] = emptyList<Any>()
        data["progress_photos"] = emptyList<Any>()
        data["app_settings"] = safeSettings
        data["athlete_calibrations"] = safeCalibration
        data["gamification_profiles"] = emptyList<Any>()
        data["iron_ledger_events"] = emptyList<Any>()
        destination.parentFile.mkdirs()
        destination.writeText(JsonOutput.toJson(root), Charsets.UTF_8)
    }
}

tasks.matching { it.name == "mergeDebugAssets" }.configureEach { dependsOn(generateIronLogQaFixture) }
tasks.matching {
    it.name == "lintAnalyzeDebug" ||
        it.name == "generateDebugLintReportModel" ||
        it.name == "generateDebugAndroidTestLintModel" ||
        it.name == "generateDebugUnitTestLintModel"
}.configureEach { dependsOn(generateIronLogQaFixture) }

dependencies {
    // OpenGL supports the existing API 26 baseline and emulator software rendering.
    implementation("org.maplibre.gl:android-sdk-opengl:13.9.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.1")
    implementation("androidx.lifecycle:lifecycle-process:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.navigation:navigation-compose:2.8.9")
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.google.code.gson:gson:2.15.0")
    // Offline QR generation/scanning; existing PlanQrCodec remains the payload authority.
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    // Ktor Client — coroutine-native HTTP, replaces raw OkHttp in CloudAiEngine
    val ktorVersion = "3.1.3"
    implementation("io.ktor:ktor-client-android:$ktorVersion")
    implementation("io.ktor:ktor-client-content-negotiation:$ktorVersion")
    implementation("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")
    implementation("io.objectbox:objectbox-kotlin:5.4.2")
    kapt("io.objectbox:objectbox-processor:5.4.2")
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    // Haze — hardware blur for tab bar frosted glass
    // 1.6.8 fixes the startup pre-draw invalidation loop (upstream #725).
    implementation("dev.chrisbanes.haze:haze:1.6.8")

    // V1 premium UI
    implementation("sh.calvin.reorderable:reorderable:3.1.0")
    implementation("com.valentinilk.shimmer:compose-shimmer:1.3.1")
    implementation("io.github.vinceglb:confettikit-android:0.4.0")

    // Gemini Nano on-device inference via Android AICore
    implementation("com.google.ai.edge.aicore:aicore:0.0.1-exp02")

    // API key encryption — EncryptedSharedPreferences backed by Android Keystore
    implementation("androidx.security:security-crypto:1.1.0")

    // Health Connect (replaces deprecated Google Fit)
    implementation("androidx.health.connect:connect-client:1.1.0")

    // Jetpack Glance — Compose-based app widgets
    implementation("androidx.glance:glance-appwidget:1.2.0")

    // Vico — Compose chart library (replaces hand-drawn Canvas charts)
    implementation("com.patrykandpatrick.vico:compose-m3:2.1.2")

    // Coil 3 — async image loading, memory-safe (replaces BitmapFactory boilerplate)
    implementation("io.coil-kt.coil3:coil-compose:3.2.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("io.coil-kt.coil3:coil-android:3.2.0") // required for content:// Uri decoding on Android

    implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.6.2")
    implementation("com.jakewharton.timber:timber:5.0.1")
    // Exercise search typo scoring: restricted Damerau-Levenshtein with an early-exit threshold (Apache-2.0).
    implementation("org.apache.commons:commons-text:1.15.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.json:json:20261213")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.webkit:webkit:1.18.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.06.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    // Evidence only: measures AppSearch (Android 12+ system index) against IronLog's in-memory retrieval.
    androidTestImplementation("androidx.appsearch:appsearch:1.1.0")
    androidTestImplementation("androidx.appsearch:appsearch-platform-storage:1.1.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Later / optional — uncomment when needed
    // implementation("app.rive:rive-android:9.7.2")
}

// Explicit host-only scale experiment; ordinary test/release runs keep their normal heap.
tasks.withType<Test>().configureEach {
    if (System.getenv("IRONLOG_BACKUP_SCALE") == "1") maxHeapSize = "3g"
}
