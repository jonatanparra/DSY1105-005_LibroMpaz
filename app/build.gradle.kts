import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    // KSP: genera el código de Room (DAO, base de datos) al compilar.
    alias(libs.plugins.ksp)
    // JaCoCo: mide qué porcentaje de la lógica ejecutan las pruebas unitarias (tarea jacocoTestReport).
    jacoco
}

// ---------------------------------------------------------------------------------------
// Firma del APK release. Los datos de la llave se leen, en este orden, de:
//   1. keystore.properties (en la raíz del proyecto; en esta entrega se incluye junto con llave/*.jks,
//      como pide la pauta)
//   2. gradle.properties del usuario (~/.gradle/gradle.properties) o variables de entorno
// Si falta alguno de los cuatro datos, el build release se genera igual, sin firmar (y el APK
// sin firmar no se puede instalar). Con el asistente de Android Studio (Build > Generate Signed
// App Bundle / APK) se obtiene el mismo resultado eligiendo el mismo .jks.
//   storeFile      ruta del .jks, relativa a la raíz del proyecto o absoluta (o LIBROMPAZ_STORE_FILE)
//   storePassword  clave del almacén                  (o LIBROMPAZ_STORE_PASSWORD)
//   keyAlias       alias de la llave                  (o LIBROMPAZ_KEY_ALIAS)
//   keyPassword    clave de la llave                  (o LIBROMPAZ_KEY_PASSWORD)
// ---------------------------------------------------------------------------------------
val propiedadesDeFirma = Properties().apply {
    val archivo = rootProject.file("keystore.properties")
    if (archivo.exists()) archivo.inputStream().use { load(it) }
}
val datoDeFirma = { nombre: String, alternativa: String ->
    propiedadesDeFirma.getProperty(nombre)
        ?: providers.gradleProperty(alternativa).orNull
        ?: System.getenv(alternativa)
}
val rutaAlmacen: String? = datoDeFirma("storeFile", "LIBROMPAZ_STORE_FILE")
val claveAlmacen: String? = datoDeFirma("storePassword", "LIBROMPAZ_STORE_PASSWORD")
val aliasLlave: String? = datoDeFirma("keyAlias", "LIBROMPAZ_KEY_ALIAS")
val claveLlave: String? = datoDeFirma("keyPassword", "LIBROMPAZ_KEY_PASSWORD")
val firmaCompleta = listOf(rutaAlmacen, claveAlmacen, aliasLlave, claveLlave).all { !it.isNullOrBlank() }

// ---------------------------------------------------------------------------------------
// Modo de datos y servidor. Los dos valores se definen en gradle.properties y llegan a la app por BuildConfig:
//   USAR_API      SOLO define el valor INICIAL del interruptor "Modo local (sin servidor)" de la app:
//                 false = parte en modo local (todo en Room, sin red; es como se entrega)
//                 true  = parte en modo servidor (API REST del aula + Room como caché)
//                 Después, el modo se cambia en tiempo de ejecución desde "Servidor" en el login y esa
//                 elección queda guardada en el dispositivo y manda sobre USAR_API.
//   API_BASE_URL  dirección inicial del servidor. Es solo el valor de partida: en modo servidor se cambia desde
//                 "Servidor" en el login, sin recompilar. Solo se aceptan servidores de la red local.
// ---------------------------------------------------------------------------------------
val usarApi: Boolean = providers.gradleProperty("USAR_API").orElse("false").get().trim().equals("true", ignoreCase = true)
val apiBaseUrl: String = providers.gradleProperty("API_BASE_URL").orElse("http://10.0.2.2:3000/").get()

