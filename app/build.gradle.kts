import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.InstrumentationScope
import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import org.gradle.api.artifacts.transform.CacheableTransform
import org.gradle.api.artifacts.transform.InputArtifact
import org.gradle.api.artifacts.transform.TransformAction
import org.gradle.api.artifacts.transform.TransformOutputs
import org.gradle.api.artifacts.transform.TransformParameters
import org.gradle.api.artifacts.type.ArtifactTypeDefinition
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import java.io.FileInputStream
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
  alias(libs.plugins.firebase.crashlytics)
}

abstract class AndroidAutoProviderGuardFactory :
  AsmClassVisitorFactory<InstrumentationParameters.None> {

  override fun createClassVisitor(
    classContext: ClassContext,
    nextClassVisitor: ClassVisitor,
  ): ClassVisitor {
    return object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
      override fun visitMethod(
        access: Int,
        name: String?,
        descriptor: String?,
        signature: String?,
        exceptions: Array<out String>?,
      ): MethodVisitor {
        val mv = super.visitMethod(access, name, descriptor, signature, exceptions)
        if (name == "queryConnectionState" && descriptor == "()Z") {
          return object : MethodVisitor(Opcodes.ASM9, mv) {
            override fun visitCode() {
              super.visitCode()
              // Guard Media3's AndroidAutoConnectionStateObserver against missing
              // androidx.car.app.connection provider on devices/emulators without Android Auto.
              val continueLabel = Label()
              mv.visitVarInsn(Opcodes.ALOAD, 0)
              mv.visitFieldInsn(
                Opcodes.GETFIELD,
                "androidx/media3/session/AndroidAutoConnectionStateObserver",
                "context",
                "Landroid/content/Context;",
              )
              mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "android/content/Context",
                "getPackageManager",
                "()Landroid/content/pm/PackageManager;",
                false,
              )
              mv.visitLdcInsn("androidx.car.app.connection")
              mv.visitInsn(Opcodes.ICONST_0)
              mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "android/content/pm/PackageManager",
                "resolveContentProvider",
                "(Ljava/lang/String;I)Landroid/content/pm/ProviderInfo;",
                false,
              )
              mv.visitJumpInsn(Opcodes.IFNONNULL, continueLabel)
              mv.visitInsn(Opcodes.ICONST_0)
              mv.visitInsn(Opcodes.IRETURN)
              mv.visitLabel(continueLabel)
            }
          }
        }
        return mv
      }
    }
  }

  override fun isInstrumentable(classData: ClassData): Boolean {
    return classData.className == "androidx.media3.session.AndroidAutoConnectionStateObserver"
  }
}

// NewPipeExtractor ships its own Utils class, which clashes with the patched copy in
// src/main/java (that copy keeps URL encoding working below API 33). Strip the library's one.
@CacheableTransform
abstract class StripNewPipeUtils : TransformAction<TransformParameters.None> {
  @get:PathSensitive(PathSensitivity.NAME_ONLY)
  @get:InputArtifact
  abstract val inputArtifact: Provider<FileSystemLocation>

  override fun transform(outputs: TransformOutputs) {
    val input = inputArtifact.get().asFile
    if (!input.isFile) {
      if (input.isDirectory) {
        outputs.dir(input)
      }
      return
    }
    val duplicate = Regex("org/schabi/newpipe/extractor/utils/Utils(\\$.*)?\\.class")
    ZipFile(input).use { jar ->
      val entries = jar.entries().toList()
      if (entries.none { duplicate.matches(it.name) }) {
        outputs.file(input)
        return
      }
      ZipOutputStream(outputs.file("stripped-${input.name}").outputStream()).use { out ->
        entries.filterNot { duplicate.matches(it.name) }.forEach { entry ->
          out.putNextEntry(ZipEntry(entry.name))
          if (!entry.isDirectory) {
            jar.getInputStream(entry).use { it.copyTo(out) }
          }
          out.closeEntry()
        }
      }
    }
  }
}

val newPipeStripped = Attribute.of("newPipeStripped", Boolean::class.javaObjectType)

dependencies {
  attributesSchema { attribute(newPipeStripped) }
  artifactTypes.maybeCreate(ArtifactTypeDefinition.JAR_TYPE).attributes.attribute(newPipeStripped, false)
  registerTransform(StripNewPipeUtils::class.java) {
    from.attribute(newPipeStripped, false).attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, ArtifactTypeDefinition.JAR_TYPE)
    to.attribute(newPipeStripped, true).attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, ArtifactTypeDefinition.JAR_TYPE)
  }
}

configurations.configureEach {
  if (isCanBeResolved && name.endsWith("Classpath")) {
    attributes.attribute(newPipeStripped, true)
  }
}

