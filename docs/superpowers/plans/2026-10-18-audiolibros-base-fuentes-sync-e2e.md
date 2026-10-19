# Audiolibros — Plan 1: bitácora E2E

Fecha: 2026-10-18/19. Build: `feat/plan1-base` hasta `80127c4` (APK `app-libre-debug` del 2026-10-18 23:08).
Dispositivo A: AVD `ada_test` (Android 14, x86_64, `sdk_gphone64_x86_64`). Servidor: hp,
`http://192.168.1.250:5010/` (LAN) — también responde por tailnet desde el AVD.
Dispositivo B: la misma AVD tras `pm clear` (deviceId nuevo en `noBackupFilesDir`); para el
criterio 4 "el teléfono" se simuló editando el sidecar de A en hp (`position`, `playedAt=ahora`).
**whitedot (teléfono real): pendiente — no estaba conectado por adb; pasos al final.**

| # | Criterio (spec §7 / plan Tarea 12) | Resultado | Evidencia |
|---|---|---|---|
| 1 | Alta de fuente, perfil, lista de 18, descarga de "El túnel", reproducción con capítulos y portada | PASS | `shot11` "Connected: 18 entries found"; `shot12`/`shot13` perfil `prueba`; `shot19` 18 tarjetas nube; `shot22` libro con portada y 4:11:46; `shot23` player "Capítulo 1" (chpl) |
| 2 | Matar app + reiniciar: posición conservada | PASS | perfil `otro`: play/pausa → `content2` 646 ms; igual tras `force-stop` y tras `adb reboot` (`c-07`, `c-08`) |
| 3 | Sidecar en hp tras pausar | PASS | `hp:~/audiolibros-sync/prueba/sync-d38d97c7-….json`: `label: prueba · sdk_gphone64_x86_64`, `place {file 0, position 29092}`, `sessions: 1` |
| 4 | 2.º dispositivo, mismo perfil: snackbar y toma de posición; deshacer | PASS | B retoma 29092 en silencio al descargar (libro no actual, decisión 6). Con el libro actual y el sidecar de A adelantado: al volver a la app queda estacionado (DB sin cambio), al abrir el player salta (120000→240000→360000) con "Jumped to chapter 1 · 6:00(prueba · sdk_gphone64_x86_64)" + Undo (`b-07`); Undo vuelve a 240000 con `lastPlayedAt=ahora` y en hp el sidecar de B (240000 @ ahora) es más nuevo que el de A (360000) → el teléfono saltaría atrás. Copy corregido (`80127c4`) y verificado con el APK final: "Jumped to chapter 2 · 4:56 (prueba · sdk_gphone64_x86_64)" (`c-09`) |
| 5 | 2.º dispositivo, otro perfil: no se mueve | PASS | `pm clear` → Añadir › Servidor → "Connected: 18 entries found" → picker lista `prueba` → nuevo perfil `otro` → El túnel descargado, `content2` posición 0 / `lastPlayedAt` EPOCH; hp `otro/sync-410eee7e-….json` sin lugares (`c-06`) |
| 6 | Teléfono de la familia por LAN sin Tailscale | PASS (equivalente) | la fuente se dio de alta con la URL LAN `192.168.1.250:5010` desde el AVD (dos veces) |
| 7 | Cortar red a mitad de una descarga de 1 GB y reanudar; tamaño final igual al servidor | PASS | "Una breve historia de casi todo": modo avión a 230 880 928 bytes → worker `IOException` → `RETRY`; al volver la red reanuda desde el `.part` (262 MB a +10 s, nunca 0) → Downloaded en ~58 s; 1 170 145 836 bytes local = servidor (`crit7.log`) |
| 8 | Credencial equivocada | PASS | `e2e-04-wrong-password.png`: "Wrong user or password", Save deshabilitado; nada se rompe |
| 9 | `voiceUnitTest` + `lintKotlin` verdes | PASS | 794 tests; 2 fallaron solo bajo carga de la suite completa (`VoicePlayerTest forceSeekToPrevious 2s window`, `ListeningLogViewModelTest a play after a normal pause`: Turbine 3 s) y pasan solos (23/23, 12/12); lint verde tras renombrar un parámetro (`bfdcd30`) |

Extra observado: al cambiar de perfil `otro` → `prueba` con El túnel escuchado localmente después
que en `prueba`, la posición local (más reciente) ganó y **no** se exportó al perfil `prueba`
(regla de corte por cambio de perfil, `46ab8b9`).

## Hallazgos corregidos durante el E2E (ya commiteados)
- Cleartext HTTP bloqueado por defecto → `network_security_config.xml` (Tarea 10).
- `NetworkOnMainThreadException` al leer bodies → `WebDavClient` en `Dispatchers.IO` (Tarea 10).
- `ParserConfigurationException` (`secure-processing`) en el parser XML de Android → features en try/catch (Tarea 10).
- El scanner no veía la carpeta de descargas: `RealCachedDocumentFileFactory` ignoraba `file://` → bifurca por scheme (Tarea 11).
- Las sesiones no llegaban al sidecar hasta el siguiente cambio → `allSessions()` dispara la sync (Tarea 11).
- El snackbar de toma nunca se veía: el `LaunchedEffect` tenía como key el aviso y lo borraba antes de mostrarlo → un efecto de larga vida que colecta los avisos (`54cceab`).
- El aviso numeraba archivos y no marcas chpl, y perdía el espacio del label (`80127c4`).
- Pasada de fixes del review final (`378cb23`, `46ab8b9`): ver ledger `Final:`.

## Notas del entorno
- El emulador (qemu) segfaulteó 3 veces con `-gpu swiftshader_indirect` al lanzar la app; estable con `-gpu host -no-window`.
- Con `-no-window`, el primer arranque tras `pm clear` o reboot muestra "isn't responding" (main thread ocioso en los traces, `Skipped 100 frames` del debug build en frío); con "Wait" y ~20 s sin tocar, la app sigue normal.

## Pendiente para whitedot (lo hace el usuario)
1. Activar depuración USB (o inalámbrica) en whitedot y conectar a 60super: `adb devices` debe listarlo.
2. `cd ~/projects/audiolibros && ./gradlew :app:installLibreDebug` (JDK 21).
3. Biblioteca › Añadir › Servidor → `http://100.123.45.30:5010/` (tailnet) · usuario `casa` · contraseña en `hp:~/srv/audiolibros-webdav/.password` → Probar conexión → Guardar → perfil **nuevo** (ej. tu nombre; `prueba` y `otro` son del AVD).
4. Descargar "El túnel", escuchar 1 min, pausar; en hp: `ls ~/audiolibros-sync/<perfil>/`.
5. Para ver el aviso "Saltaste a Cap. N…": abrir el mismo libro en el AVD con el mismo perfil, escuchar más allá, pausar; en el teléfono volver a la app y abrir el player.
