# Audiolibros — Plan 1: base, fuentes remotas y sync por perfil

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Convertir el fork de VoicePlus en "Audiolibros": descarga libros de un WebDAV propio (o de una URL), los reproduce con todo lo que VoicePlus ya hace, y sincroniza posición, bookmarks y clips entre teléfonos por perfil mediante sidecars en el servidor.

**Architecture:** Se conserva la arquitectura multi-módulo de VoicePlus (Kotlin, Compose, Metro DI, Room, Media3). Se añade un `FolderType.Downloads` con URIs `file://` para que el scanner trate lo descargado como una carpeta más; un módulo `core/remote` (cliente WebDAV mínimo sobre OkHttp, crawler de biblioteca, descargador con WorkManager, importador de URL); y se porta `core/foldersync` de Voice upstream con un `SyncStore` que escribe en `<servidor>/sync/<perfil>/sync-<device>.json` además de la carpeta SAF. El player (clips: UI y captura desde auricular/Android Auto; car mode; modo sin botones; velocidad default) es el **Plan 2**; aquí solo entra el esquema de datos de clips para que el formato del sidecar nazca completo.

**Tech Stack:** Kotlin 2.3, AGP 9.2, JDK 21, Compose BOM 2026.09, Media3 1.10, Room 2.8 (KSP), Metro 0.13, kotlinx.serialization 1.11, OkHttp 5.5 (+ mockwebserver3 en tests), WorkManager 2.10+, JUnit4 + Robolectric 4.17 + MockK + Kotest assertions + Turbine. Servidor: Docker `hacdias/webdav` en hp.

**Spec:** `docs/superpowers/specs/2026-10-18-audiolibros-design.md` (el plan argumenta desde ahí; leer §4 decisiones 1–16 y §5 antes de cada tarea).

## Global Constraints

- `applicationId = "mx.whitedot.audiolibros"`, título "Audiolibros". Paquetes Kotlin siguen siendo `voice.*` (no se renombran); `namespace` de módulos no cambia.
- Licencia GPL-3; CREDITS conserva Voice (Paul Woitaschek) y VoicePlus (Mistermo) y añade este fork.
- `minSdk 28`, `targetSdk 36`, `compileSdk 37` (valores actuales de `gradle/libs.versions.toml`; no bajar ni subir).
- Builds **uno a la vez** en 60super: antes de cada `./gradlew`, `free -g` debe mostrar ≥ 6 GB "available"; cerrar Libation GUI, Zen y Chrome si no. `~/.gradle/gradle.properties`: `org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g`, `kotlin.daemon.jvmargs=-Xmx2g`. Nunca dos builds Gradle/Flutter en paralelo. Al terminar una sesión de build: `./gradlew --stop`.
- Toolchain JDK 21: `export JAVA_HOME=/usr/lib/jvm/java-21-openjdk` antes de `./gradlew` si `java -version` no es 21.
- Formato: `./gradlew formatKotlin` antes de cada commit; `./gradlew lintKotlin` verde.
- Tests de módulo: `./gradlew :<ruta:modulo>:testDebugUnitTest --tests '<FQCN>'`; suite completa: `./gradlew voiceUnitTest`.
- Nombres de archivo descargados = nombre exacto del servidor (decodificado de la URL), tamaño exacto; es lo que hace coincidir `syncKey` entre dispositivos.
- Sidecar: `<baseUrl>/<syncPath>/<perfil>/sync-<deviceId>.json`; `<baseUrl>/<libraryPath>/` es solo lectura. Defaults `libraryPath = "audiolibros"`, `syncPath = "sync"`.
- Servidor en hp: solo IPs `100.123.45.30` y `192.168.1.250`, nunca `0.0.0.0`; basic auth obligatoria; sin sudo (el usuario está en el grupo `docker`; usar `ssh hp '...'`).
- Commits: Conventional Commits en inglés, cuerpo solo si el porqué no es obvio, trailer `Co-Authored-By: Claude Fable 5.1 <noreply@anthropic.com>`. El hook `barrida-guard.py` corre en cada `git commit` de código: seguir la skill `barrida` (suposición → clase → estado real → qué queda afuera).
- Strings nuevos: inglés en `core/strings/src/main/res/values/strings.xml` y español en `values-es/strings.xml`, prefijo `remote_`, `profile_` o `sync_`.

## Review Focus

Cinco entradas que el spec implica y ninguna prueba de tarea cubría; cada una tiene su test añadido en la tarea indicada.

1. **Nombres con acentos, corchetes y espacios** (Libation: `El túnel [B0DNNQXDDM]/El túnel [B0DNNQXDDM].m4b`). El `href` del PROPFIND llega percent-encoded en UTF-8; el archivo local debe quedar con el nombre exacto decodificado o el `syncKey` no coincide. → Tarea 5 (`MultiStatusParser`) y Tarea 7 (`FileDownloader`).
2. **Descarga interrumpida** (app matada, red caída a mitad de 1 GB). Debe reanudar desde el `.part` con `Range` y verificar tamaño final; un tamaño distinto no se da por bueno. → Tarea 7.
3. **Sidecar a medio escribir o escrito a la vez por dos teléfonos del mismo perfil.** Un JSON inválido se ignora sin romper la sync de los demás; un PUT fallido deja estado "pendiente" y se reintenta en la próxima sync. → Tarea 9b.
4. **Credencial equivocada o servidor caído al refrescar.** Se informa `Unauthorized`/`Unreachable`, no se borran los libros remotos ya conocidos ni las descargas. → Tarea 6.
5. **Reloj desfasado en un dispositivo.** Un `playedAt` futuro ganaría para siempre; se ignora cualquier `playedAt` más de 24 h en el futuro respecto al reloj local. → Tarea 9a.

---

### Task 1: Rebrand, repo propio y build base

**Files:**
- Modify: `app/build.gradle.kts:41-44` (applicationId, versionName, versionCode)
- Modify: `core/ui/src/main/res/values/donottranslate.xml:3`, `core/ui/src/debug/res/values/donottranslate.xml:3`, `core/common/src/debug/res/values/donottranslate.xml:3`
- Modify: `fastlane/metadata/android/en-US/title.txt`, `README.md` (cabecera), `CREDITS.md` (sección nueva "Audiolibros"), `app/src/main/res/xml/shortcuts.xml` (labels si nombran VoicePlus)
- Modify: `core/data/impl/src/main/kotlin/voice/core/data/store/snapshot/BackupFileNames.kt` y su test `core/data/impl/src/test/kotlin/voice/core/data/store/snapshot/BackupFileNamesTest.kt` (prefijo de archivo `VoicePlus` → `Audiolibros`)

**Interfaces:**
- Produces: repo `~/projects/audiolibros` (rama `main`, remotes `origin` = `hp:git/audiolibros.git`, `voiceplus`, `voice`), build `libreDebug` instalable, `voiceUnitTest` verde como línea base.

- [ ] **Step 1: Mover y completar el repo**

```bash
mv ~/projects/foss-apps/VoicePlus ~/projects/audiolibros && cd ~/projects/audiolibros
git tag -d upstream-main upstream-26.2.4 2>/dev/null; rm -f .git/shallow.lock
git remote rename origin voiceplus && git fetch --unshallow voiceplus
git remote add voice https://github.com/PaulWoitaschek/Voice.git
ssh hp 'git init -q --bare git/audiolibros.git' && git remote add origin hp:git/audiolibros.git
git branch -M main && git push -u origin main
```
Esperado: `git remote -v` lista `origin`, `voiceplus`, `voice`; `git rev-list --count HEAD` > 100 (ya no es shallow).

- [ ] **Step 2: Preparar Gradle y memoria**

Añadir a `~/.gradle/gradle.properties` las dos líneas de jvmargs de Global Constraints. Run: `free -g | awk '/Mem/ {print $7}'` → Esperado: ≥ 6. Si no, cerrar Libation/Zen/Chrome y repetir.

- [ ] **Step 3: Build de referencia antes de tocar nada**

Run: `export JAVA_HOME=/usr/lib/jvm/java-21-openjdk; ./gradlew :app:assembleLibreDebug`
Esperado: `BUILD SUCCESSFUL`, APK en `app/build/outputs/apk/libre/debug/`. Si falla por SDK faltante, instalar con `~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager` lo que pida el error.

- [ ] **Step 4: Cambiar el test del nombre de respaldo**

En `BackupFileNamesTest.kt` sustituir el prefijo esperado `VoicePlus` por `Audiolibros` en cada aserción. Run: `./gradlew :core:data:impl:testDebugUnitTest --tests 'voice.core.data.store.snapshot.BackupFileNamesTest'` → Esperado: FAIL (prefijo viejo).

- [ ] **Step 5: Aplicar el rebrand**

