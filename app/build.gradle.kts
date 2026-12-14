plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.github.takahirom.roborazzi")
}

android {
    namespace = "com.scalari.fichiers"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.scalari.fichiers"
        minSdk = 26
        targetSdk = 35
        versionCode = 36
        versionName = "1.29.0"

        // Identifiant (public) de l'application Microsoft utilisée pour les photos OneDrive.
        // Fourni par la propriété Gradle onedriveClientId ou la variable ONEDRIVE_CLIENT_ID (CI) ;
        // s'il est vide, l'appli demande de le saisir une fois (Accueil → Photos OneDrive).
        val onedriveClientId = (project.findProperty("onedriveClientId") as String?)
            ?: System.getenv("ONEDRIVE_CLIENT_ID") ?: ""
        buildConfigField("String", "ONEDRIVE_CLIENT_ID", "\"${onedriveClientId.trim()}\"")

    }

    // Un APK par processeur : la mise à jour ne télécharge que le moteur vidéo (VLC, FFmpeg) du téléphone.
    // - arm64-v8a : quasiment tous les téléphones depuis 2017 ;
    // - universel (ARM 32 et 64 bits) : téléphones plus anciens et installation manuelle.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a")
            isUniversalApk = true
        }
    }

    // Clé de signature fixe : chaque version s'installe par-dessus la précédente.
    // La CI reconstitue app/release.p12 depuis le secret KEYSTORE_BASE64 ; le mot de passe
    // vient du secret KEYSTORE_PASSWORD. Sans eux, signature de debug (builds de test).
    val keystoreFile = file("release.p12")
    val keystorePassword: String? = System.getenv("KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
    signingConfigs {
        if (keystorePassword != null && keystoreFile.exists()) {
            create("release") {
                storeFile = keystoreFile
                storeType = "PKCS12"
                storePassword = keystorePassword
                keyAlias = "fichiers"
                keyPassword = keystorePassword
            }
        }
    }
    val appSigning = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")

    buildTypes {
        debug {
            signingConfig = appSigning
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = appSigning
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Bibliothèques natives compressées dans l'APK (VLC pèse ~40 Mo non compressé par processeur).
        jniLibs.useLegacyPackaging = true
        // Téléphones uniquement (ARM) : pas de bibliothèques natives pour émulateurs x86.
        jniLibs.excludes += listOf("lib/x86/**", "lib/x86_64/**")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.biometric:biometric:1.1.0")
    // Applique le profil de démarrage (baseline-prof.txt) : code précompilé dès l'installation.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    // Onglet de navigateur pour la connexion Microsoft (photos OneDrive).
    implementation("androidx.browser:browser:1.8.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("net.lingala.zip4j:zip4j:2.11.5")

    // Lecteur audio/vidéo intégré (ExoPlayer) + session pour l'arrière-plan et la notification.
    val media3 = "1.5.0"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-session:$media3")
    // Moteur FFmpeg (audio) : AC3/E-AC3, DTS, TrueHD… quand le téléphone ne sait pas les décoder.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")
    // Moteur VLC : vidéos que le téléphone ne sait pas décoder (WMV, MPEG-2, vieux DivX…).
    implementation("org.videolan.android:libvlc-all:3.7.2")
    // Vérification quotidienne des mises à jour.
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    // QR code du lien de téléchargement (Paramètres → Partager).
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.guava:guava:33.3.1-android")

    // Archives : 7z, TAR (gz/bz2/xz) et RAR4.
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    implementation("com.github.junrar:junrar:7.5.5")

    // Captures d'écran de l'interface rendues sur JVM (Robolectric) pour la revue visuelle.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.36.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.36.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

tasks.withType<Test>().configureEach {
    // Affiche chaque test (réussi / échoué) dans les journaux de CI.
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
