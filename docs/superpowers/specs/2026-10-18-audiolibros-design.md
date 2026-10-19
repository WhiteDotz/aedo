# Audiolibros — diseño

Fecha: 2026-10-18. Estado: revisado por builder check; pendiente de aprobación del usuario.

## 1. Intención

Reproductor de audiolibros para Android que hace lo que Audible hace bien
(player, timer, clips, car mode, stats) sin cuenta, sin tienda y sin DRM. El
usuario da archivos: una carpeta del teléfono, un servidor WebDAV propio, o una
URL directa. La app descarga, escanea, reproduce y sincroniza posición/clips
entre dispositivos vía un archivo sidecar en el servidor, sin servidor de
sync. La biblioteca es de la casa: la familia la usa desde sus teléfonos en
la LAN con una sola credencial compartida, y cada persona tiene su **perfil**
para que los avances no se mezclen. Sin cuentas: el perfil es un nombre.

Por qué ahora: Libation quedó instalado hoy en 60super y ya bajó 7 m4b sin DRM
(`~/Music/Libation/Books`, 3.6 GB, español). Audible no tiene tienda en México;
la biblioteca real va a ser mixta (compras Audible US + archivos sueltos). Las
apps open existentes cubren cada pieza por separado y ninguna las junta: nadie
tiene clips con nota, solo Voice tiene sync sin servidor, solo clientes de
Audiobookshelf hablan con un servidor y todos exigen credenciales.

## 2. Metas, no-metas, anti-metas

Metas (v1):
- Reproducir m4b/mp3/m4a/opus/mka con capítulos embebidos y carpetas-mp3.
- Fuentes: carpeta local, servidor WebDAV, URL directa (archivo o zip).
- Descarga a la app con reanudación; biblioteca muestra "en servidor" y
  "descargado"; borrar descarga conserva progreso.
- Posición, velocidad, bookmarks y clips sincronizados entre dispositivos por
  sidecar (formato de Voice upstream, extendido), **por perfil**: dos
  teléfonos con el mismo perfil se siguen; con perfiles distintos, no.
- Varias personas de la casa usan la misma biblioteca con una credencial
  compartida, desde la LAN, cada una con su perfil.
- Player con paridad Audible: velocidad 0.5–3.5x, skip configurable, skip
  silencio, boost, auto-rewind, sleep timer (fijo, fin de capítulo, shake,
  fade), clips 30 s recortables con nota, bookmarks con marcas en el scrubber,
  car mode, modo sin botones.
- Cero cuentas, cero telemetría, GPL-3.

No-metas (fuera de v1, candidatas a v2/v3):
- Streaming sin descargar. v1 descarga siempre.
- Cliente Audiobookshelf (upstream Voice ya trae uno portable; se evalúa v2).
- Índice HTTP (nginx autoindex) como fuente: WebDAV lo cubre; v2 si hace falta.
- Badges/logros, aviso "extender" al acabar el timer, Wear OS, widget nuevo.
- Read-along ebook↔audio, transcripciones, guía de personajes por IA.
- Reporte de sesiones a Ada (hábito "escucha"): v2, leyendo el sidecar desde hp.

Anti-metas (si pasa, el proyecto falló aunque funcione):
- Cuentas por persona. La única credencial es la del WebDAV, compartida por
  toda la casa; el perfil es un nombre elegido en el teléfono, sin contraseña.
- Tocar DRM, activation bytes o la API de Audible. Libation ya hace eso en
  60super; la app recibe archivos limpios.
- Un servicio nuevo en hp que guarde estado de la app. hp solo sirve archivos.
- Perder posición. Es la queja #1 de Audible (14 % de las reseñas negativas
  de 2026). Toda escritura de posición es durable antes de que el proceso
  muera; VoicePlus ya persiste en teardown y `onTaskRemoved`, se conserva.

## 3. Restricciones

- Base: fork de **VoicePlus v1.29** (GPL-3, Kotlin/Compose, 38k LOC, fork de
  Voice 26.2.4). Atribución a Voice y VoicePlus se mantiene en CREDITS y
  LICENSE. Nuestro código también GPL-3.
