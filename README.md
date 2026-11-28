# Libro MPAZ — Evaluación Parcial 3 (DSY1105, sección 005, Grupo 8)

App Android del caso de Vinculación con el Medio **"Libro Digital de Clases Interactivo 'Libro MPAZ'"** (Escuela Escritora Marcela Paz, Maipú). Hecha con Kotlin, Jetpack Compose, Material 3, arquitectura MVVM y Room, con la capa de integración REST (Retrofit + OkHttp) lista para el servidor local del aula.

> Prototipo académico de uso interno. Todos los datos son ficticios y no tienen validez oficial ante el MINEDUC ni el sostenedor (RNF-11).

## Integrantes

- Vicente Azocar
- Williams Rivera
- Jonatan Parra

Repositorio GitHub: https://github.com/jonatanparra/DSY1105-005_LibroMpaz

## Alcance de esta entrega

Según lo indicado por el docente para el avance 3:

1. **Terminar la rúbrica anterior** sobre la base integrada del avance 3: todos los módulos (RF-01 a RF-13) funcionan de punta a punta, con crear, leer, actualizar y eliminar en **modo local (Room)**, que la rúbrica acepta como equivalente al modo REST.
2. **Pruebas unitarias**: 217 pruebas JUnit 4 + MockK + MockWebServer, todas en verde, con **96 % de cobertura de la lógica** (ViewModel 99 % de líneas, repositorios 97–100 %), medida con JaCoCo.
3. **APK firmado para publicación**: llave `.jks`, configuración en `build.gradle.kts` y APK release firmado con los esquemas V1 y V2.
4. **API REST: pendiente por falta de ambiente backend** (indicación del docente). Aun así, la capa cliente quedó completa y probada contra un servidor simulado (ver [Integración REST](#integración-rest-preparada)): cuando exista el backend solo hay que levantarlo y activar el modo servidor desde la app, sin recompilar.

## Funcionalidades

| RF | Descripción | Pantalla / dónde |
|---|---|---|
| RF-01 | Login real por perfil y cursos asignados al docente | `LoginScreen`, `MisCursosScreen`, `LibroMpazViewModel.ingresar` / `misCargas` |
| RF-02 | Control de acceso por rol (RBAC) en navegación y en cada operación | `domain/PoliticaAcceso`, `AppNavigation.protegida` |
| RF-03 / RF-04 | Asistencia diaria en pocos pasos (todos parten presentes, se marcan las excepciones) y corrección del mismo día | `AsistenciaScreen`, `guardarAsistencia`, `asistenciaGuardada` |
| RF-05 | Inspectoría gestiona la asistencia de todos los cursos | `PanelInspectoriaScreen`, `porcentajesAsistencia` |
| RF-06 | Registrar la clase con sus OA y contenidos | `RegistroClaseScreen`, `guardarSesion` |
| RF-07 | UTP revisa la cobertura curricular (barra animada y lectura en voz alta) | `CoberturaCurricularScreen`, `oasTrabajados` |
| RF-08 | Evaluaciones y notas: crear, editar, borrar una nota y eliminar la evaluación con sus notas | `CalificacionesScreen`, `crearEvaluacion`, `guardarCalificaciones`, `eliminarEvaluacion` |
| RF-09 | UTP detecta desfases y omisiones en notas | `RevisionCalificacionesScreen`, `desfases` |
| RF-10 | Anotaciones firmadas en la hoja de vida (sin edición ni borrado, RN-06) | `HojaDeVidaScreen`, `registrarAnotacion` |
| RF-11 | Alertas de Inspectoría (3+ ausencias, 2+ anotaciones negativas) | `AlertasInspectoriaScreen` |
| RF-12 | Panel global de Dirección | `PanelDireccionScreen`, `resumenCursos` |
| RF-13 | Auditoría inalterable de toda creación o modificación | `AuditoriaScreen`, tabla `auditoria` (sin `@Update` ni `@Delete`) |

### CRUD de punta a punta (modo local, Room)

| Operación | Ejemplo en la app | Código |
|---|---|---|
| Crear | Nueva evaluación, clase con OA, anotación, asistencia del día | `LibroMpazRepository.crearEvaluacion`, `guardarSesion`, `registrarAnotacion`, `guardarAsistencia` |
| Leer | Todas las pantallas observan `Flow` de Room expuestos como `StateFlow` | DAOs en `data/local/Daos.kt` |
| Actualizar | Corregir la asistencia de un día (RN-05: una fila por estudiante y fecha) y cambiar notas | `guardarAsistencia` (audita `MODIFICAR`), `guardarCalificaciones` |
| Eliminar | Borrar una nota dejándola en blanco; eliminar una evaluación y sus notas (con confirmación) | `CalificacionDao.eliminarNotas`, `eliminarEvaluacion` (CASCADE) |

Cada escritura se guarda junto a su registro de auditoría en la **misma transacción** (`db.withTransaction`, RN-02).

### Formularios, animaciones y recursos nativos

- Validaciones en `domain/Validaciones.kt` y `domain/ReglasDeEscritura.kt` (fuera de los `@Composable`); el error aparece junto a cada campo, hay confirmación antes de eliminar y aviso de éxito.
- Animaciones: aparición del encabezado y de los errores del login y barra de avance de la cobertura curricular animada.
- Recursos nativos: **texto a voz** (`TextToSpeech`, botón "Escuchar resumen" en la cobertura curricular, sin permisos) y **vibración** (permiso normal `VIBRATE`) como respuesta háptica ante errores y confirmaciones. No se usan cámara, micrófono, ubicación ni biometría, y ningún dato sale del equipo (RN-01, RNF-07).

## Usuarios de prueba (ficticios)

| Perfil | Correo | Clave | Puede |
|---|---|---|---|
| Docente (Matemática 3°A y 4°A) | `docente.mat@libromp.cl` | `docente123` | Asistencia, clases con OA, notas y anotaciones en sus cargas |
| Docente (Lenguaje 4°A) | `docente.len@libromp.cl` | `docente123` | Igual, en sus cargas |
| UTP | `utp@libromp.cl` | `utp123` | Solo lectura: cobertura curricular y revisión de notas |
| Inspectoría | `inspectoria@libromp.cl` | `inspectoria123` | Asistencia de todos los cursos, alertas y hoja de vida |
| Dirección | `direccion@libromp.cl` | `direccion123` | Solo lectura: panel global y auditoría |

Las claves se guardan como hash SHA-256 con sal fija de demostración (no apta para producción).

## Arquitectura (MVVM)

```
Pantalla (Compose) ──collectAsState()──▶ LibroMpazViewModel (StateFlow, valida y autoriza)
                                              │
                                              ▼
                                       SelectorFuente (elige la fuente en cada operación)
                                     ┌────────┴─────────┐
                         modo local  ▼                  ▼  modo servidor
                        LibroMpazRepository      LibroMpazApiRepository
                          DAO ─▶ Room              FuenteRemota ─▶ ApiService (Retrofit) ─▶ API REST del aula
                                                   └▶ CacheRoom (copia local en Room)
```

```
com.librompaz.app
├── model/        Entidades Room (Usuario, Curso, Estudiante, Asistencia, Sesión, Evaluación, Calificación, Anotación, Auditoría)
├── data/
│   ├── local/        AppDatabase, DAOs, Converters, CacheLocal/CacheRoom
│   ├── remote/       ApiService, DTOs, ApiClient, interceptores, ConfigServidor, ApiResult, ErroresApi, Mapeadores, FuenteRemota
│   ├── repository/   LibroMpazDatos (contrato), SelectorFuente, LibroMpazRepository (local), LibroMpazApiRepository (API)
│   └── MockData.kt   Datos ficticios iniciales
├── domain/       Reglas puras: PoliticaAcceso, Validaciones, ReglasDeEscritura, Metricas, ClaveSegura
├── viewmodel/    LibroMpazViewModel y DependenciasViewModel (inyección por constructor, para poder probarlo)
├── ui/           theme, components y screen (comun, docente, utp, inspectoria, direccion)
├── navigation/   AppNavigation (rutas protegidas por perfil)
└── util/         Fechas, Dispositivo (vibración y voz), Conectividad
```

> Las rutas de código de este README, como `data/local/Daos.kt` o `domain/Validaciones.kt`, son relativas al paquete `com.librompaz.app`. En Android Studio, con la vista **Android**, se encuentran en `app` > `java` (o `kotlin+java`) > `com.librompaz.app` > `data` > `local` > `Daos`. En disco están en `app/src/main/java/com/librompaz/app/`. Para buscar una clase por nombre: **Ctrl+N** (o **Shift** dos veces).

## Cómo ejecutar

1. Abrir la carpeta del proyecto (la que contiene `settings.gradle.kts`) con **Android Studio**. En *Settings > Build Tools > Gradle > Gradle JDK* elegir un **JDK 17 o 21** (por ejemplo `jbr-21`). Un JDK 25 no funciona con Gradle 8.7; si es el único que aparece, usar *Download JDK...* y bajar la versión 21. No actualizar Gradle ni el Android Gradle Plugin.
2. Esperar el *Gradle Sync* (la primera vez necesita internet).
3. Ejecutar ▶ **Run 'app'** en un emulador o dispositivo (Android 7.0, API 24, o superior).
4. Ingresar con uno de los usuarios de prueba. La base local se llena sola la primera vez.

Para instalar directamente el APK firmado: arrastrarlo al emulador o `adb install apk/LibroMpaz-v3.0-release-firmado.apk`.

## Pruebas unitarias

217 pruebas JVM (JUnit 4, MockK, MockWebServer y kotlinx-coroutines-test). Se ejecutan en el computador, sin emulador.

### Cómo ejecutarlas en Android Studio (forma recomendada)

El proyecto trae tres **configuraciones de ejecución** en la carpeta `.run/`, que se sube a GitHub. Después del *Gradle Sync* aparecen en el selector de configuraciones de la barra superior, donde normalmente dice **app**:

| Configuración | Qué hace | Requisito |
|---|---|---|
| **Pruebas unitarias** | Ejecuta las 217 pruebas JVM y muestra el árbol de resultados | Ninguno |
| **Cobertura JaCoCo** | Ejecuta las pruebas y genera el informe de cobertura. En la ventana **Run**, seleccionar el nodo **Test Results** y bajar hasta el final: la línea `Informe de cobertura: file:/...index.html` abre el informe en el navegador con un clic | Ninguno |
| **Pruebas de interfaz (emulador)** | Ejecuta `LoginScreenTest` (3 pruebas de Compose UI Test) | Emulador encendido o teléfono conectado |

Pasos: elegir la configuración en el selector, pulsar ▶ (**Run**) y ver el resultado en la ventana **Run**. Para volver a ejecutar la app, elegir otra vez **app** en el selector.

Si el selector no muestra estas configuraciones, falta sincronizar: **File > Sync Project with Gradle Files**.

### Otras formas de ejecutarlas

- **Un archivo o una sola prueba:** abrir el archivo (por ejemplo `LibroMpazViewModelTest`), pulsar el ▶ verde del margen izquierdo, junto a `class LibroMpazViewModelTest` o junto a una función `@Test`, y elegir **Run '...'**. El menú también trae **Run '...' with Coverage**, la cobertura del IDE.
- **Todas las de un paquete:** clic derecho sobre `com.librompaz.app (test)` o sobre una de sus carpetas > **Run 'Tests in ...'**.
- **Ventana Gradle:** Android Studio no arma por defecto la lista de tareas de Gradle. Por eso, en la ventana **Gradle** (borde derecho), `app` aparece sin `Tasks` y se ve el aviso *Task list not built*. Hay dos alternativas: usar las configuraciones de `.run/`, o hacer clic en ese aviso, que abre *Settings > Experimental*, y marcar **Configure all Gradle tasks during Gradle Sync**; luego sincronizar y buscar `app > Tasks > verification > jacocoTestReport`.

### Dónde están los archivos de prueba

Con la vista **Android** (la que viene por defecto en el panel *Project*), las pruebas aparecen agrupadas por paquete dentro de `app > kotlin+java` (en versiones anteriores, `app > java`). Android Studio junta en un solo nodo los paquetes que tienen una sola subcarpeta, por eso el de interfaz se ve como `com.librompaz.app.ui`:

```
app
├── manifests
├── kotlin+java
│   ├── com.librompaz.app                          ← código de la app
│   ├── com.librompaz.app (test)                   ← pruebas unitarias
│   │   ├── data
│   │   │   ├── remote       ApiServiceMockWebServerTest, ConfigServidorTest, ErroresApiTest, MapeadoresTest
│   │   │   └── repository   LibroMpazApiRepositoryTest, LibroMpazRepositoryTest, LoginLocalTest,
│   │   │                    ModoLocalSinRedTest, PreferenciaModoTest, SelectorFuenteTest
│   │   ├── domain           AsistenciaTest, ClaveSeguraTest, MetricasTest, PoliticaAccesoTest,
│   │   │                    ReglasDeEscrituraTest, ValidacionesTest
│   │   ├── testing          CacheFalsa, FuenteFalsa, RepositorioEnMemoria   (dobles de prueba, no son pruebas)
│   │   ├── util             FechasTest
│   │   └── viewmodel        LibroMpazViewModelTest
│   ├── com.librompaz.app.data.remote (debug)      ← registro de red solo del build debug
│   └── com.librompaz.app.ui (androidTest)         ← pruebas de interfaz
│       └── LoginScreenTest
└── res
```

En disco están en `app/src/test/java/com/librompaz/app/...` y `app/src/androidTest/java/com/librompaz/app/ui/`. Para verlas así, cambiar el selector del panel de **Android** a **Project**.

### Desde la terminal

En la pestaña **Terminal** de Android Studio, que en Windows abre PowerShell, desde la carpeta del proyecto:

```
.\gradlew testDebugUnitTest        # 217 pruebas JVM
.\gradlew jacocoTestReport         # pruebas + informe de cobertura
```

La terminal usa `JAVA_HOME`, no el *Gradle JDK* del IDE, y Gradle 8.7 necesita un **JDK 17 o 21**. Si aparece `JAVA_HOME is not set` o un error de versión de Java, usar las configuraciones de `.run/` o definir antes el JDK. Por ejemplo, con el JDK 21 que descarga Android Studio (ajustar la ruta a la que aparece en *Settings > Build Tools > Gradle > Gradle JDK*):

```
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\jbr-21.0.11"
```

### Qué prueba cada archivo

| Archivo de prueba (en `com.librompaz.app (test)`) | Qué valida | Qué se simula (mock) |
|---|---|---|
| `viewmodel` > `LibroMpazViewModelTest` | Login y errores por campo, permisos por perfil, CRUD de asistencia, clases, evaluaciones, notas y anotaciones, avisos, sesión vencida, base incompatible sin cierre de la app, cambio de modo, cuadro "Servidor" | Repositorios en memoria (`testing` > `RepositorioEnMemoria`), `Application` con MockK, `Dispatchers.Main` con `UnconfinedTestDispatcher` |
| `data.repository` > `LibroMpazRepositoryTest` | Repositorio local: qué pide a cada DAO al crear, leer, actualizar y eliminar, y que cada escritura quede auditada | `AppDatabase` y DAOs con MockK; `withTransaction` con `mockkStatic` |
| `data.repository` > `LibroMpazApiRepositoryTest` | Repositorio API: login con/sin red, sincronización atómica, escritura "API primero", respaldo sin red | `FuenteRemota` con MockK y `CacheFalsa` en memoria |
| `data.repository` > `SelectorFuenteTest`, `PreferenciaModoTest`, `LoginLocalTest`, `ModoLocalSinRedTest` | Elección de fuente local/servidor, preferencia de modo, ingreso local con hash, que el modo local no use red | Dobles en memoria (`testing` > `FuenteFalsa`) |
| `data.remote` > `ApiServiceMockWebServerTest` | Retrofit real contra un servidor simulado: rutas, métodos, JSON enviado, códigos 400/401/403/404/409/422, timeout, token Bearer, bloqueo de hosts externos | `MockWebServer` |
| `data.remote` > `ErroresApiTest`, `MapeadoresTest`, `ConfigServidorTest` | Traducción de errores, conversión DTO ↔ entidad, validación de la dirección del servidor | — (funciones puras) |
| `domain` > `*Test`, `util` > `FechasTest` | Reglas de negocio, métricas, RBAC, hash de claves y fechas | — (funciones puras) |

Cobertura (JaCoCo) de la lógica de la app — se excluyen las pantallas Compose, la navegación, el tema, la Activity, los recursos del teléfono y el código que genera Room, que no se ejecutan en la JVM:

| Paquete | Líneas cubiertas |
|---|---|
| `viewmodel` | 95,7 % (`LibroMpazViewModel`: 99,3 %) |
| `data.repository` | 99,0 % |
| `data.remote` | 95,8 % |
| `domain` | 99,6 % |
| **Total** | **97,2 % de líneas, 96,1 % de instrucciones** |

![Pruebas y cobertura](docs/capturas/pruebas-cobertura.png)

### Pruebas de interfaz (requieren emulador)

`LoginScreenTest`, en `com.librompaz.app.ui (androidTest)`, usa Compose UI Test y revisa tres cosas: los mensajes de campos vacíos, que la clave esté oculta y que el cuadro "Servidor" rechace una dirección pública. Para ejecutarla:

1. Elegir el emulador en el selector de dispositivos de la barra superior (o conectar un teléfono).
2. Elegir la configuración **Pruebas de interfaz (emulador)** y pulsar ▶. Otra opción: abrir `LoginScreenTest`, pulsar el ▶ verde junto a `class LoginScreenTest` y elegir **Run 'LoginScreenTest'**. Desde la terminal: `.\gradlew connectedDebugAndroidTest`.
3. Resultado esperado en la ventana **Run**: 3 pruebas en verde.

La prueba deja la app en modo local al terminar.

## APK firmado

| Archivo | Ubicación |
|---|---|
| APK release firmado | `apk/LibroMpaz-v3.0-release-firmado.apk` (versionCode 3, versionName 3.0) |
| Llave | `llave/librompaz-release.jks` (alias `librompaz`, RSA 2048, válida 10.000 días) |
| Configuración de la firma | `keystore.properties` (raíz) y `signingConfigs` en `app/build.gradle.kts` |

### Cómo se generó, paso a paso

1. **Crear la llave** (una sola vez) con `keytool`, que viene en el JDK de Android Studio:
   ```
   keytool -genkeypair -v -keystore llave/librompaz-release.jks -storetype JKS -alias librompaz -keyalg RSA -keysize 2048 -validity 10000
   ```
   Pide la clave del almacén, la clave de la llave y los datos del certificado (nombre, unidad, ciudad, país). En Android Studio se hace lo mismo con *Build > Generate Signed App Bundle / APK > APK > Create new...*.
2. **Declarar los datos de la firma** en `keystore.properties`: `storeFile` (ruta del `.jks`), `storePassword`, `keyAlias` y `keyPassword`.
3. **Configurar Gradle** (`app/build.gradle.kts`): se leen esos cuatro valores, se crea `signingConfigs.release` (con V1 y V2 activadas) y se asigna a `buildTypes.release`. `versionCode` y `versionName` identifican la versión publicada.
4. **Generar el APK**: `./gradlew assembleRelease` (o *Build > Generate Signed App Bundle / APK*, variante `release`). Queda en `app/build/outputs/apk/release/app-release.apk`; se copió a `apk/`.
5. **Verificar la firma**: `apksigner verify --min-sdk-version 21 --verbose --print-certs apk/LibroMpaz-v3.0-release-firmado.apk` debe decir `Verifies` y `true` en V1 y V2, con el mismo certificado de la llave.

![APK firmado verificado con apksigner](docs/capturas/apk-firmado.png)

![Llave .jks](docs/capturas/llave-jks.png)

> La llave y sus claves van en el repositorio porque la pauta lo pide y es exclusiva de esta entrega académica. En un proyecto real las claves no se suben: se usan variables de entorno (`LIBROMPAZ_STORE_FILE`, `LIBROMPAZ_STORE_PASSWORD`, `LIBROMPAZ_KEY_ALIAS`, `LIBROMPAZ_KEY_PASSWORD`) o un gestor de secretos, y el `.jks` se respalda aparte (si se pierde, la app no se puede actualizar).

## Integración REST (preparada)

El backend REST quedó **pendiente** por indicación del docente (no hay ambiente de backend), por eso la app se entrega y se presenta en **modo local** (`USAR_API=false` en `gradle.properties`). La capa cliente quedó completa y probada:

- `ApiClient`: OkHttp con timeouts de 8 s / 15 s / 15 s e interceptores en orden `RedLocalInterceptor` → `TokenInterceptor` → registro (solo debug); un Retrofit + Gson por URL base.
- `RedLocalInterceptor` y `ConfigServidor`: solo se aceptan direcciones de la red local (localhost, 10.0.2.2, 10.x, 172.16–31.x, 192.168.x, nombres internos). Una dirección de internet se bloquea **antes** de abrir la conexión (RN-01, RNF-07).
- `LibroMpazApiRepository`: la API es la fuente de verdad y Room la copia local; escrituras "API primero" (si no hay red no se guarda nada y se avisa); ingreso sin red solo con credenciales ya usadas en el equipo.

Endpoints que consume la app (`data/remote/ApiService.kt`):

| Método | Ruta | Uso |
|---|---|---|
| GET | `/health` | "Probar conexión" del cuadro Servidor |
| POST | `/auth/login` · `/auth/logout` | Iniciar y cerrar sesión (token Bearer) |
| GET | `/cursos` · `/asignaturas` · `/objetivos` · `/estudiantes` · `/cargas` | Datos de referencia |
| GET / PUT | `/asistencias` · `/cursos/{cursoId}/asistencia/{fecha}` | Leer y guardar (crear o corregir) la asistencia del día |
| GET / POST | `/sesiones` | Leer y registrar clases con OA |
| GET / POST / DELETE | `/evaluaciones` · `/evaluaciones/{id}` | Leer, crear y eliminar evaluaciones |
| GET / PUT | `/calificaciones` · `/evaluaciones/{id}/calificaciones` | Leer y guardar notas |
| GET / POST | `/anotaciones` | Leer y registrar anotaciones |
| GET | `/auditoria` | Auditoría (solo Dirección) |

Para activarlo cuando exista el servidor: levantarlo en el computador (puerto 3000) y, en el login, abrir **Servidor**, desactivar "Modo local (sin servidor)", escribir la dirección (`http://10.0.2.2:3000` en el emulador), **Probar conexión** y **Guardar**.

**API externa:** no se consume ninguna. Las reglas del caso (RN-01 y RNF-07: los datos de menores no pueden salir de la red del aula) prohíben el tráfico a hosts de internet, y la app lo bloquea en `RedLocalInterceptor`.

## Limitaciones

Prototipo académico: datos ficticios, claves con sal fija de demostración, base local con migración destructiva y sin validez oficial. El modo servidor depende de un backend que en esta entrega no está disponible.