`applicationId = "mx.whitedot.audiolibros"`, `versionName = "0.1.0"`, `versionCode = 1`; los tres `app_name` → `Audiolibros` / `Audiolibros [Debug]`; `title.txt` → `Audiolibros`; prefijo en `BackupFileNames.kt` → `Audiolibros`; README: primer párrafo dice que es un fork de VoicePlus con el propósito del spec §1 y enlaza al spec; CREDITS: sección "Audiolibros" con fork desde VoicePlus v1.29 (commit `45dc028`) y licencia GPL-3.

- [ ] **Step 6: Verificar**

Run: `./gradlew :core:data:impl:testDebugUnitTest --tests 'voice.core.data.store.snapshot.BackupFileNamesTest' :app:assembleLibreDebug` → Esperado: PASS y `BUILD SUCCESSFUL`. Run: `~/Android/Sdk/build-tools/36.0.0/aapt dump badging app/build/outputs/apk/libre/debug/*.apk | grep -E "package: name|application-label:"` → Esperado: `mx.whitedot.audiolibros` y `Audiolibros`.

- [ ] **Step 7: Suite completa como línea base y commit**

Run: `./gradlew voiceUnitTest lintKotlin` → Esperado: verde (anotar en el commit cualquier test que ya fallara antes del rebrand).

```bash
git add -A && git commit -m "chore: rebrand fork as Audiolibros (mx.whitedot.audiolibros)"
git push
```

---

### Task 2: Esquema de datos para sync y clips

**Files:**
- Create: `core/data/api/src/main/kotlin/voice/core/data/FileFingerprint.kt` (port de upstream `Voice/core/data/api/.../FileFingerprint.kt`)
- Create: `core/data/api/src/test/kotlin/voice/core/data/FileFingerprintTest.kt`
- Modify: `core/data/api/src/main/kotlin/voice/core/data/Bookmark.kt`
- Modify: `core/data/api/src/main/kotlin/voice/core/data/repo/BookmarkRepo.kt`, `core/data/api/src/main/kotlin/voice/core/data/repo/internals/dao/BookmarkDao.kt`, `core/data/impl/src/main/kotlin/voice/core/data/repo/BookmarkRepoImpl.kt`
- Modify: `core/data/api/src/main/kotlin/voice/core/data/ListeningEventType.kt`
- Modify: `core/data/impl/src/main/kotlin/voice/core/data/repo/internals/AppDb.kt` (VERSION 70→71, `AutoMigration(from = 70, to = 71)`)
- Modify: `core/data/api/src/main/kotlin/voice/core/data/folders/AudiobookFolders.kt` + `core/data/impl/.../folders/AudiobookFoldersImpl.kt` (`withoutAccess()`)
- Test: `core/data/impl/src/test/kotlin/voice/core/data/repo/BookmarkRepoImplTest.kt`

**Interfaces:**
- Produces:
  - `public fun List<Chapter>.syncKey(): String?` y `public data class FileFingerprint(val name: String, val size: Long)`; `fileName()` interno resuelve esquema `file` (lastPathSegment) y `com.android.externalstorage.documents`.
  - `Bookmark` gana `@ColumnInfo(defaultValue = "Note") val kind: Kind = Kind.Note`, `val endTime: Long? = null`, `val note: String? = null`; `public enum class Kind { Note, Favorite, Quote, Revisit, Clip }`. `setBySleepTimer` se conserva tal cual.
  - `BookmarkRepo.flow(): Flow<List<Bookmark>>` y `BookmarkRepo.bookmarksFlow(book: BookContent): Flow<List<Bookmark>>` (Dao: `@Query("SELECT * FROM bookmark2") fun flow(): Flow<List<Bookmark>>` y `@Query("SELECT * FROM bookmark2 WHERE chapterId IN(:chapters)") fun flowForChapters(...)`).
  - `ListeningEventType.OtherDevice(7)`.
  - `AudiobookFolders.withoutAccess(): Flow<Map<FolderType, List<Uri>>>` (URIs configuradas que ya no tienen permiso persistido; para `file://` siempre vacío).

- [ ] **Step 1: Tests de `syncKey`**

```kotlin
class FileFingerprintTest {
  @Test fun `same names and sizes give the same key on file and saf uris`() {
    val saf = chapter("content://com.android.externalstorage.documents/tree/primary%3ALibros/document/primary%3ALibros%2FEl%20t%C3%BAnel%20%5BB0DNNQXDDM%5D%2FEl%20t%C3%BAnel%20%5BB0DNNQXDDM%5D.m4b", size = 240_123_456)
    val file = chapter("file:///storage/emulated/0/Android/data/mx.whitedot.audiolibros/files/library/src1/El%20t%C3%BAnel%20%5BB0DNNQXDDM%5D/El%20t%C3%BAnel%20%5BB0DNNQXDDM%5D.m4b", size = 240_123_456)
    listOf(saf).syncKey() shouldBe listOf(file).syncKey()
  }
  @Test fun `a zero size yields no key`() { listOf(chapter("file:///a/b.m4b", 0)).syncKey() shouldBe null }
  @Test fun `order matters`() { listOf(a, b).syncKey() shouldNotBe listOf(b, a).syncKey() }
}
```

- [ ] **Step 2: Correr y ver fallar** — Run: `./gradlew :core:data:api:testDebugUnitTest --tests 'voice.core.data.FileFingerprintTest'` → Esperado: FAIL (unresolved `syncKey`).

- [ ] **Step 3: Portar `FileFingerprint.kt`** desde upstream sin cambios de lógica (`Uri.decode` ya lo hace `lastPathSegment`; para SAF se usa `DocumentsContract.getDocumentId(...).substringAfter(':').substringAfterLast('/')`).

- [ ] **Step 4: Correr y ver pasar** — mismo comando → PASS.

- [ ] **Step 5: Test de repo para `flow()` y los campos nuevos**

```kotlin
@RunWith(AndroidJUnit4::class)
class BookmarkRepoImplTest {
  @Test fun `flow emits a clip with its range and note`() = runTest {
    repo.addBookmark(Bookmark(bookId, chapterId, title = null, time = 90_000, addedAt = now, setBySleepTimer = false, id = Bookmark.Id.random(), kind = Bookmark.Kind.Clip, endTime = 120_000, note = "la frase del túnel"))
    repo.flow().first().single() should { it.kind shouldBe Bookmark.Kind.Clip; it.endTime shouldBe 120_000; it.note shouldBe "la frase del túnel" }
  }
}
```
(Room in-memory como en `core/scanner/src/test/.../MediaScannerTest.kt`.)

- [ ] **Step 6: Correr y ver fallar** — Run: `./gradlew :core:data:impl:testDebugUnitTest --tests 'voice.core.data.repo.BookmarkRepoImplTest'` → FAIL (parámetros desconocidos).

- [ ] **Step 7: Implementar** `Bookmark` (campos + enum), `BookmarkDao.flow()/flowForChapters()`, `BookmarkRepo.flow()/bookmarksFlow()` + impl, `ListeningEventType.OtherDevice(7)`, `AppDb.VERSION = 71` con `AutoMigration(from = 70, to = 71)` (Room genera `schemas/.../71.json`; commitearlo), `withoutAccess()` en interfaz e impl (`uris - persistedUris` por tipo).

- [ ] **Step 8: Verificar** — Run: `./gradlew :core:data:api:testDebugUnitTest :core:data:impl:testDebugUnitTest` → PASS; `git status` muestra `core/data/impl/schemas/voice.core.data.repo.internals.AppDb/71.json`.

- [ ] **Step 9: Commit** — `git commit -m "feat(data): sync keys, bookmark kinds/clips, bookmark flows"` (+ trailer).

---

### Task 3: `FolderType.Downloads` con URIs `file://`

**Files:**
- Modify: `core/data/api/src/main/kotlin/voice/core/data/folders/FolderType.kt` (añadir `Downloads`)
- Modify: `core/data/impl/src/main/kotlin/voice/core/data/folders/AudiobookFoldersImpl.kt`, `AudiobookFoldersGraph.kt`, `RootAudiobookFoldersStore.kt` (nuevo qualifier `DownloadsAudiobookFoldersStore`, DataStore `"DownloadsAudiobookFolders"`)
- Modify: `core/data/impl/src/main/kotlin/voice/core/data/folders/FolderMembership.kt`
- Modify: `core/documentfile/src/main/kotlin/voice/core/documentfile/FileBasedDocumentFile.kt` (`children` omite nombres que empiezan por `.`)
- Modify: `core/scanner/src/main/kotlin/voice/core/scanner/MediaScanner.kt:21-45` (`Downloads` se trata como `Root`)
- Modify: `features/folderPicker/.../FolderTypeIcon.kt` y cualquier `when (folderType)` exhaustivo que el compilador señale (`grep -rn "FolderType\." --include=*.kt features core`)
- Create: `core/data/impl/src/main/kotlin/voice/core/data/folders/DownloadsRoot.kt`, `DownloadsFolderInitializer.kt`
- Test: `core/data/impl/src/test/kotlin/voice/core/data/folders/FolderMembershipTest.kt`, `core/scanner/src/test/kotlin/voice/core/scanner/MediaScannerTest.kt` (caso nuevo)