android {
    namespace = "com.librompaz.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.librompaz.app"
        minSdk = 24
        targetSdk = 35
        // Evaluación Parcial 3: cada APK publicado debe tener un versionCode mayor que el anterior.
        versionCode = 3
        versionName = "3.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("boolean", "USAR_API", "$usarApi")
    }

    signingConfigs {
        if (firmaCompleta) {
            create("release") {
                // rootProject.file acepta una ruta relativa a la raíz del proyecto o una absoluta.
                storeFile = rootProject.file(rutaAlmacen!!)
                storePassword = claveAlmacen
                keyAlias = aliasLlave
                keyPassword = claveLlave
                // Esquemas de firma: V1 (JAR, Android 6 y anteriores) y V2 (APK completo, Android 7+).
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (firmaCompleta) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    // --- Navegación entre pantallas ---
    // navigation-compose 2.7.7 ya incluye el runtime de navegación. NO agregar
    // "navigation-runtime-android": esa coordenada no existe en la versión 2.7.7.
    implementation(libs.androidx.navigation.compose)

    // --- Íconos (flecha atrás, mostrar/ocultar clave, errores, etc.) ---
    implementation(libs.androidx.material.icons.extended)

    // --- Persistencia local: Room (con KSP) ---
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // --- Consumo de la API local: Retrofit + Gson sobre OkHttp ---
    implementation(libs.retrofit.core)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    // El registro de peticiones solo existe en el build debug (ver src/debug y src/release).
    debugImplementation(libs.okhttp.logging)

    // --- Dependencias estándar del proyecto (template de Android Studio) ---
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)

    // --- Pruebas ---
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}

// ---------------------------------------------------------------------------------------
// Cobertura de las pruebas unitarias (JaCoCo).
//   ./gradlew jacocoTestReport
// Ejecuta testDebugUnitTest y deja el informe en app/build/reports/jacoco/jacocoTestReport/html/index.html
// Se mide la LÓGICA de la app: ViewModel, repositorios, capa remota y reglas de dominio. Se excluye lo que
// no se puede ejecutar en la JVM sin emulador (pantallas Compose, navegación, tema, Activity, recursos del
// teléfono, SharedPreferences y el código que Room genera).
// ---------------------------------------------------------------------------------------
jacoco {
    toolVersion = "0.8.12"
}

tasks.withType<Test>().configureEach {
    extensions.configure<JacocoTaskExtension> {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
}

tasks.register<JacocoReport>("jacocoTestReport") {
    group = "verification"
    description = "Informe de cobertura de las pruebas unitarias (debug)."
    dependsOn("testDebugUnitTest")

    val excluidos = listOf(
        "**/R.class", "**/R$*.class", "**/BuildConfig.*", "**/Manifest*.*",
        "**/ui/**", "**/navigation/**", "**/MainActivity*", "**/ComposableSingletons*",
        "**/*_Impl*", "**/data/local/AppDatabase*", "**/data/local/Daos*", "**/data/local/CacheRoom*",
        "**/data/local/Converters*", "**/data/local/AlmacenModoPreferencias*",
        "**/data/remote/ServidorPreferencias.class", "**/data/remote/InterceptoresDepuracion*",
        "**/util/Dispositivo*", "**/util/LectorDeVoz*", "**/util/Conectividad*",
        "**/viewmodel/DependenciasViewModelKt*",
        "**/model/**"
    )
    classDirectories.setFrom(
        fileTree(layout.buildDirectory.dir("tmp/kotlin-classes/debug")) { exclude(excluidos) }
    )
    sourceDirectories.setFrom(files("src/main/java"))
    executionData.setFrom(
        fileTree(layout.buildDirectory) { include("jacoco/testDebugUnitTest.exec") }
    )
    reports {
        html.required.set(true)
        xml.required.set(true)
        csv.required.set(true)
    }
}

// Al terminar, deja en la consola un enlace clicable al informe HTML (en Android Studio se abre con un clic).
tasks.named<JacocoReport>("jacocoTestReport") {
    doLast {
        val informe = reports.html.outputLocation.get().file("index.html").asFile
        println("Informe de cobertura: ${informe.toURI()}")
    }
}
