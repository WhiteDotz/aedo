# Audiolibros — Plan 2a (tema Negro OLED + licencias): bitácora E2E

Fecha: 2026-10-19. Rama `feat/plan2-tema-licencias`, HEAD `5786655`. APK `app-libre-debug`
(`:app:assembleLibreDebug` up-to-date sobre HEAD; `5786655` solo borró un JSON viejo no usado).
Dispositivo: AVD `ada_test` (Android 14, API 34 → color dinámico activo), locale en inglés, con
ventana (`-gpu host`). Capturas `t4-*.png` en el workspace del plan
(`.superpowers/sdd/2026-10-19-audiolibros-tema-licencias/`, git-ignored). Píxeles leídos con
`python3 -I` (decodificador PNG con zlib, sin PIL) sobre capturas de 1080×2400.

**Suite (paso 1, emulador apagado):** `./gradlew voiceUnitTest lintKotlin` →
`BUILD SUCCESSFUL in 4m 4s` (1001 tareas: 138 ejecutadas, 863 up-to-date). 491 tests corrieron en
esta pasada; los `test-results` suman 800 tests, 0 fallos, 0 errores. **Ningún test repetido.**
**APK (paso 2):** `adb install -r app-libre-debug.apk` → `Success`.

| # | Criterio | Resultado | Evidencia |
|---|---|---|---|
| a | Sistema + AVD claro → app clara; `uimode night yes` → oscura sin reiniciar | PASS | `t4-a-sheet-system.png` hoja (540,2300) = (245,243,247); `t4-a-system-night.png` = (27,27,31); PID 3313 antes y después |
| b | Claro con el sistema oscuro → app clara | PASS | `t4-b-light-sysdark.png`, `Night mode: yes`, hoja = (245,243,247) |
| c | Oscuro (con el sistema claro) | PASS | `t4-c-dark-syslight.png`, `Night mode: no`, hoja = (27,27,31) |
| d | Negro OLED: biblioteca, player y ajustes en `#000000`; diálogo cierra; la hoja recompone | PASS | biblioteca (20,290) (540,290) (1060,1300) (20,2000) = (0,0,0); player y ajustes (0,0,0) |
| e | Licencias abre y lista | PASS | `t4-e-licenses.png`: la lista va de AboutLibraries 14.1.0 a WorkManager Runtime 2.12.0 (el JSON trae 174 entradas) |
| f | Release con shrinker conserva `@raw/aboutlibraries` | PASS (con nota) | `aapt2`: `raw/aboutlibraries → res/M7.json`; `resources.txt`: "reachable from keep xml file" |
| g | Tocar una librería abre la licencia | PASS | `t4-g-license-dialog.png`: diálogo con el texto de Apache 2.0 y botón OK |

Crash buffer (`adb logcat -c -b crash` antes y `-d -b crash` después de cada punto): 0
`FATAL EXCEPTION` en (a)–(g).

## (a) Seguir al sistema
Pasos: Library › ⋯ › Settings › Appearance › Theme. El diálogo (`t4-dialog.png`) muestra las
cuatro opciones "Follow the system / Light / Dark / Black (OLED)", con la marca en Dark, que
quedó de la Tarea 3. Elegí "Follow the system" con `Night mode: no`: el diálogo se cerró y la
fila de la hoja pasó a "Follow the system" (`t4-a-sheet-system.png`, hoja clara, píxeles
(540,2000) y (540,2300) = (245,243,247)). Después corrí `adb shell cmd uimode night yes`: la app
se oscureció con la hoja todavía abierta (`t4-a-system-night.png`, (540,2300) = (27,27,31)) y
`pidof` dio 3313 antes y después, así que el proceso no se reinició.
Veredicto: **PASS**.

## (b) Claro con el sistema oscuro
Pasos: con `Night mode: yes`, abrí Theme y elegí Light. El diálogo se cerró, la fila dice
"Light" y la app está clara aunque el sistema siga oscuro (`t4-b-light-sysdark.png`, hoja
(245,243,247); la pantalla de Settings detrás del scrim da (162,161,164)).
Veredicto: **PASS**.