**Interfaces:**
- Produces:
  - `FolderType.Downloads`.
  - `@SingleIn(AppScope::class) @Inject public class DownloadsRoot(context: Context) { public val dir: File /* getExternalFilesDirs(null)[0]/library */; public fun sourceDir(sourceId: String): File; public fun urlsDir(): File; public fun ensureExists(): File }`.
  - `DownloadsFolderInitializer : AppInitializer` (`@ContributesIntoSet(AppScope::class)`): en `onAppStart` llama `ensureExists()` y, si `dir.toUri()` no está en el store de Downloads, `audiobookFolders.add(dir.toUri(), FolderType.Downloads)`.
  - `AudiobookFoldersImpl`: para `scheme == "file"` no toma/libera permisos SAF, no filtra por `persistedUris`, y `toDocumentFile` devuelve `FileBasedDocumentFile(uri.toFile())`.
  - `FolderMembership.isBookUnderFolder` para `file`: `bookPath == folderPath || bookPath.startsWith("$folderPath/")`.

- [ ] **Step 1: Test de membership**

```kotlin
class FolderMembershipTest {
  @Test fun `a file book is under its downloads folder`() {
    FolderMembership.isBookUnderFolder("file:///x/library/src1/El%20t%C3%BAnel".toUri(), "file:///x/library".toUri(), FolderType.Downloads) shouldBe true
  }
  @Test fun `a sibling folder with the same prefix is not`() {
    FolderMembership.isBookUnderFolder("file:///x/libraryArchive/a".toUri(), "file:///x/library".toUri(), FolderType.Downloads) shouldBe false
  }
}
```

- [ ] **Step 2: Correr y ver fallar** — Run: `./gradlew :core:data:impl:testDebugUnitTest --tests 'voice.core.data.folders.FolderMembershipTest'` → FAIL (no existe `Downloads` / lanza `getTreeDocumentId`).

- [ ] **Step 3: Test de scanner**

En `MediaScannerTest` añadir `downloadsFolderBooksAreScannedAndHiddenDirsSkipped`: crea `library/src1/Libro A/01.mp3`, `library/src1/Libro B.m4b`, `library/.sync/x.json`; `scan(mapOf(FolderType.Downloads to listOf(FileBasedDocumentFile(library))))`; espera 2 libros activos y ninguno llamado `.sync`. Añadir `downloadsRootGoneDeactivatesButKeepsBooks`: borrar `library/src1/Libro A` y rescan → libro A `isActive == false`, su `BookContent` sigue existiendo.

- [ ] **Step 4: Correr y ver fallar** — Run: `./gradlew :core:scanner:testDebugUnitTest --tests 'voice.core.scanner.MediaScannerTest'` → FAIL.

- [ ] **Step 5: Implementar** los cambios listados en Interfaces. `MediaScanner.scan`: `FolderType.Root, FolderType.Downloads -> files.flatMap { it.children }`. `FakeManagedFolders` del test debe aceptar `Downloads`.

- [ ] **Step 6: Verificar** — Run: `./gradlew :core:data:impl:testDebugUnitTest :core:scanner:testDebugUnitTest :app:assembleLibreDebug` → PASS / SUCCESSFUL (el `when` exhaustivo en folderPicker compila).

- [ ] **Step 7: Commit** — `git commit -m "feat(folders): Downloads folder type backed by file:// uris"`.

---

### Task 4: Servidor WebDAV en hp

**Files:**
- Create: `~/claude-sync/tools/audiolibros-webdav/docker-compose.yml`, `~/claude-sync/tools/audiolibros-webdav/config.yml.example`, `~/claude-sync/tools/audiolibros-webdav/README.md`, `~/claude-sync/tools/audiolibros-webdav/deploy.sh`
- En hp: `~/srv/audiolibros-webdav/config.yml` (con la contraseña real, `chmod 600`), `~/audiolibros/` (ya existe, 18 libros), `~/audiolibros-sync/` (nueva, raíz de `/sync`)

**Interfaces:**
- Produces: WebDAV en `http://100.123.45.30:5010/` y `http://192.168.1.250:5010/` con usuario `casa`; `/audiolibros/` solo lectura, `/sync/` lectura-escritura. Credencial anotada por el usuario (no en git, no en memoria de Claude).

- [ ] **Step 1: Escribir compose y config**

`docker-compose.yml`: imagen `hacdias/webdav:latest` (fijar el tag concreto que `docker pull` resuelva ese día), `ports: ["100.123.45.30:5010:6060", "192.168.1.250:5010:6060"]`, volúmenes `~/audiolibros:/data/audiolibros:ro`, `~/audiolibros-sync:/data/sync`, `./config.yml:/config.yml:ro`, `restart: unless-stopped`. `config.yml.example` (formato de hacdias/webdav v5, verificar en su README): `directory: /data`, `permissions: none`, `users: [{username: casa, password: "{bcrypt}...", permissions: R, rules: [{path: /sync, permissions: CRUD}]}]`. `deploy.sh`: `rsync` de la carpeta a `hp:~/srv/audiolibros-webdav/` sin pisar `config.yml`, luego `ssh hp 'cd ~/srv/audiolibros-webdav && docker compose up -d'`.

- [ ] **Step 2: Desplegar**

Run: `bash ~/claude-sync/tools/audiolibros-webdav/deploy.sh` (el usuario crea `config.yml` desde el example con su contraseña; `ssh hp 'mkdir -p ~/audiolibros-sync'`). Esperado: `docker ps` en hp muestra el contenedor `Up`.

- [ ] **Step 3: Verificar desde 60super**

```bash
curl -s -o /dev/null -w '%{http_code}\n' http://100.123.45.30:5010/audiolibros/            # 401
curl -s -u casa:PASS -X PROPFIND -H 'Depth: 1' http://100.123.45.30:5010/audiolibros/ | grep -c '<D:href>'   # 19 (raíz + 18)
curl -s -u casa:PASS -X PUT --data '{}' http://100.123.45.30:5010/audiolibros/x.json -o /dev/null -w '%{http_code}\n'   # 403
curl -s -u casa:PASS -X MKCOL http://100.123.45.30:5010/sync/prueba/ -w '%{http_code}\n'   # 201
curl -s -u casa:PASS -X PUT --data '{}' http://100.123.45.30:5010/sync/prueba/sync-t.json -w '%{http_code}\n'   # 201
ssh hp 'ss -ltn | grep 5010'   # solo las dos IPs, nada en 0.0.0.0
```
Limpiar `sync/prueba/` después.

- [ ] **Step 4: Commit en claude-sync** — `cd ~/claude-sync && git add tools/audiolibros-webdav && git commit -m "feat(tools): WebDAV server for Audiolibros on hp"` y `scripts/sync.sh`.

---

### Task 5: Módulo `core/remote` — cliente WebDAV

**Files:**
- Create: `core/remote/build.gradle.kts` (plugins `voice.library`, `kotlin.serialization`, `metro`; deps `projects.core.data.api`, `projects.core.common`, `projects.core.logging.api`, `libs.okhttp`, `libs.okhttp.core`, `libs.serialization.json`; test `libs.okhttp.mockwebserver`)
- Modify: `settings.gradle.kts` (`include(":core:remote")`), `gradle/libs.versions.toml` (`okhttp-core = "com.squareup.okhttp3:okhttp:5.5.0"`, `okhttp-mockwebserver = "com.squareup.okhttp3:mockwebserver3:5.5.0"`), `app/build.gradle.kts` (`implementation(projects.core.remote)`)
- Create: `core/remote/src/main/kotlin/voice/core/remote/webdav/WebDavCredentials.kt`, `DavEntry.kt`, `MultiStatusParser.kt`, `WebDavClient.kt`, `ProbeResult.kt`
- Create: `core/remote/src/main/kotlin/voice/core/remote/RemoteNames.kt`
- Create: `core/remote/src/main/kotlin/voice/core/remote/di/RemoteGraph.kt` (provee `WebDavClient` como `@SingleIn(AppScope::class)` reutilizando el `OkHttpClient` que ya provee `features/cover/.../CoverModule.kt`; si el grafo no lo expone a este módulo, mover ese `@Provides` a `core/remote` y que `features/cover` dependa de él)
- Test: `core/remote/src/test/kotlin/voice/core/remote/webdav/MultiStatusParserTest.kt`, `WebDavClientTest.kt`, `core/remote/src/test/kotlin/voice/core/remote/RemoteNamesTest.kt`

