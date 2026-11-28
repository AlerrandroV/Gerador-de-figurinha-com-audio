import java.net.URI
import java.security.MessageDigest
import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// ---------------------------------------------------------------------------
// Node.js para Android (nodejs-mobile). O libnode.so oficial é distribuído no
// pacote npm "nodejs-mobile-react-native"; baixamos o tarball do registro npm
// e conferimos o hash publicado antes de extrair.
// ---------------------------------------------------------------------------
val nodeMobileVersion = "18.20.4"
val nodeMobileTarball =
    "https://registry.npmjs.org/nodejs-mobile-react-native/-/nodejs-mobile-react-native-$nodeMobileVersion.tgz"
val nodeMobileIntegrity =
    "sha512-Lba5nYNwEbw+K9WQnxcyY/9Beagw+NIVbyrCU6burCJZ1p1iKxSXTp5rctgvRxzQb4ARY0r9Uy1k7Dseb1FhVw=="
val libnodeDir = layout.buildDirectory.dir("libnode").get().asFile

val downloadLibnode by tasks.registering {
    description = "Baixa e extrai o libnode (nodejs-mobile $nodeMobileVersion)"
    outputs.dir(libnodeDir)
    doLast {
        val tgz = layout.buildDirectory.file("tmp/nodejs-mobile-$nodeMobileVersion.tgz").get().asFile
        tgz.parentFile.mkdirs()
        if (!tgz.exists()) {
            URI(nodeMobileTarball).toURL().openStream().use { input -> tgz.outputStream().use { input.copyTo(it) } }
        }
        val digest = MessageDigest.getInstance("SHA-512").digest(tgz.readBytes())
        val actual = "sha512-" + Base64.getEncoder().encodeToString(digest)
        if (actual != nodeMobileIntegrity) {
            tgz.delete()
            throw GradleException("Hash do nodejs-mobile não confere: $actual")
        }
        delete(libnodeDir)
        copy {
            from(tarTree(resources.gzip(tgz)))
            include("package/android/libnode/**")
            eachFile { path = path.removePrefix("package/android/libnode/") }
            includeEmptyDirs = false
            into(libnodeDir)
        }
    }
}

// ---------------------------------------------------------------------------
// Código do bot (pasta ../../src) + node_modules de produção, empacotados em
// um zip nos assets. O app extrai na primeira execução após cada atualização.
// ---------------------------------------------------------------------------
val botRoot = rootProject.projectDir.parentFile
val nodeProjectDir = layout.buildDirectory.dir("nodejs-project").get().asFile
val nodeAssetsDir = layout.buildDirectory.dir("generated/node-assets").get().asFile
val isWindows = System.getProperty("os.name").lowercase().contains("windows")

val prepareNodeProject by tasks.registering(Sync::class) {
    from(botRoot) {
        include("src/**", "package.json", "package-lock.json")
    }
    into(nodeProjectDir)
    preserve { include("node_modules/**") }
}

val installNodeModules by tasks.registering(Exec::class) {
    dependsOn(prepareNodeProject)
    workingDir = nodeProjectDir
    inputs.file(File(botRoot, "package-lock.json"))
    outputs.dir(File(nodeProjectDir, "node_modules"))
    // --omit=peer tira sharp/jimp/etc (opcionais e nativos, não rodam no Android)
    val args = listOf("ci", "--omit=dev", "--omit=peer", "--omit=optional", "--ignore-scripts", "--no-audit", "--no-fund")
    commandLine(if (isWindows) listOf("cmd", "/c", "npm") + args else listOf("npm") + args)
}

val zipNodeProject by tasks.registering(Zip::class) {
    dependsOn(installNodeModules)
    from(nodeProjectDir) {
        exclude(
            "**/*.md", "**/*.markdown", "**/*.ts", "**/*.map", "**/test/**", "**/tests/**",
            "**/docs/**", "**/example/**", "**/examples/**", "**/.github/**", "**/LICENSE*.txt",
            "**/node_modules/sharp/**", "**/node_modules/@img/**", "**/*.node"
        )
    }
    archiveFileName.set("nodejs-project.zip")
    destinationDirectory.set(nodeAssetsDir)
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

android {
    namespace = "br.figurinhacomaudio.admin"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "br.figurinhacomaudio.admin"
        minSdk = 26
        targetSdk = 37
        // No CI o número da execução vira o versionCode, para cada APK ser uma atualização
        val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        versionCode = runNumber ?: 1
        versionName = if (runNumber != null) "1.0.$runNumber" else "1.0.0"
        // -PsameProcess=true roda o serviço no processo do app (só para testes em emulador lento)
        val sameProcess = project.findProperty("sameProcess") == "true"
        manifestPlaceholders["nodeProcess"] = if (sameProcess) "br.figurinhacomaudio.admin" else ":node"
        buildConfigField("boolean", "SAME_PROCESS", sameProcess.toString())

        ndk {
            // libnode e FFmpegKit para celulares atuais (arm64) e emulador (x86_64)
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DLIBNODE_DIR=${libnodeDir.absolutePath}", "-DANDROID_STL=c++_shared")
                cppFlags += "-std=c++17"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    sourceSets["main"].assets.srcDir(nodeAssetsDir)

    // Chave própria via variáveis de ambiente (ex.: secrets do GitHub Actions).
    // Sem elas, debug e release usam a chave fixa do repositório (shared-debug.keystore),
    // para que qualquer build instale por cima do anterior sem desinstalar.
    // Ela é pública: para distribuir o app, configure uma chave própria.
    val keystoreFile = System.getenv("KEYSTORE_FILE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        getByName("debug") {
            storeFile = file("shared-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (keystoreFile != null) {
            create("release") {
                storeFile = keystoreFile
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD") ?: System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += "**/libc++_shared.so"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.named("preBuild") { dependsOn(downloadLibnode, zipNodeProject) }
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }
    .configureEach { dependsOn(downloadLibnode) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("com.google.zxing:core:3.5.3")
    implementation("dev.ffmpegkit-maintained:ffmpeg-kit-video:8.1.9")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