android {
  namespace = "com.music.comet"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    val ciBuildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
    applicationId = "com.music.comet"
    minSdk = 26
    targetSdk = 36
    versionCode = 43 + ciBuildNumber
    versionName = "1.10.1"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    buildConfigField("String", "ADDON_AUTH_URL", "\"\"")
    buildConfigField("String", "LASTFM_API_KEY", "\"\"")
    buildConfigField("String", "LASTFM_SECRET", "\"\"")
    buildConfigField("String", "LISTEN_TOGETHER_SERVER", "\"https://bitchord-listen-together.onrender.com\"")
    buildConfigField("String", "UPDATE_APK_PREFIX", "\"Comet-\"")
    buildConfigField("int", "CI_BUILD_NUMBER", "$ciBuildNumber")
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePropsFile = rootProject.file("keystore.properties")
      if (keystorePropsFile.exists()) {
        val props = Properties()
        props.load(FileInputStream(keystorePropsFile))
        storeFile = file(rootProject.file(props.getProperty("storeFile", "my-upload-key.jks")))
        storePassword = props.getProperty("storePassword")
        keyAlias = props.getProperty("keyAlias", "upload")
        keyPassword = props.getProperty("keyPassword")
      } else {
        val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
        storeFile = file(keystorePath)
        storePassword = System.getenv("STORE_PASSWORD")
        keyAlias = System.getenv("KEY_ALIAS") ?: "upload"
        keyPassword = System.getenv("KEY_PASSWORD")
      }
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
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
  packaging {
    resources {
      excludes += setOf(
        "META-INF/DEPENDENCIES",
        "META-INF/LICENSE",
        "META-INF/LICENSE.txt",
        "META-INF/LICENSE.md",
        "META-INF/LICENSE-notice.md",
        "META-INF/NOTICE",
        "META-INF/NOTICE.txt",
        "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
        "META-INF/INDEX.LIST",
        "META-INF/*.kotlin_module",
      )
    }
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

androidComponents {
  onVariants { variant ->
    variant.instrumentation.transformClassesWith(
      AndroidAutoProviderGuardFactory::class.java,
      InstrumentationScope.ALL,
    ) {}
    variant.instrumentation.setAsmFramesComputationMode(
      FramesComputationMode.COMPUTE_FRAMES_FOR_INSTRUMENTED_METHODS
    )
  }
}

configurations.all {
  exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
  exclude(group = "org.bouncycastle", module = "bcpkix-jdk15to18")
  exclude(group = "org.bouncycastle", module = "bcutil-jdk15to18")
}

// sfsymbols-android and innertubex-android declare minCompileSdk=37 in AAR metadata while SDK 36.1 is installed.
tasks.configureEach {
  if (name.startsWith("check") && name.endsWith("AarMetadata")) {
    enabled = false
  }
}

// Configure the Secrets Gradle Plugin
secrets {
  propertiesFileName = ".env"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

dependencies {
  val composeVersion = "1.10.0"
  val media3Version = "1.11.0"
  val ktorVersion = "3.5.2"
  val coil3Version = "3.0.4"
  val hazeVersion = "1.3.1"

  implementation(platform(libs.firebase.bom))

  // Compose & UI
  implementation("androidx.compose.ui:ui:$composeVersion")
  implementation("androidx.compose.ui:ui-graphics:$composeVersion")
  implementation("androidx.compose.ui:ui-tooling-preview:$composeVersion")
  implementation("androidx.compose.foundation:foundation:$composeVersion")
  implementation("androidx.compose.animation:animation:$composeVersion")
  implementation("androidx.compose.runtime:runtime:$composeVersion")
  implementation("androidx.compose.material3:material3:1.4.0")
  implementation("androidx.compose.material:material:1.10.0")
  implementation("androidx.compose.material:material-icons-core:1.7.6")
  implementation("androidx.compose.material:material-icons-extended:1.7.6")
  implementation(libs.androidx.activity.compose)
  implementation("androidx.appcompat:appcompat:1.7.0")
  implementation(libs.androidx.core.ktx)
  implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
  implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
  implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
  implementation("androidx.lifecycle:lifecycle-process:2.9.4")
  implementation("androidx.lifecycle:lifecycle-service:2.9.4")
  implementation("androidx.navigation:navigation-compose:2.8.5")
  implementation("androidx.palette:palette-ktx:1.0.0")
  implementation("androidx.security:security-crypto:1.1.0-alpha06")
  implementation("androidx.datastore:datastore-preferences:1.1.7")
  implementation("androidx.documentfile:documentfile:1.0.0")
  implementation("androidx.work:work-runtime-ktx:2.10.1")
  implementation("androidx.biometric:biometric:1.1.0")

  // Media3 (1.11.0 required by PrecisionAudioSink / BitPerfectAudioSink AudioSinkConfig)
  implementation("androidx.media3:media3-exoplayer:$media3Version")
  implementation("androidx.media3:media3-exoplayer-hls:$media3Version")
  implementation("androidx.media3:media3-exoplayer-dash:$media3Version")
  implementation("androidx.media3:media3-session:$media3Version")
  implementation("androidx.media3:media3-datasource:$media3Version")
  implementation("androidx.media3:media3-datasource-okhttp:$media3Version")
  implementation("androidx.media3:media3-database:$media3Version")
  implementation("androidx.media3:media3-common:$media3Version")
  implementation("androidx.media3:media3-extractor:$media3Version")
  implementation("androidx.media3:media3-effect:$media3Version")
  implementation("androidx.media3:media3-transformer:$media3Version")
  implementation("androidx.media:media:1.7.0")
  implementation("androidx.mediarouter:mediarouter:1.8.1")

  // Firebase Auth, Firestore, App Check & Google Sign-In via Credential Manager
  implementation(libs.firebase.firestore)
  implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.firebase.appcheck.debug)
  implementation("com.google.firebase:firebase-crashlytics")     
  implementation("com.google.firebase:firebase-crashlytics-ndk")

  // Google Play Services (Drive Auth, Cast, Wear OS)
  implementation("com.google.android.gms:play-services-auth:21.3.0")
  implementation("com.google.android.gms:play-services-cast-framework:22.0.0")
  implementation("com.google.android.gms:play-services-wearable:19.0.0")
  implementation("androidx.wear:wear-remote-interactions:1.1.0")

  // Coroutines & Serialization
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.11.0")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
  implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")

  // Networking (Ktor + OkHttp)
  implementation("com.squareup.okhttp3:okhttp:5.3.2")
  implementation("com.squareup.okhttp3:logging-interceptor:5.3.2")
  implementation("io.ktor:ktor-client-core:$ktorVersion")
  implementation("io.ktor:ktor-client-okhttp:$ktorVersion")
  implementation("io.ktor:ktor-client-content-negotiation:$ktorVersion")
  implementation("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")
  implementation("io.ktor:ktor-client-websockets:$ktorVersion")
  implementation("io.ktor:ktor-client-logging:$ktorVersion")
  implementation("io.ktor:ktor-server-cio:$ktorVersion")
  implementation("io.ktor:ktor-server-websockets:$ktorVersion")
  implementation("androidx.webkit:webkit:1.14.0")

  // Image Loading (Coil 3) & Visual Polish
  implementation("io.coil-kt.coil3:coil-compose:$coil3Version")
  implementation("io.coil-kt.coil3:coil-network-okhttp:$coil3Version")
  implementation("io.coil-kt.coil3:coil-svg:$coil3Version")
  implementation("dev.chrisbanes.haze:haze:$hazeVersion")
  implementation("dev.chrisbanes.haze:haze-materials:$hazeVersion")
  implementation("com.composables:icons-lucide:1.0.0")
  implementation("com.github.cosmictaserdev-creator.Jetpack_SF_Symbols:sfsymbols-android:1.1.1") {
    exclude(group = "org.jetbrains.compose.ui")
    exclude(group = "org.jetbrains.compose.foundation")
    exclude(group = "org.jetbrains.compose.runtime")
  }
  implementation("com.halilibo.compose-richtext:richtext-ui-material3:1.0.0-alpha03")
  implementation("com.halilibo.compose-richtext:richtext-commonmark:1.0.0-alpha03")

  // Music Sources, Extraction, SMB, ADB Watch Installer, JS & Crypto
  implementation("com.github.MetrolistGroup.innertubex:innertubex-android:v0.7.0")
  implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.3")
  implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
  implementation("com.github.MuntashirAkon.spake2-java:spake2-android:2.2.1")
  implementation("com.hierynomus:smbj:0.15.0")
  implementation("io.github.dokar3:quickjs-kt:1.0.14")
  implementation("com.google.zxing:core:3.5.3")
  implementation("org.jsoup:jsoup:1.22.2")
  implementation("org.bouncycastle:bcpkix-jdk18on:1.85")
  implementation("org.bouncycastle:bcprov-jdk18on:1.85.2")
  implementation("org.conscrypt:conscrypt-android:2.5.3")
  implementation("com.google.guava:guava:33.6.0-android")
  implementation("com.google.protobuf:protobuf-javalite:4.36.1")
  implementation(files("libs/onnxruntime-android-1.28.0-automix.aar"))

  // Annotations for bundled FFmpeg / NewPipe Java sources
  compileOnly("org.checkerframework:checker-qual:3.43.0")
  compileOnly("com.google.code.findbugs:jsr305:3.0.2")

  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation("androidx.compose.ui:ui-test-manifest:$composeVersion")
  debugImplementation("androidx.compose.ui:ui-tooling:$composeVersion")
}