**Interfaces:**
- Produces:
  - `data class WebDavCredentials(val username: String, val password: String)`
  - `data class DavEntry(val url: HttpUrl, val name: String, val isCollection: Boolean, val sizeBytes: Long?, val modifiedAt: Instant?)` — `name` ya decodificado (`El túnel [B0DNNQXDDM]`).
  - `internal object MultiStatusParser { fun parse(xml: String, requestUrl: HttpUrl): List<DavEntry> }` — excluye la entrada igual a `requestUrl`; tolera prefijos `D:`/`d:`/sin prefijo; `getlastmodified` RFC 1123.
  - `class WebDavClient(private val okHttpClient: OkHttpClient)`:
    - `suspend fun list(url: HttpUrl, credentials: WebDavCredentials?): List<DavEntry>` (PROPFIND, `Depth: 1`)
    - `suspend fun probe(url: HttpUrl, credentials: WebDavCredentials?): ProbeResult`
    - `suspend fun get(url: HttpUrl, credentials: WebDavCredentials?, fromByte: Long = 0): Response` (añade `Range: bytes=<fromByte>-` si > 0; el llamador cierra)
    - `suspend fun getText(url: HttpUrl, credentials: WebDavCredentials?): String?` (404 → null)
    - `suspend fun put(url: HttpUrl, credentials: WebDavCredentials?, bytes: ByteArray, contentType: String = "application/json")` (2xx o lanza `WebDavException(code)`)
    - `suspend fun mkcol(url: HttpUrl, credentials: WebDavCredentials?)` (201 o 405 = ok)
  - `sealed interface ProbeResult { data class Ok(val entries: Int) : ProbeResult; data object Unauthorized : ProbeResult; data object NotFound : ProbeResult; data class Unreachable(val message: String) : ProbeResult }`
  - `class WebDavException(val code: Int, message: String) : IOException`
  - `object RemoteNames { fun displayName(folderName: String): String }` — quita solo el último ` [...]` final: `El túnel [B0DNNQXDDM]` → `El túnel`; `La tregua [The Truce] [8420438502]` → `La tregua [The Truce]`; sin corchetes queda igual.

- [ ] **Step 1: Tests del parser y de nombres**

```kotlin
class MultiStatusParserTest {
  @Test fun `decodes utf8 percent encoded names and sizes`() {
    val entries = MultiStatusParser.parse(SAMPLE_HACDIAS_MULTISTATUS, "http://h:5010/audiolibros/".toHttpUrl())
    entries.map { it.name } shouldContainExactly listOf("El túnel [B0DNNQXDDM]", "Settle Down [B0H61TDR8Q]")
    entries.first().isCollection shouldBe true
  }
  @Test fun `skips the requested collection itself`()
  @Test fun `reads getcontentlength and getlastmodified`() // 240123456, Instant.parse("2026-10-18T22:40:11Z")
}
class RemoteNamesTest {
  @Test fun `strips only the trailing bracket group`() {
    RemoteNames.displayName("La tregua [The Truce] [8420438502]") shouldBe "La tregua [The Truce]"
    RemoteNames.displayName("El túnel [B0DNNQXDDM]") shouldBe "El túnel"
    RemoteNames.displayName("Sin corchetes") shouldBe "Sin corchetes"
  }
}
```
`SAMPLE_HACDIAS_MULTISTATUS` = la respuesta real de la Tarea 4 recortada a dos entradas (guardarla como `src/test/resources/multistatus-hacdias.xml`).

- [ ] **Step 2: Correr y ver fallar** — Run: `./gradlew :core:remote:testDebugUnitTest` → FAIL (módulo recién creado sin clases).

- [ ] **Step 3: Implementar `MultiStatusParser` (XmlPullParser de Android) y `RemoteNames`.**

- [ ] **Step 4: Correr y ver pasar** → PASS.

- [ ] **Step 5: Tests del cliente con MockWebServer**

```kotlin
class WebDavClientTest {
  @Test fun `probe returns Unauthorized on 401 and sends basic auth when given`()
  @Test fun `list sends PROPFIND with Depth 1`()        // recorded request method/header
  @Test fun `get from byte adds a Range header`()        // fromByte = 1000 → "bytes=1000-"
  @Test fun `put throws WebDavException on 403`()
  @Test fun `mkcol treats 405 as already existing`()
}
```

- [ ] **Step 6: Correr y ver fallar → implementar `WebDavClient` y `ProbeResult` → correr y ver pasar.**

- [ ] **Step 7: Build del app con el módulo incluido** — Run: `./gradlew :app:assembleLibreDebug` → SUCCESSFUL.

- [ ] **Step 8: Commit** — `git commit -m "feat(remote): minimal WebDAV client and multistatus parser"`.

---

### Task 6: Fuentes remotas y crawler de biblioteca

**Files:**
- Create: `core/data/api/src/main/kotlin/voice/core/data/remote/RemoteSource.kt`, `RemoteBook.kt`, `RemoteFile.kt`, `DownloadState.kt`
- Create: `core/data/api/src/main/kotlin/voice/core/data/repo/RemoteSourceRepo.kt`, `RemoteBookRepo.kt`, `core/data/api/src/main/kotlin/voice/core/data/repo/internals/dao/RemoteDao.kt`
- Create: `core/data/impl/src/main/kotlin/voice/core/data/repo/RemoteSourceRepoImpl.kt`, `RemoteBookRepoImpl.kt`
- Modify: `core/data/impl/.../AppDb.kt` (entidades `RemoteSource`, `RemoteBook`; VERSION 72; `AutoMigration(71, 72)`), `Converters.kt` (`List<RemoteFile>` ↔ JSON)
- Create: `core/data/api/src/main/kotlin/voice/core/data/store/StoreQualifiers.kt` (+ `@RemoteCredentialStore`), `core/data/impl/.../store/StoreModule.kt` (DataStore `Map<String, String>` en `context.noBackupFilesDir`, fileName `remoteCredentials`)
- Create: `core/remote/src/main/kotlin/voice/core/remote/RemoteCredentials.kt`, `RemoteLibraryCrawler.kt`, `RemoteLibraryRefresher.kt`
- Test: `core/remote/src/test/kotlin/voice/core/remote/RemoteLibraryCrawlerTest.kt`, `RemoteLibraryRefresherTest.kt`

**Interfaces:**
- Consumes: `WebDavClient`, `DavEntry`, `RemoteNames`, `SupportedAudioFormats` (`voice.core.data`).
- Produces:
  - `@Entity(tableName = "remote_source") data class RemoteSource(@PrimaryKey val id: String, val label: String, val baseUrl: String, val username: String?, val libraryPath: String = "audiolibros", val syncPath: String = "sync", val addedAt: Instant)` + `fun libraryUrl(): HttpUrl`, `fun syncUrl(): HttpUrl`.
  - `@Entity(tableName = "remote_book", primaryKeys = ["sourceId", "relativePath"]) data class RemoteBook(val sourceId: String, val relativePath: String, val displayName: String, val files: List<RemoteFile>, val coverPath: String?, val state: DownloadState = DownloadState.NotDownloaded, val bookId: BookId? = null, val seenAt: Instant)`; `relativePath` = nombre de carpeta (libro-carpeta) o nombre de archivo (libro de un archivo), sin codificar.
  - `@Serializable data class RemoteFile(val name: String, val sizeBytes: Long, val modifiedAt: Long?)`
  - `enum class DownloadState { NotDownloaded, Queued, Downloading, Downloaded, Failed }`
  - `interface RemoteSourceRepo { fun flow(): Flow<List<RemoteSource>>; suspend fun all(): List<RemoteSource>; suspend fun get(id: String): RemoteSource?; suspend fun put(source: RemoteSource); suspend fun delete(id: String) }`
  - `interface RemoteBookRepo { fun flow(sourceId: String? = null): Flow<List<RemoteBook>>; suspend fun get(sourceId: String, relativePath: String): RemoteBook?; suspend fun replaceAll(sourceId: String, books: List<RemoteBook>); suspend fun setState(sourceId: String, relativePath: String, state: DownloadState, bookId: BookId? = null) }` — `replaceAll` conserva `state` y `bookId` de las claves ya existentes y borra las que desaparecieron **solo** si no están `Downloaded`.
  - `class RemoteCredentials(@RemoteCredentialStore store: DataStore<Map<String, String>>) { suspend fun get(sourceId: String): WebDavCredentials?; suspend fun set(sourceId: String, username: String, password: String); suspend fun clear(sourceId: String) }`
  - `class RemoteLibraryCrawler(client: WebDavClient) { suspend fun crawl(source: RemoteSource, credentials: WebDavCredentials?): List<RemoteBook> }` — lista `libraryUrl()`; cada colección se lista a su vez: archivos de audio → `files`, primera imagen (`jpg/jpeg/png/webp`) → `coverPath`; colecciones sin audio se omiten; archivos de audio en la raíz → libro de un archivo. Nombres `.`-ocultos se omiten.
  - `class RemoteLibraryRefresher(sources: RemoteSourceRepo, books: RemoteBookRepo, crawler: RemoteLibraryCrawler, credentials: RemoteCredentials, clock: Clock) { suspend fun refresh(sourceId: String): RefreshResult }`; `sealed interface RefreshResult { data class Ok(val books: Int) : RefreshResult; data object Unauthorized : RefreshResult; data class Unreachable(val message: String) : RefreshResult }` — en `Unauthorized`/`Unreachable` **no** toca `RemoteBookRepo`.

- [ ] **Step 1: Tests del crawler**