- Toolchain: JDK 21 (hay `java-21-openjdk`), AGP 9.2, Kotlin 2.3, Media3
  1.10, Room 2.8, Metro DI, minSdk 28 (Android 9), target 36. Android SDK y AVD
  ya montados en 60super (`~/Android/Sdk`, platforms 31–37).
- Builds pesados **uno a la vez** en 60super (OOM 2026-10-14): antes de
  `gradlew`, `free -g` ≥ 5 GB disponibles, matar daemons viejos, sin builds
  Flutter en paralelo. Hoy hay 2 GB disponibles: cerrar Libation GUI, Zen y
  Chrome antes de compilar.
- hp: servicios nuevos solo en el tailnet (auditoría 2026-08-22). Discos sin
  cifrar: nada secreto en el sidecar (no lo hay: posición, nombres, clips).
- Pruebas en teléfono real (whitedot) para audio/BT/car mode; AVD solo para
  UI.

## 4. Decisiones tomadas

Del usuario (2026-10-18, por AskUserQuestion):
- **Combo C**: fork VoicePlus (Kotlin) + sync por sidecar `.voice`.
  Descartados: Flutter desde cero (más semanas) y fork de Absorb (centrado en
  Audiobookshelf). Sin Audiobookshelf en v1.
- **whitedot lleva Tailscale siempre encendido** → WebDAV solo en el tailnet,
  sin excepción LAN.
- **Descargas en almacenamiento interno** de whitedot (sobra espacio).
- **Nombre: Audiolibros**, `applicationId` `mx.whitedot.audiolibros`.
- **Biblioteca a hp ya**: copia única de `~/Music/Libation/Books` (60super) a
  `hp:~/audiolibros` el 2026-10-18; Libation en hp y la sync de la cuenta
  Audible quedan para el hilo de Libation.
