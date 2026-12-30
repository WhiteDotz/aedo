# AGENTS.md

Aedo es un reproductor de audiolibros Android (Kotlin + Compose), fork GPL-3 de
VoicePlus. Sin cuenta ni DRM: biblioteca local, WebDAV y URL directa.

## Comandos

```bash
# Compilar el flavor libre (el que se instala en el teléfono)
./gradlew :app:assembleLibreDebug

# Tests de un módulo (lo normal mientras se edita)
./gradlew :core:playback:testDebugUnitTest
./gradlew :core:data:impl:testDebugUnitTest
./gradlew :core:scanner:testDebugUnitTest

# Suite crítica antes de empujar (playback, pantalla, persistencia,
# backup, escaneo, remoto, bookmarks, settings, temporizador de sueño)
./gradlew criticalTest

# Lint: debe quedar en 0 errores
./gradlew :app:lintLibreDebug
```

Flavors: `libre` y `proprietary`, dimensión `distribution`. Usar `libre`
para todo lo que no sea específico de Play Store.

## Reglas

- Kotlin, Compose, módulos por capa (`core/*`, `features/*`). Respetar la
  separación api/impl cuando existe.
- Textos de UI en recursos, nunca literales. `values-es` debe quedar completo.
- Lint en verde. Un cambio que agrega errores de lint no entra.
- No tocar `signing/` ni `keystore.properties`: están gitignored y sin copia
  en el repo. La firma release es local.
- No agregar dependencias sin justificarlo en el PR.
- Tests: el nombre del test describe la conducta, no el método.

## Invariantes del proyecto

- "Suena" ≠ "cuenta": la cola del temporizador reproduce pero no mueve la
  posición guardada (`SleepProgressGate`).
- La carátula de un libro remoto puede venir de imagen hermana, del MP4
  (`covr`) o de ID3 (`APIC`). Revisar todas antes de decir "no tiene portada".
- Un valor que consulta estado mutable (permiso, preferencia) se pide en el
  punto de uso; no se guarda en una propiedad.
- Los stores de estado efímero (`sleepStop`) quedan fuera de los backups y de
  `BackupRulesTest`.

## Entorno

- Compilar de a un módulo a la vez. Builds pesados en paralelo agotan la RAM.
- Emulador: `-gpu host -no-window`; sin `-no-audio`. `swiftshader_indirect`
  segfaultea qemu al abrir la app. En Gradle Managed Devices el emulador corre
  headless; pasar `-Pandroid.testoptions.manageddevices.emulator.gpu=host`.
- `adb shell input` está bloqueado por HyperOS en el teléfono del dueño: la
  verificación de UI en dispositivo la hace una persona.

## CI

`.github/workflows/ci.yml` corre screenshots, lint y unit (`voiceUnitTest`,
`lintKotlin` y `assembleLibreDebug` con APK artefacto + `build-metadata.txt`).
Instrumentation NO está en CI: es `workflow_dispatch` en
`.github/workflows/instrumentation.yml` (managed device API 33, best-effort en
el runner gratuito). El APK debug de CI usa firma determinista si existe el
secreto `AEDO_DEBUG_KEYSTORE_BASE64`; si no, cae a keystore efímero y no
actualiza instalaciones previas.

## Flujo de trabajo

- Un issue = un cambio acotado = un PR.
- El PR explica el qué y el porqué; los tests nuevos van en el mismo PR.
- No mezclar refactors con arreglos.