```kotlin
class RemoteLibraryCrawlerTest {  // MockWebServer con dos PROPFIND encadenados
  @Test fun `a folder with an m4b becomes a book with one file and the cover`()  // files.single().sizeBytes shouldBe 240123456; coverPath shouldBe "cover.jpg"
  @Test fun `a top level audio file is a single file book`()                    // relativePath == "Suelto.mp3"
  @Test fun `folders without audio and hidden entries are skipped`()
  @Test fun `display name drops the asin suffix`()                              // "El túnel"
}
```

- [ ] **Step 2: Correr y ver fallar → implementar entidades, repos, DAO, converters, migración, `RemoteCredentials`, `RemoteLibraryCrawler` → correr y ver pasar.**
Run: `./gradlew :core:remote:testDebugUnitTest --tests 'voice.core.remote.RemoteLibraryCrawlerTest'`.

- [ ] **Step 3: Tests del refresher (Review Focus 4)**

```kotlin
class RemoteLibraryRefresherTest {
  @Test fun `unauthorized keeps the known books untouched`()   // repo mock: coVerify(exactly = 0) { books.replaceAll(any(), any()) }
  @Test fun `ok replaces the list but keeps downloaded state`() // libro previo Downloaded sigue Downloaded tras replaceAll
}
```
Para el segundo, `RemoteBookRepoImplTest` en `core/data/impl` con Room en memoria: `replaceAll` conserva `state`/`bookId` y no borra `Downloaded` ausentes.

- [ ] **Step 4: Correr y ver fallar → implementar `RemoteLibraryRefresher` y la lógica de `replaceAll` → correr y ver pasar.**

- [ ] **Step 5: Verificar** — Run: `./gradlew :core:remote:testDebugUnitTest :core:data:impl:testDebugUnitTest :app:assembleLibreDebug` → PASS; schema `72.json` en git.

- [ ] **Step 6: Commit** — `git commit -m "feat(remote): remote sources, library crawler and refresher"`.

---

### Task 7: Descargador con reanudación y WorkManager

**Files:**
- Modify: `gradle/libs.versions.toml` (`work-runtime = "androidx.work:work-runtime-ktx:<2.10.x estable más reciente>"`), `core/remote/build.gradle.kts` (+ `libs.work.runtime`, `projects.core.scanner`), `app/src/main/AndroidManifest.xml` (`FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS` si falta)
- Create: `core/remote/src/main/kotlin/voice/core/remote/download/FileDownloader.kt`, `BookDownloadWorker.kt`, `DownloadScheduler.kt`, `DownloadRemover.kt`, `DownloadProgress.kt`
- Create: `core/data/api/.../store/StoreQualifiers.kt` (+ `@DownloadsOnlyUnmeteredStore`), `StoreModule.kt` (Boolean, default `true`, fileName `downloadsOnlyUnmetered`)
- Test: `core/remote/src/test/kotlin/voice/core/remote/download/FileDownloaderTest.kt`, `DownloadSchedulerTest.kt`

**Interfaces:**
- Consumes: `WebDavClient.get`, `DownloadsRoot` (Tarea 3), `RemoteBookRepo`, `RemoteCredentials`, `MediaScanTrigger.scan(restartIfScanning = true)` (`voice.core.scanner`).
- Produces:
  - `class FileDownloader(client: WebDavClient) { suspend fun download(url: HttpUrl, credentials: WebDavCredentials?, target: File, expectedSize: Long?, onProgress: (bytes: Long) -> Unit = {}) }` — escribe en `File(target.path + ".part")`; si existe, reanuda con `fromByte = part.length()` (si el servidor contesta 200 en vez de 206, trunca y empieza de cero); al terminar, si `expectedSize != null && part.length() != expectedSize` lanza `SizeMismatchException(expected, actual)` y conserva el `.part`; si coincide, `renameTo(target)`.
  - `class SizeMismatchException(val expected: Long, val actual: Long) : IOException`
  - `class BookDownloadWorker(...) : CoroutineWorker` — foreground `FOREGROUND_SERVICE_TYPE_DATA_SYNC`, input `sourceId`, `relativePath`; carpeta destino `downloadsRoot.sourceDir(sourceId)/relativePath` (libro-carpeta) o el archivo directo bajo `sourceDir(sourceId)` (libro de un archivo); descarga cada `RemoteFile` con `FileDownloader`; estados `Downloading` → `Downloaded` (con `bookId = BookId(destino.toUri())`) o `Failed`; al final `mediaScanTrigger.scan(restartIfScanning = true)`. Reintentos: `Result.retry()` en `IOException` hasta 3 veces.
  - `class DownloadScheduler(workManager: WorkManager, @DownloadsOnlyUnmeteredStore onlyUnmetered: DataStore<Boolean>, books: RemoteBookRepo) { suspend fun enqueue(sourceId: String, relativePath: String); suspend fun cancel(sourceId: String, relativePath: String); fun workName(sourceId: String, relativePath: String): String = "download:$sourceId:$relativePath" }` — `ExistingWorkPolicy.KEEP`, constraint `UNMETERED` si el store es `true`, si no `CONNECTED`; marca `Queued` al encolar.
  - `class DownloadRemover(downloadsRoot: DownloadsRoot, books: RemoteBookRepo, mediaScanTrigger: MediaScanTrigger) { suspend fun remove(sourceId: String, relativePath: String) }` — borra archivos, estado `NotDownloaded` con `bookId = null`, rescan (el libro queda inactivo, su `BookContent` y progreso se conservan).
  - `data class DownloadProgress(val sourceId: String, val relativePath: String, val bytes: Long, val total: Long)` publicado vía `setProgress` del worker.

- [ ] **Step 1: Tests del descargador (Review Focus 1 y 2)**

```kotlin
class FileDownloaderTest {   // MockWebServer
  @Test fun `writes the exact bytes to a file with the decoded name`()   // target "El túnel [B0DNNQXDDM].m4b" existe, length == body size
  @Test fun `resumes from the part file with a Range header`()           // .part de 1000 bytes → request header "bytes=1000-"; servidor 206 con el resto; archivo final completo
  @Test fun `restarts when the server ignores the range`()               // 200 completo → archivo final == body, sin duplicar
  @Test fun `keeps the part and throws on size mismatch`()                // expectedSize = body+1 → SizeMismatchException, .part existe, target no
}
```

- [ ] **Step 2: Correr y ver fallar** — Run: `./gradlew :core:remote:testDebugUnitTest --tests 'voice.core.remote.download.FileDownloaderTest'` → FAIL.

- [ ] **Step 3: Implementar `FileDownloader` y `SizeMismatchException`.** Copia en bloques de 256 KiB, `onProgress` por bloque.

- [ ] **Step 4: Correr y ver pasar.**

- [ ] **Step 5: Test del scheduler**

```kotlin
@RunWith(AndroidJUnit4::class)
class DownloadSchedulerTest {   // WorkManagerTestInitHelper (androidx.work:work-testing) o WorkManager mock
  @Test fun `enqueue uses unmetered constraint by default and marks Queued`()
  @Test fun `enqueue uses connected constraint when wifi only is off`()
}
```

- [ ] **Step 6: Correr y ver fallar → implementar `DownloadScheduler`, `BookDownloadWorker`, `DownloadRemover`, el store y el manifiesto → correr y ver pasar.**

- [ ] **Step 7: Verificar** — Run: `./gradlew :core:remote:testDebugUnitTest :app:assembleLibreDebug` → PASS.

- [ ] **Step 8: Commit** — `git commit -m "feat(remote): resumable downloads via WorkManager"`.

---

### Task 8: Importar desde URL directa (archivo o zip)

**Files:**
- Create: `core/remote/src/main/kotlin/voice/core/remote/url/DirectUrlImporter.kt`, `FileNames.kt`, `ZipExtractor.kt`
- Test: `core/remote/src/test/kotlin/voice/core/remote/url/FileNamesTest.kt`, `ZipExtractorTest.kt`, `DirectUrlImporterTest.kt`

**Interfaces:**
- Consumes: `FileDownloader` (con `credentials = null`; para URLs no-WebDAV `WebDavClient.get` es un GET normal), `DownloadsRoot.urlsDir()`, `MediaScanTrigger`.
- Produces:
  - `object FileNames { fun fromResponse(url: HttpUrl, contentDisposition: String?): String }` — `filename*=UTF-8''...` > `filename="..."` > último segmento decodificado; sin extensión de audio ni `.zip` → lanza `UnsupportedFileException`.
  - `object ZipExtractor { fun extractAudio(zip: File, into: File): List<File> }` — solo extensiones de `SupportedAudioFormats` e imágenes; ignora rutas con `..` y entradas ocultas; aplana a `into/` conservando el nombre del archivo.
  - `class DirectUrlImporter(client: WebDavClient, downloader: FileDownloader, downloadsRoot: DownloadsRoot, mediaScanTrigger: MediaScanTrigger) { suspend fun import(url: HttpUrl): File }` — destino `urlsDir()/<nombre sin extensión>/<nombre>`; si es zip, extrae en esa carpeta y borra el zip; devuelve la carpeta del libro; `expectedSize` = `Content-Length` si viene; dispara rescan. Se ejecuta dentro de un `BookDownloadWorker` hermano (`UrlImportWorker`) con la misma notificación foreground.

