import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import groovy.json.JsonSlurper
import java.security.MessageDigest

/**
 * Single source of truth for the Android application id. Google Sign-In (and the
 * google-services plugin) requires that app/google-services.json declares exactly
 * this package name; the verifyGoogleServicesConfig task below enforces it at
 * build time.
 */
val mingoApplicationId = "com.aistudio.mingochess.qxmrkb"

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = mingoApplicationId
    minSdk = 24
    targetSdk = 37
    versionCode = 1
    versionName = "1.0"

    // The bundled Stockfish executable is ARM64-only. Excluding other ABIs also
    // prevents native libraries from transitive Android dependencies from
    // adding unused ARMv7/x86/x86_64 payloads to the release package.
    ndk {
      abiFilters += "arm64-v8a"
    }

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  // The app ships English strings only; drop the translations bundled by libraries.
  androidResources {
    localeFilters += "en"
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all { it ->
        // Robolectric fetches android-all runtime jars from Maven Central at test
        // time; repo.maven.apache.org persistently rate-limits sandboxed CI with
        // HTTP 429. Point the fetcher at the Google Storage mirror of Maven Central.
        it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
        // Host JVM tests use a desktop Stockfish binary; the Android APK bundles libstockfish.so.
        val sfBinary = System.getenv("MINGO_STOCKFISH_BINARY") ?: "/usr/local/bin/stockfish"
        it.systemProperty("mingo.stockfish.binary", System.getProperty("mingo.stockfish.binary") ?: sfBinary)
        // Optional external NNUE path for host tests that use a NNUE_EMBEDDING_OFF build.
        // Mirrors the binary property handling above (system property, then env var) so
        // `gradlew test -Dmingo.stockfish.network=...` configures tests the same way as
        // the MINGO_STOCKFISH_NETWORK environment variable does.
        (System.getProperty("mingo.stockfish.network") ?: System.getenv("MINGO_STOCKFISH_NETWORK"))?.let { network ->
          it.systemProperty("mingo.stockfish.network", network)
        }
        // Optional qemu-aarch64 emulator for tests of the packaged Android ARM64 engine.
        System.getenv("QEMU_AARCH64")?.let { qemu ->
          it.systemProperty("mingo.qemu.aarch64", qemu)
        }
      }
    }
  }
  packaging {
    // Metadata that is not needed at runtime.
    resources {
      excludes += setOf(
        "META-INF/*.version",
        "META-INF/DEPENDENCIES",
        // AGP duplicates the same Apache-2.0 text once per AndroidX AAR
        // (6 identical copies measured); the NOTICE file carries attribution.
        "META-INF/LICENSE*",
        "META-INF/**/LICENSE*",
        "META-INF/NOTICE*",
        "META-INF/**/NOTICE*",
        "META-INF/AL2.0",
        "META-INF/LGPL2.1",
        "META-INF/CHANGES",
        "META-INF/README.md",
        "META-INF/INDEX.LIST",
        "META-INF/io.netty.versions.properties",
        "kotlin/**",
        "kotlin-tooling-metadata.json",
        "DebugProbesKt.bin",
        // .proto schema sources ship as Java resources inside the Firestore/gRPC
        // artifacts but are only needed to RE-generate the (already compiled) message
        // classes; gRPC/protobuf-lite work from generated code, never these files.
        // APK size audit: ~600 KB uncompressed across google/**.proto resources.
        "**/*.proto",
      )
    }
    // Extract native libraries so libstockfish.so is executable from nativeLibraryDir.
    jniLibs {
      useLegacyPackaging = true
    }
  }
  bundle {
    language { enableSplit = true }
    density { enableSplit = true }
    abi { enableSplit = true }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

// ---------------------------------------------------------------------------
// Native engine packaging verification
//
// The APK can only ship the exact Stockfish binary that the verified build
// produced. scripts/build_stockfish_android.sh records the binary's SHA-256 in
// third_party/stockfish/binary-manifest.properties after verifying a REAL UCI
// handshake on the ARM64 executable; the Gradle build refuses to package any
// other (stale, foreign or accidentally restored) binary.
// ---------------------------------------------------------------------------
tasks.register("verifyStockfishBinary") {
  // Captured at configuration time so the cached task state only holds plain
  // java.io.File references (configuration-cache friendly).
  val stockfishManifest: File = rootProject.file("third_party/stockfish/binary-manifest.properties")
  val stockfishBinary: File = project.file("src/main/jniLibs/arm64-v8a/libstockfish.so")
  inputs.file(stockfishManifest).optional()
  inputs.file(stockfishBinary).optional()
  doLast {
    if (!stockfishManifest.isFile) {
      throw GradleException(
        "third_party/stockfish/binary-manifest.properties is missing. Run " +
          "scripts/build_stockfish_android.sh to build and record the verified Stockfish binary " +
          "before assembling the app."
      )
    }
    val props = stockfishManifest.readLines()
    val expectedSha = props.firstOrNull { it.startsWith("sha256=") }?.removePrefix("sha256=")?.trim()
    val expectedSize = props.firstOrNull { it.startsWith("size=") }?.removePrefix("size=")?.trim()?.toLongOrNull()
    if (expectedSha.isNullOrEmpty() || expectedSize == null || expectedSize <= 0L) {
      throw GradleException("binary-manifest.properties is malformed; re-run scripts/build_stockfish_android.sh.")
    }
    if (!stockfishBinary.isFile || stockfishBinary.length() <= 0L) {
      throw GradleException(
        "app/src/main/jniLibs/arm64-v8a/libstockfish.so is missing. The Android app cannot ship " +
          "without its native engine; run scripts/build_stockfish_android.sh."
      )
    }
    val actualSize = stockfishBinary.length()
    if (actualSize != expectedSize) {
      throw GradleException(
        "The packaged libstockfish.so size ($actualSize bytes) does not match the verified build " +
          "($expectedSize bytes). Run scripts/build_stockfish_android.sh to restore the verified engine."
      )
    }
    val actualSha = MessageDigest.getInstance("SHA-256")
      .digest(stockfishBinary.readBytes())
      .joinToString("") { "%02x".format(it) }
    if (actualSha != expectedSha) {
      throw GradleException(
        "The packaged libstockfish.so does not match the verified build recorded in " +
          "third_party/stockfish/binary-manifest.properties.\n" +
          "  expected sha256=$expectedSha\n" +
          "  actual   sha256=$actualSha\n" +
          "The APK would ship an unverified engine. Restore it with " +
          "scripts/build_stockfish_android.sh (do not copy foreign binaries into jniLibs)."
      )
    }
    println("Stockfish binary verified: sha256=$actualSha ($actualSize bytes).")
  }
}

// ---------------------------------------------------------------------------
// Google Sign-In configuration verification
//
// The google-services Gradle plugin turns app/google-services.json into generated
// resources (notably R.string.default_web_client_id, the Web OAuth client used as
// Credential Manager's server client id). Because AuthRepository references that
// resource directly, a broken or missing configuration must fail the build early
// instead of shipping a runtime "Google Sign-In configuration is incomplete" error.
// ---------------------------------------------------------------------------
tasks.register("verifyGoogleServicesConfig") {
  val googleServicesJson: File = project.file("google-services.json")
  val expectedPackageName: String = mingoApplicationId
  // No inputs.file(...) declaration: Gradle input validation would fail the build when
  // the file is absent before the intended passthrough warning below could run. The
  // task always executes anyway (see upToDateWhen) and re-reads the file each time.
  outputs.upToDateWhen { false }
  doLast {
    fun Any?.isWebClientType(): Boolean = when (this) {
      is Number -> toInt() == 3
      is String -> toIntOrNull() == 3
      else -> false
    }
    if (!googleServicesJson.isFile) {
      // AI Studio builds pass through without the file (googleServices.missing
      // passthrough); warn loudly so the breakage is diagnosed at build time -
      // compilation of AuthRepository will fail next with an unresolved reference.
      logger.warn(
        "\n================================================================================\n" +
          "WARNING: app/google-services.json is missing.\n" +
          "Google Sign-In CANNOT work: the google-services plugin will not generate\n" +
          "R.string.default_web_client_id, so Google Sign-In will not compile/run.\n" +
          "Download the file from Firebase Console > Project settings > Your apps >\n" +
          "google-services.json and place it at app/google-services.json.\n" +
          "================================================================================\n"
      )
      return@doLast
    }
    val parsed = try {
      @Suppress("UNCHECKED_CAST")
      JsonSlurper().parse(googleServicesJson) as Map<String, Any>
    } catch (e: Exception) {
      throw GradleException(
        "app/google-services.json is not valid JSON (${e.message}). Re-download it " +
          "from the Firebase console; Google Sign-In depends on the resources it generates."
      )
    }
    @Suppress("UNCHECKED_CAST")
    val clients = parsed["client"] as? List<Map<String, Any>> ?: emptyList()
    val matchingClients = clients.mapNotNull { client ->
      val info = client["client_info"] as? Map<String, Any> ?: return@mapNotNull null
      val androidInfo = info["android_client_info"] as? Map<String, Any> ?: return@mapNotNull null
      if ((androidInfo["package_name"] as? String) == expectedPackageName) client else null
    }
    if (matchingClients.isEmpty()) {
      throw GradleException(
        "app/google-services.json declares no Android client for application id " +
          "$expectedPackageName. The google-services plugin would generate no resources " +
          "for this app and Google Sign-In will not work. Re-download the config for this " +
          "exact application id from the Firebase console."
      )
    }
    val hasWebOauthClient = matchingClients.any { client ->
      (client["oauth_client"] as? List<Map<String, Any>>)
        ?.any { it["client_type"].isWebClientType() } == true
    }
    if (!hasWebOauthClient) {
      throw GradleException(
        "app/google-services.json has no oauth_client with client_type 3 (Web client) " +
          "for $expectedPackageName, so R.string.default_web_client_id cannot be " +
          "generated and Google Sign-In will not work. Open Firebase Console > " +
          "Authentication > Sign-in method, enable Google, then re-download the config file."
      )
    }
    println("Google Services configuration verified for $expectedPackageName (Web OAuth client present).")
  }
}
tasks.named("preBuild") { dependsOn("verifyStockfishBinary", "verifyGoogleServicesConfig") }

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  debugImplementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.work.runtime.ktx)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.androidx.work.testing)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}