- **Compartir con la familia de la casa**: una sola credencial, perfiles
  distintos para que no se mezclen los avances, acceso solo local (LAN).
  Esto abre el WebDAV a la LAN además del tailnet (excepción a "servicios
  nuevos solo tailnet", decidida por el usuario) y vuelve obligatoria la
  basic auth.

Mías (corregibles):
1. **Fuentes v1 = local + WebDAV + URL directa.** WebDAV porque lista, sirve
   con Range y acepta PUT para el sidecar; con un solo protocolo cubrimos
   biblioteca y sync. Índice HTTP queda para v2.
2. **Descarga, no streaming.** Reproducir solo lo descargado. Simplifica
   scanner/metadata (todo pasa por el flujo local existente), funciona sin
   red y evita saltos por buffering. Streaming se evalúa en v2.
3. **Archivos descargados conservan nombre y tamaño** del servidor, en
   `<raíz de descargas>/<fuente>/<ruta relativa>`. Así el `syncKey` de Voice
   (SHA-256 de `nombre/tamaño` por archivo) coincide entre el teléfono y hp sin
   inventar ids. Raíz: `getExternalFilesDirs(null)[0]` (carpeta de la app en
   el almacenamiento interno compartido: visible por USB para depurar,
   excluida del auto-backup, se borra con la app). No hay selector de SD en
   v1; cambiar la raíz re-keya los libros (`BookId` lleva la ruta).
4. **Carpeta de descargas = `FolderType` nuevo (`Downloads`) con URI
   `file://`.** No se parchea `Root`: hoy `FileBasedDocumentFile` solo se usa en
   tests, `AudiobookFoldersImpl.all()` filtra por `persistedUriPermissions` y
   llama `DocumentsContract.getTreeDocumentId` (lanza con `file://`),
   `FolderMembership` es solo SAF y el salto de archivos ocultos vive en la
   ruta SAF (`ParseContents.kt`). El tipo nuevo entra en esos cuatro puntos
   más `SyncFiles.canWrite` y `keyedIn`; el resto del scanner sí lo ve como una
   carpeta más.
5. **Sidecar en una colección WebDAV aparte, fuera del árbol de libros, por
   perfil.** `SyncFiles` lee/escribe `<base>/sync/<perfil>/sync-<device>.json`
   (PROPFIND + GET + PUT; MKCOL al crear perfil); `<base>/audiolibros/` es
   solo lectura. Un dispositivo solo lee los archivos de su propio perfil, así
   los avances de dos personas nunca se tocan aunque compartan servidor. Razón: la biblioteca en hp la
   llena otro proceso (Syncthing, `libationcli`, un `rsync --delete`) que
   recrearía la carpeta y borraría un `.voice/` interno sin que nadie lo
   note; fuera del árbol, el espejo no lo toca. Consecuencia: el espacio de
   claves es **global por `syncKey`**, no por carpeta: todos los libros
   descargados (de WebDAV, de URL directa, archivos sueltos) entran en el
   sidecar de la fuente WebDAV configurada. Sin fuente WebDAV no hay sync
   (solo local, se dice en Ajustes). Carpetas SAF locales conservan el
   comportamiento upstream (`.voice/` dentro de la carpeta). Device id = el de
   upstream (persistido), con etiqueta legible opcional ("whitedot"). Para el
   hilo de Libation: `audiolibros/` no necesita `.voice/`.
6. **Toma de posición: barrido silencioso para libros no actuales, toma con
   aviso para el actual.** Libros que no son el actual: se mueven en
   background como upstream (al arrancar, al volver a la app, 3 s tras cambios).
   El libro actual: la toma se aplica al abrir el player o al dar play, nunca
   bajo los dedos de un libro pausado en pantalla; toast "Saltaste a Cap. 12 ·
   1:23:45 (whitedot)" con "Deshacer" 10 s. Deshacer = gana lo local:
   restaura la posición con `lastPlayedAt = ahora`, así el otro dispositivo
   salta hacia atrás con su propio toast (simétrico, sin marcadores nuevos).
   Audible pregunta antes de saltar; preguntar interrumpe al poner play.
7. **Clips = bookmarks con rango y nota.** `Bookmark` gana `kind` (adoptando
   el enum upstream Note/Favorite/Quote/Revisit + `Clip`), `endTime: Long?` y
   `note: String?`. Clip por defecto: 30 s que **terminan** en el momento del
   tap (uno pulsa después de oír algo); asas ajustables 5–44 s como Audible.
   Marcadores visibles en el scrubber (crítica a Audible). Reproducir clip en
   bucle, editar nota. Exportar audio del clip: v3.
8. **Sincronización de clips** extiende `SyncedBookmark` con `endTime` y
   `note`; `kind` desconocido se lee como Note en Voice upstream
   (`coerceInputValues`), así nuestros sidecars no rompen a Voice y viceversa.
8b. **Qué más viaja en el sidecar.** v1: lo de upstream (lugar, velocidad,
   nombre, bookmarks) + clips + **sesiones de escucha propias** como lista
   append-only dentro del archivo del dispositivo (`sessions`, ids estables).
   Como cada dispositivo escribe solo su archivo, no hay merge: los demás
   unen por id al leer. En v1 solo se **exportan** (así Ada puede leer tiempo
   escuchado desde hp en v2); **importar** las de otros dispositivos a las
   stats locales es v2. Stats en v1 = por dispositivo; una reinstalación
   recupera posición y clips, no las stats, hasta v2. Fuera del sidecar:
   `ChapterNameOverride`, estantes/`seriesGroup`, personajes, "completado".
8d. **Perfiles sin cuenta.** En el onboarding, tras dar la fuente WebDAV,
   "¿Quién escucha en este teléfono?": lista de perfiles existentes (carpetas
   de `/sync/`) + "Nuevo perfil" (nombre libre, sin contraseña). El perfil se
   guarda en el teléfono y da el espacio de nombres del sidecar (decisión 5),
   de las sesiones exportadas y de los clips; también la etiqueta por defecto
   del dispositivo ("Ana · Pixel"). Un perfil por instalación: cambiarlo en
   Ajustes › Perfil avisa que los avances locales no se mueven de perfil. Dos
   personas en un mismo teléfono es v2 (o perfiles de usuario de Android).
   El servidor no sabe quién es quién: la credencial es una sola y nada impide
   que alguien elija el perfil ajeno; es confianza de casa, no seguridad.
8c. **Clip desde fuera de la app entra en v1.** Es el gesto firma de Audible
   (coche, auricular): opción "Clip" en `MediaButtonClickAction` (doble/triple
   pulsación del auricular) y botón `CustomCommand` de Media3 en la
   notificación y en Android Auto. Toca `core/playback`, no solo
   `features/clips`.
9. **Car mode** = pantalla propia a pantalla completa, 4 botones grandes
   (play/pausa, −skip, +skip, clip), alto contraste, salida con X; entrada
   manual desde el player y automática opcional al conectar un BT de clase
   "car audio". Android Auto ya existe (Media3 `MediaLibraryService`).
10. **Modo sin botones**: en el área de la portada, tap = play/pausa, swipe
    izquierda/derecha = ∓skip, long-press = clip. Toggle en el menú del player.
11. **Velocidad**: el rango 0.5–3.5x y el slider ya existen (`SpeedDialog`,
    tope 2x hasta pasar de 2). Falta solo el **default global** para libros
    nuevos (hoy no hay store ni ajuste en `features/settings`); presets 1 /
    1.25 / 1.5 / 2 / 2.5 / 3 si no están.
12. **Libros remotos aún no descargados** se muestran con el nombre de
    carpeta/archivo y una imagen hermana (`cover.jpg`/`.png`) si existe.
    Libation nombra `<título> [<subtítulo>] [ASIN]` (dos corchetes): se quita
    solo el **último** par. Hoy sus carpetas traen solo el `.m4b`, sin
    portada: las tarjetas "en servidor" saldrán sin arte salvo que el hilo
    de Libation active la exportación de portadas. Metadata completa recién
    al descargar. No se leen tags parciales por Range en v1.
13. **Nombre de carpeta en el servidor = libro** (heurística `Root` de Voice:
    subcarpeta = libro, archivo suelto en raíz = libro de un archivo). Libation
    ya produce exactamente eso.
14. **Servidor en hp**: contenedor WebDAV (p. ej. `hacdias/webdav`) publicado
    en **dos IPs**: tailscale `100.123.45.30` (whitedot, fuera de casa) y LAN
    `192.168.1.250` (familia), mismo puerto nuevo; nunca en `0.0.0.0` ni hacia
    internet. **Basic auth obligatoria con una sola credencial** compartida
    por la casa (va en claro por HTTP en la LAN; aceptado como riesgo de casa,
    HTTPS con certificado propio queda para v2). Dos colecciones:
    `/audiolibros/` **solo lectura** (hoy: copia única de los m4b de Libation,
    hecha el 2026-10-18; después la llena el hilo de Libation, a esta app le
    da igual cómo) y `/sync/` **lectura-escritura** para los sidecars por
    perfil. whitedot usa la URL tailscale; los teléfonos de la familia, la de
    la LAN. La app muestra "última sync" y "pendiente" por fuente y sugiere
    revisar red/Tailscale cuando la fuente no responde.
15. **Repo**: el clon se renombra a `~/projects/audiolibros`; remotes
    `origin` = `hp:git/audiolibros.git` (bare nuevo), `voiceplus` =
    GitHub VoicePlus, `voice` = GitHub Voice. `applicationId` `mx.whitedot.audiolibros`, título
    "Audiolibros"; convive con VoicePlus instalado.
16. **Idioma de la UI**: heredamos Weblate de Voice (es incluido). Strings
    nuevos en inglés como fuente + español.

## 5. Arquitectura del delta sobre VoicePlus

Lo que ya existe y se conserva: scanner (mp4 `chpl`, ID3 CHAP, Matroska,
Vorbis), Media3 playback con skip silencio, gain, velocidad, auto-rewind;
sleep timer con fin de capítulo, shake, fade; bookmarks; listening log y
stats; shelves/series; chapter editor; backup; widget; Android Auto.

Módulos nuevos o portados:

- `core/foldersync` — **portar de Voice upstream** (613 LOC + tests; 8
  commits del 14–16 oct 2026, sin UI propia). Deltas conocidos para que
  compile en VoicePlus: añadir `FileFingerprint.kt` / `syncKey()` a
  `core/data/api` (Chapter ya tiene `fileSize`); `BookmarkRepo` necesita
  `flow()` y `bookmarksFlow(book)`; `Bookmark` gana `kind` (migración Room
  desde `setBySleepTimer: Boolean` → `kind`, conservando el booleano o
  mapeándolo a un kind `SleepTimer`) y su `Id` es `java.util.UUID` donde
  upstream usa `kotlin.uuid.Uuid` (las claves del sidecar se serializan por
  él: fijar el formato de texto); `BookContent` tiene `name`+`nameOverridden`
  donde upstream tiene `customName`/`withCustomName`;
  `PlayerController.setPosition` recibe `tag: ListeningEventType` y no
  `source`, y no existe `ListeningEvent.Source.OtherDevice` (añadir tipo de
  evento "otro dispositivo"); `AudiobookFolders` gana `withoutAccess()`;
  `SyncFiles.canWrite` y `keyedIn` asumen SAF (`isTreeUri`) y deben aprender
  el `FolderType` nuevo y el espacio global de claves (decisiones 4 y 5).
  Backend WebDAV para `SyncFiles` (decisión 5). La UI de §6.6 y el toast de
  la decisión 6 son código nuevo, no port.
- `core/remote` — cliente WebDAV mínimo (PROPFIND depth 1, GET con Range,
  PUT, MKCOL) sobre OkHttp (ya es dependencia de `features/cover`);
  descargador con WorkManager en foreground, reanudación por Range,
  verificación de tamaño; descompresión de zip para URL directa; registro de
  la carpeta `file://` como `FolderType.Root`.
- `features/remoteLibrary` — alta de fuentes (URL, auth opcional, prueba de
  conexión), vista "En servidor / Descargado" integrada a la biblioteca
  existente (badge + acción descargar/borrar), gestor de almacenamiento (GB
  usados, borrar descargas), pegar URL directa.
- `features/clips` — extensión de `features/bookmark`: creación con rango,
  asas, nota, bucle, marcadores en scrubber.
- `features/carMode` — pantalla y disparador BT.
- `features/playbackScreen` — modo sin botones, rango de velocidad, presets.

Datos (Room): migraciones para `Bookmark.kind/endTime/note`; `profile`
(nombre, etiqueta de dispositivo) en DataStore; tabla `remote_source` (id,
tipo, baseUrl, usuario, etiqueta; la contraseña va en un DataStore privado
bajo `noBackupFilesDir`, fuera de la base y de los respaldos: es la credencial
de casa, no un secreto de alto valor, y así no se depende de
`security-crypto`, hoy deprecado) y `remote_item` (fuente, ruta relativa, tamaño, mtime,
estado de descarga, bookId local si ya existe).

## 6. Flujo de usuario (v1)

1. Onboarding: "¿Dónde están tus audiolibros?" → Carpeta del teléfono /
   Servidor WebDAV (URL + usuario + contraseña, "probar conexión") / Pegar una
   URL. Con WebDAV sigue "¿Quién escucha en este teléfono?" (perfil existente
   o nuevo). Se pueden combinar después en Ajustes › Fuentes.
2. Biblioteca: estantes de VoicePlus; libros remotos aparecen atenuados con
   icono nube; tap → descarga (progreso en la tarjeta y notificación); al
   terminar, el scanner lo convierte en libro normal con portada y capítulos.
3. Player: portada dominante, capítulo actual, scrubber con marcas de
   bookmarks/clips, fila de 5 controles (−skip, play, +skip, velocidad,
   timer), barra de atajos configurable (existe) con "Clip" y "Car mode".
4. Al abrir un libro: si otro dispositivo lo escuchó después, se salta y se
   avisa con deshacer (decisión 6).
5. Clips & notas: lista por libro, reproducir, editar rango/nota, borrar.
6. Ajustes › Sincronización: estado por fuente (última escritura/lectura del
   sidecar, "pendiente" si la última falló, dispositivos vistos), forzar
   sync, etiqueta del dispositivo. Si la fuente no responde, sugiere revisar
   red/Tailscale. Ajustes › Perfil: nombre actual, cambiar con aviso.
7. Descargas: por defecto solo en redes sin medición (Wi-Fi), con toggle.

## 7. Fases y criterios de aceptación

v1 (este diseño):
- Con WebDAV en hp sirviendo los 7 m4b de Libation: alta de fuente, lista,
  descarga de "El túnel" (39 capítulos `chpl`, 15106 s), reproducción con
  capítulos y portada, posición sobrevive a matar la app y reiniciar el
  teléfono.
- Clip de 30 s con nota creado en el player aparece en el scrubber y en la
  lista; sobrevive a reinstalar la app vía sidecar.
- `/sync/<perfil>/sync-<id>.json` aparece en hp tras pausar; un segundo
  dispositivo (AVD) con la misma fuente **y el mismo perfil** retoma la
  posición; con otro perfil, no se mueve.
- Un teléfono de la familia en la LAN, sin Tailscale, da de alta la fuente con
  la credencial compartida, elige su perfil y descarga un libro.
- Timer de fin de capítulo con fade y shake funcionan; car mode usable con el
  teléfono montado; un clip se crea con el botón del auricular y desde el
  botón personalizado en la notificación / Android Auto sin mirar la pantalla.
- Ajustes › Sincronización muestra la hora de la última sync y marca
  "pendiente" al cortar la red; al volver, sincroniza solo.
- `./gradlew voiceUnitTest` y lint verdes; tests nuevos para merge de
  sidecar con clips y para el descargador (reanudación, tamaño).

v2: índice HTTP, badges/logros, aviso de extender timer, reporte a Ada desde
los sidecars en hp (por perfil → stats por persona), HTTPS propio para el
WebDAV, varios perfiles en un mismo teléfono, evaluación de streaming y del
módulo Audiobookshelf de upstream.

v3: read-along (Storyteller), transcripciones con whisper en GPU local,
exportar audio de clips.

## 8. Qué queda al builder

- Estructura exacta del cliente WebDAV y parser XML (hay libs; también sirve
  OkHttp + XmlPullParser).
- Estrategia de migración Room para `Bookmark.kind` y cómo mapear
  `setBySleepTimer`.
- Cómo integra `features/remoteLibrary` con los estantes existentes de
  VoicePlus sin duplicar la lista de libros (sugerencia: `remote_item` sin
  `bookId` se renderiza como tarjeta "nube" en el mismo grid).
- Detección de BT "car audio" (`BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO`)
  y permisos necesarios en Android 12+.
- Diseño visual del car mode y del slider de velocidad.
- Orden de trabajo sugerido: (1) renombrar paquete y compilar `libreDebug`,
  (2) portar `foldersync` con carpetas locales, (3) `core/remote` + descarga,
  (4) sidecar vía WebDAV, (5) clips, (6) car mode / sin botones / velocidad,
  (7) contenedor WebDAV en hp y prueba E2E con los 7 m4b.

## 9. Preguntas resueltas y supuestos

Resueltas 2026-10-18 (ver §4): Tailscale siempre en whitedot; descargas en
interno; nombre Audiolibros / `mx.whitedot.audiolibros`; familia por LAN con
una credencial y perfiles; copia de los libros a hp hecha hoy.

Lectura que hice de "solo local" (corregible): la familia accede solo dentro
de la casa (LAN), sin Tailscale ni internet; los perfiles son nombres locales
al teléfono, sin cuentas.

Supuestos que el usuario puede tumbar: whitedot con Android ≥ 9 (minSdk 28);
v1 descarga y no hace streaming (decisión 2); ruta de la biblioteca en hp
`~/audiolibros` hasta que el hilo de Libation diga otra cosa.

## 10. Referencias

- Research 2026-10-18 (tres informes) en `docs/superpowers/research/`:
  prior art de RE de Audible, matriz de apps/servidores open, features firma
  de Audible. Resumen: mkb79/Audible y Libation vivos; Audiobookshelf único
  servidor serio; VoicePlus/Voice/Absorb/yaabsa como referencias de UI.
- Voice upstream `core/foldersync` (formato `SyncFile`, regla `positionFrom`,
  `syncKey`), `core/audiobookshelf` (portable a futuro).
- Formato de capítulos de Audible (`chapter_info`, offsets ms, intro/outro de
  marca) como referencia si algún día se importan JSON de audible-cli.