- [ ] **Step 1: Tests**

```kotlin
class FileNamesTest {
  @Test fun `prefers rfc5987 filename star`()   // "attachment; filename*=UTF-8''El%20t%C3%BAnel.m4b" → "El túnel.m4b"
  @Test fun `falls back to the last path segment`()  // http://x/a/b/Libro.mp3 → "Libro.mp3"
  @Test fun `rejects unknown extensions`()      // "x.exe" → UnsupportedFileException
}
class ZipExtractorTest {
  @Test fun `extracts only audio and images flat and skips traversal`()  // zip con "01.mp3", "sub/02.mp3", "../evil.mp3", "notas.txt", ".DS_Store" → ["01.mp3","02.mp3"]
}
class DirectUrlImporterTest {
  @Test fun `an m4b url lands in urls dir under its own folder and triggers a scan`()
}
```

- [ ] **Step 2: Correr y ver fallar** — Run: `./gradlew :core:remote:testDebugUnitTest --tests 'voice.core.remote.url.*'` → FAIL.

- [ ] **Step 3: Implementar `FileNames`, `ZipExtractor`, `DirectUrlImporter` y `UrlImportWorker`.**

- [ ] **Step 4: Correr y ver pasar** — mismo comando → PASS.

- [ ] **Step 5: Commit** — `git commit -m "feat(remote): import audiobooks from a direct url or zip"`.

---

### Task 9a: Portar `core/foldersync` (carpetas SAF) a VoicePlus

**Files:**
- Create: `core/foldersync/` copiando `~/projects/foss-apps/Voice/core/foldersync/` completo (main + test), luego adaptar.
- Modify: `settings.gradle.kts` (`include(":core:foldersync")`), `app/build.gradle.kts` (`implementation(projects.core.foldersync)`)
- Modify (adaptación): `core/foldersync/src/main/kotlin/voice/core/foldersync/SyncFile.kt`, `SyncedBooks.kt`, `FolderSync.kt`, `Positions.kt`, `SyncFiles.kt`; tests `FolderSyncTest.kt`, `PositionsTest.kt`, `SyncedBooksTest.kt`, `MemoryBookmarkRepo.kt`

**Interfaces:**
- Consumes: `syncKey()`, `Bookmark.kind/endTime/note`, `BookmarkRepo.flow()`, `ListeningEventType.OtherDevice` (Tarea 2); `BookContent.name/nameOverridden`; `PlayerController.setPosition(time, id, tag)`.
- Produces:
  - Módulo compila contra VoicePlus. Formato de archivo (kotlinx.serialization, `ignoreUnknownKeys`, `coerceInputValues`):
    - `SyncFile(val label: String? = null, val books: Map<String, SyncedBook>)` — `label` = etiqueta legible del dispositivo.
    - `SyncedBookmark(file, time, title, kind: Bookmark.Kind = Note, endTime: Long? = null, note: String? = null, addedAt, changedAt)`.
    - Claves de bookmark: `java.util.UUID` serializado como texto canónico con `object UuidAsString : KSerializer<UUID>` (compatible con el `Uuid` de upstream).
  - Nombre custom: exportar `SyncedText(value = name, changedAt)` solo cuando `nameOverridden == true`; al tomar un nombre: `copy(name = value, nameOverridden = true)`; `value == null` → `copy(nameOverridden = false)` + `mediaScanTrigger.scan(forceReParse = true)`.
  - `Book.positionFrom(remote: SyncedPlace, now: Long): TakenOverPosition?` — además de la regla upstream, devuelve `null` si `remote.playedAt > now + 24h` (Review Focus 5).
  - `PlayerController.setPosition(time, id, tag = ListeningEventType.OtherDevice)` en el take-over.

- [ ] **Step 1: Copiar y hacer compilar los tests portados** — Run: `./gradlew :core:foldersync:testDebugUnitTest` → FAIL de compilación; corregir uno a uno los deltas listados en el spec §5 hasta que compile. No cambiar la semántica de los tests upstream salvo por los nombres de API.

- [ ] **Step 2: Test nuevo de desfase de reloj**

```kotlin
// PositionsTest
@Test fun `a place from the far future is ignored`() {
  book.positionFrom(SyncedPlace(file = 0, position = 5_000, speed = 1f, playedAt = now + 25.hours.inWholeMilliseconds), now) shouldBe null
}
@Test fun `a place one hour ahead is taken`()   // now + 1h → no null
```

- [ ] **Step 3: Test nuevo de clips en el sidecar**

```kotlin
// SyncedBooksTest
@Test fun `a clip keeps its range and note through encode and decode`() {
  val file = SyncFile(books = mapOf("k" to SyncedBook(bookmarks = mapOf(id to SyncedBookmark(file = 0, time = 90_000, title = null, kind = Bookmark.Kind.Clip, endTime = 120_000, note = "n", addedAt = 1, changedAt = 1)))))
  parseSyncFile(file.encode()) shouldBe file
}
@Test fun `an unknown kind reads as Note`()   // texto con "kind":"Hologram" → Note
```

- [ ] **Step 4: Correr y ver fallar → implementar → correr y ver pasar.** Run: `./gradlew :core:foldersync:testDebugUnitTest`.

- [ ] **Step 5: Build** — `./gradlew :app:assembleLibreDebug` → SUCCESSFUL (el `FolderSyncInitializer` entra por `@ContributesIntoSet`).

- [ ] **Step 6: Commit** — `git commit -m "feat(sync): port Voice folder sync with clips and clock-skew guard"`.

---

### Task 9b: `SyncStore` WebDAV por perfil

**Files:**
- Create: `core/foldersync/src/main/kotlin/voice/core/foldersync/SyncScope.kt`, `SyncStore.kt`, `SafSyncStore.kt` (renombrar la clase `SyncFiles` upstream), `WebDavSyncStore.kt`, `SyncStatus.kt`, `ProfileDirectory.kt`
- Modify: `FolderSync.kt` (itera `SyncScope`s; libros del scope remoto = todos los de `FolderType.Downloads` con `syncKey`), `core/foldersync/build.gradle.kts` (+ `projects.core.remote`)
- Create: `core/data/api/.../store/StoreQualifiers.kt` (+ `@ProfileStore`, `@DeviceLabelStore`), `StoreModule.kt` (`DataStore<String?>` fileName `profile`, default `null`; `DataStore<String>` fileName `deviceLabel`, default `Build.MODEL`)
- Test: `core/foldersync/src/test/kotlin/voice/core/foldersync/WebDavSyncStoreTest.kt`, `ProfileDirectoryTest.kt`, `FolderSyncTest.kt` (casos nuevos)

**Interfaces:**
- Consumes: `WebDavClient`, `RemoteSourceRepo`, `RemoteCredentials`, `AudiobookFolders.all()`.
- Produces:
  - `sealed interface SyncScope { data class Folder(val uri: Uri) : SyncScope; data class Remote(val sourceId: String, val profile: String) : SyncScope }`
  - `interface SyncStore { suspend fun canWrite(scope: SyncScope): Boolean; suspend fun read(scope: SyncScope): Map<String, SyncFile>?; suspend fun write(scope: SyncScope, name: String, file: SyncFile) }` — `read` devuelve `null` si el scope no responde (IO/401), mapa vacío si no hay archivos; archivos que no parsean se omiten.
  - `SafSyncStore` = código upstream para `SyncScope.Folder`.
  - `class WebDavSyncStore(client: WebDavClient, sources: RemoteSourceRepo, credentials: RemoteCredentials) : SyncStore` — URL `source.syncUrl()/<profile>/`; `write` hace `mkcol` del perfil y `put` del archivo; `read` lista con PROPFIND y hace `getText` de cada `sync-*.json`.
  - `class ProfileDirectory(client: WebDavClient, sources: RemoteSourceRepo, credentials: RemoteCredentials) { suspend fun list(sourceId: String): List<String>; suspend fun create(sourceId: String, name: String) }` — perfiles = colecciones bajo `syncUrl()`; `name` válido: 1–40 chars sin `/`.
  - `data class SyncStatus(val scope: SyncScope, val lastSuccessAt: Instant?, val lastError: String?, val pending: Boolean)`; `FolderSync.status: StateFlow<Map<SyncScope, SyncStatus>>`.
  - `FolderSync.sync()` recorre: cada carpeta SAF (`SyncScope.Folder`) y, si `@ProfileStore` no es `null`, un `SyncScope.Remote(source.id, profile)` por cada `RemoteSource`; para el remoto, los libros con clave son los de `FolderType.Downloads`. Un `write` que lanza deja `pending = true` y `lastError`; el siguiente `sync()` reintenta.
  - `FolderSync.requestSync()` y `FolderSync.status` pasan a `public` (los usa `features/remoteLibrary`).
  - `SyncFile.label` que escribe este dispositivo = `"$profile · $deviceLabel"` (p. ej. `ana · Pixel 7`).