## (c) Oscuro
Pasos: `uimode night no`, y luego Theme › Dark. La fila dice "Dark" y la app se ve oscura con el
sistema claro (`t4-c-dark-syslight.png`, hoja (27,27,31), tarjeta de Settings bajo el scrim
(21,21,24)).
Veredicto: **PASS**.

## (d) Negro OLED
Pasos: Theme › Black (OLED). El diálogo se cerró y la hoja se recompuso con la fila "Black (OLED)"
y su fondo en (10,10,10), casi negro (`t4-d-sheet-black.png`).
- Settings (`t4-d-settings-black.png`): fondo (540,250), (1060,500) y (20,1500) = **(0,0,0)**.
  Las tarjetas quedan en (17,17,17), casi negras, y se distinguen del fondo.
- Biblioteca (`t4-d-library-black.png`): fondo (20,290), (540,290), (1060,1300) y (20,2000) =
  **(0,0,0)**.
- Player de "El túnel" (`t4-d-player-black.png`): (20,300), (20,1700), (1060,2050) y (540,2300) =
  **(0,0,0)**. Los acentos del color dinámico se mantienen: slider y botón de play en azul.
- Diálogo de tema en Negro (`t4-d-dialog-black.png`): contenedor (24,24,24), así que se separa
  del fondo negro.
Veredicto: **PASS**.

## (e) Licencias
Pasos: Settings, bajar hasta "Open Source Licenses" y tocar la fila. La pantalla abre con la
lista: nombre, versión, autor y chip de licencia (`t4-e-licenses.png`; con Negro activo el fondo
da (0,0,0)). La recorrí con flings hasta el final, "WorkManager Runtime 2.12.0", sin cortes ni
crash.
Veredicto: **PASS**.

## (f) Release con shrinker
Pasos: `./gradlew :app:assembleLibreRelease` → `BUILD SUCCESSFUL in 2m 52s`. Sin
`keystore.properties`, el build genera `app-libre-release-unsigned.apk` sin pedir firma.
`release` tiene `isMinifyEnabled = true` e `isShrinkResources = true`.
- `unzip -l … | grep -i "res/raw/aboutlibraries"` **no lista nada**. El APK release no tiene
  ninguna entrada `res/raw/`, porque AGP acorta las rutas de recursos en release.
- `aapt2 dump resources`: `resource 0x7f0e0000 raw/aboutlibraries → (file) res/M7.json`.
- `unzip -l`: `110049  res/M7.json`. Su contenido es el JSON de AboutLibraries (174 librerías,
  3 licencias).
- `mapping/libreRelease/resources.txt:1111`: `raw:aboutlibraries:2131623936 reachable from keep
  xml file`.

Veredicto: **PASS**. El recurso sobrevive al shrinker gracias a `keep.xml`. El grep literal sobre
la ruta no sirve en release: para verificarlo hay que usar `aapt2 dump resources` o
`resources.txt`.

## (g) Abrir una licencia
Pasos: en la lista, toqué "WorkManager Runtime". Se abrió un diálogo con el texto completo de
Apache License 2.0 y un botón OK (`t4-g-license-dialog.png`). Con OK se volvió a la lista. No hubo
crash.
Observación cosmética, sin bloqueo: en Negro OLED el contenedor de este diálogo de AboutLibraries
también es (0,0,0) (muestras en (600,1050) y (150,1000)), así que no tiene borde visible contra el
fondo con scrim. En cambio, el diálogo de tema de la app usa (24,24,24).
Veredicto: **PASS**.

## Estado al cerrar
El emulador `ada_test` queda encendido, con el APK debug instalado y la app abierta (PID 3313) en la hoja
Settings. Tema de la app: Black (OLED). Sistema: `Night mode: no`.
