import java.io.File
import java.nio.file.Files
import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** Keystore temporaire décodé depuis MINEBENCH_KEYSTORE_B64, supprimé après le build. */
var ephemeralKeystore: File? = null

fun releaseKeystore(): File? {
    System.getenv("MINEBENCH_KEYSTORE_B64")?.let { b64 ->
        val dir = File(System.getenv("RUNNER_TEMP") ?: System.getProperty("java.io.tmpdir"))
        // Fichier créé en 600 : l'ancien /tmp/minebench-release.keystore était lisible par
        // les autres utilisateurs locaux et n'était jamais supprimé.
        val tmp = Files
            .createTempFile(dir.toPath(), "minebench-release-", ".keystore")
            .toFile()
        tmp.setReadable(false, false)
        tmp.setWritable(false, false)
        tmp.setExecutable(false, false)
        tmp.setReadable(true, true)
        tmp.setWritable(true, true)
        tmp.writeBytes(Base64.getDecoder().decode(b64))
        ephemeralKeystore = tmp
        return tmp
    }
    val candidates = listOf(
        File(System.getProperty("user.home"), ".secrets/keystores-android/minebench-release.keystore"),
        File("/root/.secrets/keystores-android/minebench-release.keystore"),
    )
    return candidates.firstOrNull { it.exists() }
}

val keystoreFile = releaseKeystore()
val keystorePassword = System.getenv("MINEBENCH_KEYSTORE_PASSWORD")
val keyPassword = System.getenv("MINEBENCH_KEY_PASSWORD")
val keyAliasEnv = System.getenv("MINEBENCH_KEY_ALIAS")
val canSignRelease = keystoreFile != null &&
    !keystorePassword.isNullOrBlank() &&
    !keyPassword.isNullOrBlank()

android {
    namespace = "com.trucdecomptable.minebench"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.trucdecomptable.minebench"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
         versionName = "1.1.4"
    }

    if (canSignRelease) {
        signingConfigs {
            create("release") {
                storeFile = keystoreFile
                // Aucune valeur par défaut : les mots de passe venaient du dépôt et sont
                // donc considérés comme exposés (rotation de keystore à faire).
                storePassword = keystorePassword
                keyAlias = keyAliasEnv?.takeIf { it.isNotBlank() } ?: "minebench"
                keyPassword = keyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            if (canSignRelease) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isMinifyEnabled = false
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
    lint {
        // Le rapport lint doit au moins être produit avant publication.
        checkReleaseBuilds = true
        abortOnError = false
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

/**
 * Échoue explicitement quand une APK release est demandée sans secrets : sans cela le
 * build produisait une APK non signée (ou signée avec les anciens mots de passe en clair).
 */
val checkReleaseSecrets = tasks.register("checkReleaseSecrets") {
    doLast {
        if (!canSignRelease) {
            throw GradleException(
                "Signature release impossible : keystore ou variables MINEBENCH_KEYSTORE_PASSWORD / " +
                    "MINEBENCH_KEY_PASSWORD manquants (aucun secret n'est stocké dans le dépôt)."
            )
        }
    }
}

val cleanupReleaseKeystore = tasks.register("cleanupReleaseKeystore") {
    doLast {
        ephemeralKeystore?.let { if (it.exists()) it.delete() }
    }
}
tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" }
    .configureEach {
        dependsOn(checkReleaseSecrets)
        finalizedBy(cleanupReleaseKeystore)
    }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    debugImplementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    // org.json réel pour les tests JVM (les stubs Android lèvent « Stub! »).
    testImplementation("org.json:json:20240303")
}