- [ ] **Step 1: Tests del store remoto (Review Focus 3)**

```kotlin
class WebDavSyncStoreTest {   // MockWebServer
  @Test fun `reads every device file under the profile and skips invalid json`()   // sync-a.json válido, sync-b.json "{" → mapa con solo "sync-a.json"
  @Test fun `write creates the profile collection then puts the file`()           // MKCOL /sync/ana/ luego PUT /sync/ana/sync-dev.json
  @Test fun `read returns null when the server answers 401`()
}
class ProfileDirectoryTest { @Test fun `lists collections only`(); @Test fun `rejects names with slashes`() }
```

- [ ] **Step 2: Tests de `FolderSync` con scope remoto**

```kotlin
// FolderSyncTest
@Test fun `downloaded books are written to the remote scope of the chosen profile`()  // store mock captura write(SyncScope.Remote("src1","ana"), "sync-<id>.json", file) con la clave del libro descargado
@Test fun `without a profile no remote scope is synced`()
@Test fun `a failed remote write marks the scope pending and retries on the next sync`()
```

- [ ] **Step 3: Correr y ver fallar** — Run: `./gradlew :core:foldersync:testDebugUnitTest` → FAIL.

- [ ] **Step 4: Implementar `SyncScope`, `SyncStore`, `SafSyncStore`, `WebDavSyncStore`, `ProfileDirectory`, `SyncStatus`, los stores de perfil/etiqueta y el recorrido de scopes en `FolderSync`.**

- [ ] **Step 5: Correr y ver pasar** — mismo comando → PASS.

- [ ] **Step 6: Build y commit** — `./gradlew :app:assembleLibreDebug` → SUCCESSFUL; `git commit -m "feat(sync): WebDAV sync store namespaced by profile"`.

---

### Task 9c: Exportar sesiones de escucha en el sidecar

**Files:**
- Modify: `core/foldersync/.../SyncFile.kt` (`SyncedBook.sessions: Map<String, SyncedSession> = emptyMap()`, `data class SyncedSession(val file: Int, val startedAt: Long, val endedAt: Long, val durationMs: Long, val startPosition: Long, val endPosition: Long, val endFile: Int?)`), `SyncedBooks.kt` (`toSyncedBook` recibe `sessions: Map<BookId, List<ListeningSession>>`; `with()` conserva `this.sessions`), `FolderSync.kt` (lee `ListeningSessionRepo.allSessions()`)
- Test: `SyncedBooksTest.kt`, `FolderSyncTest.kt`

**Interfaces:**
- Consumes: `ListeningSessionRepo.allSessions(): Flow<List<ListeningSession>>`.
- Produces: clave de sesión `"$deviceId:${session.id}"`; solo las sesiones propias viajan; nunca se importan (v2).

- [ ] **Step 1: Tests**

```kotlin
@Test fun `own sessions are exported keyed by device and id`()           // "dev-1:42"
@Test fun `merging another device keeps only my sessions`()               // mine.with(other).sessions shouldBe mine.sessions
```

- [ ] **Step 2: Correr y ver fallar** — Run: `./gradlew :core:foldersync:testDebugUnitTest` → FAIL.

- [ ] **Step 3: Implementar `SyncedSession`, el campo `sessions` y su exportación en `toSyncedBook`; `with()` conserva las propias.**

- [ ] **Step 4: Correr y ver pasar** → PASS.

- [ ] **Step 5: Commit** — `git commit -m "feat(sync): export listening sessions per device"`.

---

### Task 9d: Toma de posición diferida con deshacer

**Files:**
- Modify: `core/foldersync/.../FolderSync.kt` (`takeOver(bookId, remote)` y API nueva), `Positions.kt`
- Test: `FolderSyncTest.kt`

**Interfaces:**
- Produces:
  - `data class PendingTakeOver(val bookId: BookId, val from: TakenOverPosition, val to: TakenOverPosition, val speed: Float, val deviceLabel: String?)`
  - `FolderSync.pending: StateFlow<PendingTakeOver?>` — solo para el libro actual (`CurrentBookStore`); libros no actuales se aplican de inmediato como upstream.
  - `suspend fun FolderSync.applyPending(bookId: BookId): PendingTakeOver?` — aplica (`setPosition(..., OtherDevice)` + `updateBook`) y devuelve lo aplicado para el aviso; `null` si no había.
  - `suspend fun FolderSync.undo(taken: PendingTakeOver)` — restaura `from` con `lastPlayedAt = clock.instant()` (gana lo local; el otro dispositivo saltará atrás).
  - Regla: libro actual **reproduciendo** → se descarta el remoto (upstream); libro actual **pausado** → `pending` (no se mueve bajo los dedos); al abrir el player o dar play, la UI (Tarea 11) llama `applyPending`.

- [ ] **Step 1: Tests**

```kotlin
@Test fun `a newer place for the paused current book is parked, not applied`()   // pending.value?.to?.positionInChapter shouldBe 5_000; book en DB sin cambios
@Test fun `applyPending moves the book and clears pending`()
@Test fun `undo restores the previous place with a fresh lastPlayedAt`()        // content.positionInChapter == from.positionInChapter; lastPlayedAt == clock.instant()
@Test fun `a non current book is still applied immediately`()
```

- [ ] **Step 2: Correr y ver fallar** — Run: `./gradlew :core:foldersync:testDebugUnitTest --tests 'voice.core.foldersync.FolderSyncTest'` → FAIL.

- [ ] **Step 3: Implementar `PendingTakeOver`, `pending`, `applyPending`, `undo` y la bifurcación en `takeOver(bookId, remote)`.**

- [ ] **Step 4: Correr y ver pasar** → PASS.

- [ ] **Step 5: Commit** — `git commit -m "feat(sync): defer take-over for the paused current book, with undo"`.

---

### Task 10: `features/remoteLibrary` — fuentes, perfil y sincronización en la UI

**Files:**
- Create: módulo `features/remoteLibrary` (plugins `voice.library`, `voice.compose`, `metro`; deps `core.remote`, `core.foldersync`, `core.data.api`, `core.strings`, `core.ui`, `navigation`)
- Create: `features/remoteLibrary/src/main/kotlin/voice/features/remoteLibrary/addSource/AddRemoteSourceScreen.kt`, `AddRemoteSourceViewModel.kt`, `AddRemoteSourceViewState.kt`; `profile/ProfilePickerScreen.kt`, `ProfilePickerViewModel.kt`; `sources/RemoteSourcesScreen.kt`, `RemoteSourcesViewModel.kt`; `url/PasteUrlDialog.kt`; `di/RemoteLibraryGraph.kt`
- Modify: `navigation/src/main/kotlin/voice/navigation/Destination.kt` (+ `AddRemoteSource(origin: Origin)`, `ProfilePicker(sourceId: String, origin: Origin)`, `RemoteSources`, todos `Destination.Compose` con `trackingName`)
- Modify: `features/folderPicker/.../addcontent/AddContent.kt`, `AddContentViewModel.kt`, `FileTypeSelection.kt` (opciones nuevas `Server` → `navigator.goTo(AddRemoteSource(origin))` y `Url` → `PasteUrlDialog`)
- Modify: `features/settings/.../SettingsViewState.kt`, `SettingsListener.kt`, `SettingsViewModel.kt`, `views/Settings.kt` (sección "Biblioteca remota": filas "Fuentes" → `RemoteSources`, "Perfil" → `ProfilePicker`, toggle "Descargar solo por Wi-Fi", "Sincronizar ahora")
- Modify: `app/build.gradle.kts` (+ `features.remoteLibrary`), `core/strings/.../values/strings.xml` y `values-es/strings.xml`
- Test: `features/remoteLibrary/src/test/kotlin/voice/features/remoteLibrary/addSource/AddRemoteSourceViewModelTest.kt`, `profile/ProfilePickerViewModelTest.kt`

