plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Datos que pone GitHub Actions (ver «Firma» en el README). Sin ellos se compila con la clave de
// depuración de cada equipo, como siempre. Aquí no se escribe nunca ninguna clave ni contraseña.
fun entorno(nombre: String): String? =
    providers.environmentVariable(nombre).orNull?.takeIf { it.isNotBlank() }

val almacenFirma = entorno("VIERNES_KEYSTORE")
val claveFirma = entorno("VIERNES_KEYSTORE_PASSWORD")
if ((almacenFirma == null) != (claveFirma == null)) {
    throw GradleException("Para firmar hacen falta la clave y su contraseña, y falta una de las dos. " +
        "En GitHub, revisa los secretos VIERNES_KEYSTORE_BASE64 y VIERNES_KEYSTORE_PASSWORD.")
}

android {
    namespace = "mx.viernes.escucha"
    compileSdk = 34

    defaultConfig {
        applicationId = "mx.viernes.escucha"
        minSdk = 29
        targetSdk = 34
        // Android solo actualiza por encima si este número no baja: en GitHub es el número de compilación.
        val compilacion = entorno("VIERNES_VERSION_CODE")?.toInt()
        versionCode = compilacion ?: 1
        versionName = if (compilacion == null) "1.0" else "1.0.$compilacion"
    }

    if (almacenFirma != null) {
        signingConfigs {
            // Sustituye la clave de depuración, que es la que usa assembleDebug.
            getByName("debug") {
                storeFile = file(almacenFirma)
                storePassword = claveFirma
                keyAlias = "viernes"
                keyPassword = claveFirma
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // Vosk carga su biblioteca nativa a través de JNA y necesita que esté extraída en disco.
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    // Reconocimiento de voz sin conexión (Apache 2.0), solo para detectar la palabra «viernes».
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("com.alphacephei:vosk-android:0.3.47")
}