**Interfaces:**
- Consumes: `WebDavClient.probe`, `RemoteSourceRepo`, `RemoteCredentials`, `RemoteLibraryRefresher`, `ProfileDirectory`, `@ProfileStore`, `FolderSync.status`/`requestSync()`, `DirectUrlImporter` (vía su worker), `Navigator`, `Origin`.
- Produces:
  - `AddRemoteSourceViewModel(origin)`: estado `url`, `username`, `password`, `probe: ProbeResult?`, `saving`; `fun probe()`; `fun save()` → `RemoteSource(id = UUID, label = host, baseUrl, username)` + `RemoteCredentials.set` + `refresh(id)` + `navigator.goTo(ProfilePicker(id, origin))`. Solo se puede guardar tras `ProbeResult.Ok`.
  - `ProfilePickerViewModel(sourceId, origin)`: `profiles: List<String>` desde `ProfileDirectory.list`; `fun choose(name)`, `fun create(name)` → escribe `@ProfileStore`, `folderSync.requestSync()`; `Origin.Onboarding` → `Destination.OnboardingCompletion`, `Origin.Default` → `navigator.goBack()`.
  - `RemoteSourcesViewModel`: lista de fuentes con `SyncStatus` del scope `Remote(source.id, profile)`: "Última sync HH:mm", "Pendiente" si `pending`, texto de `lastError`; acciones: refrescar biblioteca, sincronizar ahora, borrar fuente (borra credencial y `RemoteBook`s; descargas se conservan).
  - Copy fijo (es): título onboarding/fuente "¿Dónde están tus audiolibros?" con opciones "Carpeta del teléfono", "Servidor", "Pegar una URL"; pantalla de perfil "¿Quién escucha en este teléfono?" con "Nuevo perfil"; cambiar perfil en Ajustes muestra el aviso "Los avances guardados en este teléfono no se mueven de perfil."; sin fuentes, la fila de sincronización dice "Sin servidor no hay sincronización entre teléfonos." Inglés equivalente en `values/`.

- [ ] **Step 1: Tests de ViewModels**

```kotlin
class AddRemoteSourceViewModelTest {
  @Test fun `save is disabled until probe is ok`()
  @Test fun `save stores source and credentials then navigates to the profile picker`()   // coVerify { credentials.set(any(), "casa", "pw") }; navigator.goTo(ProfilePicker(sourceId, Origin.Onboarding))
}
class ProfilePickerViewModelTest {
  @Test fun `choosing a profile stores it and requests a sync`()
  @Test fun `onboarding origin continues to completion`()
}
```

- [ ] **Step 2: Correr y ver fallar** — Run: `./gradlew :features:remoteLibrary:testDebugUnitTest` → FAIL (módulo nuevo).

- [ ] **Step 3: Implementar pantallas, ViewModels, destinos, entradas de AddContent y Settings, strings.** Registro de pantallas como en `features/hiddenBooks/.../HiddenBooksScreen.kt` (`@ContributesTo` + `NavEntryProvider` `@IntoSet`).

- [ ] **Step 4: Correr y ver pasar** — mismo comando → PASS; `./gradlew :app:assembleLibreDebug` → SUCCESSFUL.

- [ ] **Step 5: Verificación manual en AVD** — `./gradlew :app:installLibreDebug` con el AVD `ada_test` encendido (`~/Android/Sdk/emulator/emulator -avd ada_test &`). Onboarding → "Servidor" → URL `http://100.123.45.30:5010/` + `casa`/pass → "Probar conexión" → Ok(18) → Guardar → perfil nuevo "prueba" → Completar. Ajustes muestra "Fuentes" con la fuente y "Perfil: prueba". Esperado también: en hp aparece `~/audiolibros-sync/prueba/` tras la primera sync (vacía de libros hasta descargar).

- [ ] **Step 6: Commit** — `git commit -m "feat(ui): remote sources, profile picker and sync settings"`.

---

### Task 11: Biblioteca con libros "en servidor" y aviso de toma de posición

**Files:**
- Modify: `features/bookOverview/src/main/kotlin/voice/features/bookOverview/overview/BookOverviewViewModel.kt`, `BookOverviewViewState.kt`, `BookOverviewItemViewState.kt` (ítem nuevo `RemoteItem(sourceId, relativePath, displayName, coverUrl: HttpUrl?, state: DownloadState, progress: Float?)`), `views/GridBooks.kt`, `views/ListBooks.kt`, `views/BookshelfBook.kt` (tarjeta atenuada con icono nube; `Downloading` muestra progreso; long-press en `Downloaded` ofrece "Borrar descarga")
- Modify: `features/bookOverview/.../di/BookOverviewGraph.kt` (+ `RemoteBookRepo`, `DownloadScheduler`, `DownloadRemover`, `WorkManager` progreso)
- Modify: `features/playbackScreen/.../BookPlayViewModel.kt` (al iniciar la pantalla y antes de `play()`: `folderSync.applyPending(bookId)`; si devuelve algo, `ViewEffect.ShowTakeOver(pending)`), `BookPlayView.kt` (Snackbar "Saltaste a Cap. N · h:mm:ss (etiqueta)" con acción "Deshacer" 10 s → `folderSync.undo(pending)`)
- Modify: `core/strings` (strings `remote_download`, `remote_downloading`, `remote_delete_download`, `sync_took_over`, `sync_undo`)
- Test: `features/bookOverview/src/test/.../BookOverviewViewModelTest.kt` (caso nuevo), `features/playbackScreen/src/test/.../BookPlayViewModelTest.kt` (caso nuevo)

**Interfaces:**
- Consumes: `RemoteBookRepo.flow()`, `DownloadScheduler.enqueue/cancel`, `DownloadRemover.remove`, `WorkManager.getWorkInfosForUniqueWorkFlow(workName)` para progreso, `FolderSync.applyPending/undo/pending`, `RemoteSource.libraryUrl()` + `coverPath` para la portada remota (Coil con `Authorization` básica vía `OkHttpClient` compartido).
- Produces: en la biblioteca, cada `RemoteBook` con `state != Downloaded` aparece como tarjeta nube en su estante por defecto; tap → `enqueue`; los `Downloaded` no se duplican (su `BookContent` ya está en la lista normal). Snackbar de toma de posición en el player.

- [ ] **Step 1: Tests**

```kotlin
// BookOverviewViewModelTest
@Test fun `remote books not downloaded appear as cloud items and downloaded ones do not duplicate`()
@Test fun `tapping a cloud item enqueues its download`()
// BookPlayViewModelTest
@Test fun `opening the player applies a pending take over and emits the snackbar effect`()
@Test fun `undo from the snackbar calls folderSync undo`()
```

- [ ] **Step 2: Correr y ver fallar** — Run: `./gradlew :features:bookOverview:testDebugUnitTest :features:playbackScreen:testDebugUnitTest` → FAIL.

- [ ] **Step 3: Implementar `RemoteItem`, su render en grid/list/estantes, la cola de descarga desde la tarjeta, y el snackbar de toma de posición en el player.**

- [ ] **Step 4: Correr y ver pasar** — mismo comando → PASS.

- [ ] **Step 5: Verificación manual en AVD** — biblioteca muestra 18 tarjetas nube; tap en "El túnel" → notificación de descarga → al terminar, tarjeta normal con portada y 39 capítulos; reproducir 1 min, pausar; en hp `~/audiolibros-sync/prueba/sync-<id>.json` contiene la clave del libro con `place.position` > 0.

- [ ] **Step 6: Commit** — `git commit -m "feat(library): cloud books with download, and take-over snackbar"`.

---

### Task 12: Aceptación E2E en teléfono real y segundo dispositivo

**Files:**
- Create: `docs/superpowers/plans/2026-10-18-audiolibros-base-fuentes-sync-e2e.md` (bitácora con fecha, build, resultados por criterio)

**Interfaces:**
- Consumes: todo lo anterior; whitedot con depuración USB o inalámbrica (lo habilita el usuario).

- [ ] **Step 1: Instalar en whitedot** — `adb devices` muestra el teléfono; `./gradlew :app:installLibreDebug`. Si convive con VoicePlus, ambos aparecen (ids distintos).

- [ ] **Step 2: Criterios del spec §7, uno por uno, anotando PASS/FAIL en la bitácora:**
  1. Alta de fuente por tailscale, perfil "whitedot-test", lista de 18, descarga de "El túnel", reproducción con capítulos y portada.
  2. Matar la app (`adb shell am force-stop mx.whitedot.audiolibros`) y reiniciar el teléfono: posición conservada.
  3. Pausar → en hp aparece `sync-<id>.json` en `~/audiolibros-sync/whitedot-test/` con `place.position` correcto (±2 s).
  4. AVD con la misma fuente **y el mismo perfil**: tras descargar el mismo libro, abre el player y aparece el snackbar; posición igual a la del teléfono. Deshacer vuelve atrás; el teléfono, al reabrir, salta atrás con su propio snackbar.
  5. AVD con **otro perfil** ("otro"): la posición no se mueve.
  6. Teléfono de la familia (o el AVD con la URL LAN `http://192.168.1.250:5010/` y Tailscale apagado en el AVD): alta, perfil propio, descarga.
  7. Cortar red a mitad de una descarga de 1 GB (modo avión) y reconectar: la descarga continúa desde donde estaba; tamaño final igual al del servidor (`ls -l` vs `getcontentlength`).
  8. Credencial equivocada en una fuente nueva: `Unauthorized` visible, nada se rompe.
  9. `./gradlew voiceUnitTest lintKotlin` verde.
  (Los criterios del spec §7 sobre clip desde el auricular y car mode pertenecen al Plan 2.)

- [ ] **Step 3: Commit de la bitácora y tag** — `git add docs && git commit -m "docs: e2e acceptance log for plan 1"` ; `git tag v0.1.0 && git push --tags`. Actualizar la memoria `project_audiolibros_app.md` (estado: Plan 1 cerrado, Plan 2 = player).
