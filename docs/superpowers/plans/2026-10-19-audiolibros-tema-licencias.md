# Audiolibros — Plan 2a: tema (negro OLED) y licencias sin crash — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Un selector de tema Sistema / Claro / Oscuro / Negro OLED siempre visible en Ajustes › Apariencia, y la pantalla "Licencias de código abierto" sin crash.

**Architecture:** Un `ThemeMode` en DataStore sustituye al booleano `darkTheme` (que solo se mostraba en Android < 10). `core/ui` lo lee para decidir claro/oscuro y, en Negro OLED, oscurece los fondos del esquema a `#000000`; el inicializador fija el modo noche de AppCompat para que diálogos y barras sigan. La pantalla de licencias pasa a AboutLibraries 14.1.0 con el plugin `.android` (que genera `R.raw.aboutlibraries`); si la 14.1.0 no cuadra con Compose 1.12, pantalla propia sobre `aboutlibraries-core`.

**Tech Stack:** Kotlin 2.3.21, AGP 9.2, Compose BOM 2026.09 (foundation 1.12.1), Material 3 (`darkColorScheme`/`dynamicDarkColorScheme`), DataStore + kotlinx.serialization, Metro DI, AppCompat `AppCompatDelegate`, AboutLibraries 14.1.0, tests JVM con kotest/molecule/turbine.

**Spec:** descripción aprobada en chat el 2026-10-19 (no hay documento de diseño; es un cambio chico). Texto aprobado:

> **1. Tema con negro OLED.** `ThemeMode` {Sistema, Claro, Oscuro, Negro OLED} en DataStore (default Sistema; el booleano viejo se ignora: solo existía en Android < 10). `isDarkTheme()` y `VoiceTheme` lo leen: Sistema sigue al celular; Claro/Oscuro fuerzan; Negro OLED = esquema oscuro (dinámico en Android 12+) con `background`/`surface` y los `surfaceContainer*` en `#000000`/casi negro, texto claro. Al arrancar y al cambiar, `AppCompatDelegate.setDefaultNightMode`. En Ajustes › Apariencia la fila "Tema oscuro" (escondida) se vuelve "Tema" siempre visible con el valor actual; tap → diálogo con 4 opciones. Strings en/es. Tests: regla `ThemeMode → oscuro/claro` dada la configuración del sistema, esquema negro con fondo `#000000`, ViewModel guarda la elección.
> **2. Licencias sin crash.** AboutLibraries 14.1.0 y plugin `.android`, `LibrariesContainer(libraries)` con el raw resuelto por nombre desde features/settings, `tools:keep` del raw. Verificación en el emulador; si 14.1.0 no cuadra con Compose 1.12, pantalla propia simple con `aboutlibraries-core`.
> Decisiones: default Sistema; Negro OLED apaga el color dinámico de fondo pero conserva el acento del sistema; sin migración del booleano viejo.

## Global Constraints

- `-Werror` con el return-value checker de Kotlin: resultados no usados se consumen (`.let { }`, `@IgnorableReturnValue`).
- `ktlint` + compose-rules (`lintKotlin`): parámetros lambda en presente, sin lambdas de parámetro directas en efectos, líneas ≤ 140.
- Strings nuevos en `values/strings.xml` (en) y `values-es/strings.xml`; `pref_theme_dark` se conserva (40 locales lo traducen).
- Rama de trabajo: `feat/plan2-tema-licencias` desde `main` (`40ed301`). Builds uno a la vez; emulador apagado durante `voiceUnitTest`.
- Test command por módulo: `./gradlew :<módulo>:testDebugUnitTest :<módulo>:lintKotlin`; suite completa al final: `./gradlew voiceUnitTest lintKotlin`.

## Review Focus

1. **Android 12+ con color dinámico y Negro OLED:** el acento (primary/secondary) sigue siendo el del sistema y solo los fondos son negros; una tarjeta elevada (`surfaceContainer*`) no debe quedar invisible sobre negro. → Tarea 1 (test `black keeps the base accents and darkens every surface tone`).
2. **Sistema cambia de claro a oscuro con la app abierta en modo Sistema:** la app sigue sin reiniciar (`isSystemInDarkTheme()` recompone). → Tarea 1 (test `SYSTEM follows the system, LIGHT and DARK do not`).
3. **Cambiar tema con la hoja de Apariencia abierta:** el diálogo cierra y la hoja recompone con el nuevo esquema, sin crash. → Tarea 2 (test del ViewModel: el diálogo se cierra al elegir; verificación en AVD).
4. **`R.raw.aboutlibraries` ausente** (plugin mal aplicado, shrinker): la pantalla muestra lista vacía, no crash. → Tarea 3 (id resuelto por nombre; `0` → lista vacía).
5. **Restaurar un backup hecho con la app vieja** (`darkTheme` booleano en el snapshot, sin `themeMode`): el tema queda en Sistema, nada falla. → Tarea 1 (default del snapshot).

---

### Task 1: `ThemeMode` en datos y en el tema de `core/ui`

**Files:**
- Create: `core/data/api/src/main/kotlin/voice/core/data/ThemeMode.kt`
- Create: `core/data/api/src/test/kotlin/voice/core/data/ThemeModeTest.kt`
- Modify: `core/data/api/src/main/kotlin/voice/core/data/store/StoreQualifiers.kt` (añadir `ThemeModeStore` junto a `DarkThemeStore`)
- Modify: `core/data/impl/src/main/kotlin/voice/core/data/store/StoreModule.kt` (proveedor, patrón de `gridMode`)
- Modify: `core/data/impl/src/main/kotlin/voice/core/data/store/snapshot/SettingsSnapshotter.kt` (añadir `themeMode` al snapshot con el patrón de `darkTheme`; default `SYSTEM` al leer un snapshot sin el campo) y su test si existe
- Create: `core/ui/src/main/kotlin/voice/core/ui/BlackColorScheme.kt`
- Create: `core/ui/src/test/kotlin/voice/core/ui/BlackColorSchemeTest.kt`
- Modify: `core/ui/build.gradle.kts` (añadir `testImplementation(libs.bundles.testing.jvm)`)
- Modify: `core/ui/src/main/kotlin/voice/core/ui/SharedGraph.kt`, `isDarkTheme.kt`, `VoiceTheme.kt`, `UIAppStartInitializer.kt`
- Delete: `core/ui/src/main/kotlin/voice/core/ui/DarkThemeSettable.kt` (último uso en Tarea 2: `SettingsViewModel`; borrar el archivo al final de la Tarea 2)

**Interfaces:**
- Consumes: `VoiceDataStoreFactory.create(serializer, defaultValue, fileName)`; `rootGraphAs<SharedGraph>()`.
- Produces:
  - `@Serializable public enum class ThemeMode { SYSTEM, LIGHT, DARK, BLACK }` con `public fun ThemeMode.resolvesToDark(systemDark: Boolean): Boolean` (SYSTEM → `systemDark`, LIGHT → false, DARK/BLACK → true) en `core/data/api`.
  - `@Qualifier public annotation class ThemeModeStore`; proveedor `@ThemeModeStore DataStore<ThemeMode>` (archivo `"themeMode"`, default `SYSTEM`, sin migraciones).
  - `core/ui`: `fun ColorScheme.black(): ColorScheme`; `@Composable fun currentThemeMode(): ThemeMode`; `fun ThemeMode.nightMode(): Int` (SYSTEM → `MODE_NIGHT_FOLLOW_SYSTEM`, LIGHT → `MODE_NIGHT_NO`, DARK/BLACK → `MODE_NIGHT_YES`); `isDarkTheme()` pasa a usar `currentThemeMode().resolvesToDark(isSystemInDarkTheme())`; `SharedGraph.themeModeStore: DataStore<ThemeMode>` (reemplaza `useDarkThemeStore`).

- [ ] **Step 1: Test de la regla claro/oscuro**

```kotlin
// core/data/api/src/test/kotlin/voice/core/data/ThemeModeTest.kt
class ThemeModeTest {
  @Test
  fun `SYSTEM follows the system, LIGHT and DARK do not`() {
    ThemeMode.SYSTEM.resolvesToDark(systemDark = true) shouldBe true
    ThemeMode.SYSTEM.resolvesToDark(systemDark = false) shouldBe false
    ThemeMode.LIGHT.resolvesToDark(systemDark = true) shouldBe false
    ThemeMode.DARK.resolvesToDark(systemDark = false) shouldBe true
    ThemeMode.BLACK.resolvesToDark(systemDark = false) shouldBe true
  }
}
```

- [ ] **Step 2: Verificar que falla**

Run: `./gradlew :core:data:api:testDebugUnitTest --tests "*ThemeModeTest*"`
Expected: FAIL de compilación, `Unresolved reference 'ThemeMode'`.

- [ ] **Step 3: Implementar `ThemeMode` + `resolvesToDark`, el qualifier y el proveedor del store; añadir `themeMode` al `SettingsSnapshotter`**

`StoreModule`: `factory.create(ThemeMode.serializer(), ThemeMode.SYSTEM, "themeMode")`. Snapshotter: campo opcional con default `SYSTEM` para snapshots viejos (Review Focus 5); si el snapshotter tiene test, añadir el caso "snapshot sin themeMode → SYSTEM".

- [ ] **Step 4: Verificar que pasa**

Run: `./gradlew :core:data:api:testDebugUnitTest :core:data:impl:testDebugUnitTest`
Expected: PASS (incluye el test del snapshot si se añadió).

- [ ] **Step 5: Test del esquema negro**

```kotlin
// core/ui/src/test/kotlin/voice/core/ui/BlackColorSchemeTest.kt
class BlackColorSchemeTest {
  @Test
  fun `black keeps the base accents and darkens every surface tone`() {
    val base = darkColorScheme(primary = Color(0xFF80CBC4))
    val black = base.black()
    black.primary shouldBe base.primary
    black.background shouldBe Color.Black
    black.surface shouldBe Color.Black
    black.surfaceContainerLowest shouldBe Color.Black
    // las capas elevadas siguen distinguibles sobre negro, pero casi negras
    listOf(black.surfaceContainerLow, black.surfaceContainer, black.surfaceContainerHigh, black.surfaceContainerHighest)
      .zipWithNext { lower, higher -> higher.luminance() > lower.luminance() }
      .all { it } shouldBe true
    black.surfaceContainerHighest.luminance() shouldBeLessThan 0.05f
    black.onBackground shouldBe base.onBackground
  }

  @Test
  fun `night mode follows the theme mode`() {
    ThemeMode.SYSTEM.nightMode() shouldBe AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    ThemeMode.LIGHT.nightMode() shouldBe AppCompatDelegate.MODE_NIGHT_NO
    ThemeMode.DARK.nightMode() shouldBe AppCompatDelegate.MODE_NIGHT_YES
    ThemeMode.BLACK.nightMode() shouldBe AppCompatDelegate.MODE_NIGHT_YES
  }
}
```

- [ ] **Step 6: Verificar que falla**

Run: `./gradlew :core:ui:testDebugUnitTest`
Expected: FAIL de compilación, `Unresolved reference 'black'` / `'nightMode'`.

- [ ] **Step 7: Implementar `black()`, `nightMode()`, `currentThemeMode()`; reescribir `isDarkTheme()`, `VoiceTheme` y `UIAppStartInitializer`**

`black()`: `copy(background = Black, surface = Black, surfaceDim = Black, surfaceContainerLowest = Black, surfaceContainerLow = 0xFF0A0A0A, surfaceContainer = 0xFF111111, surfaceContainerHigh = 0xFF181818, surfaceContainerHighest = 0xFF202020, surfaceBright = 0xFF202020, surfaceVariant = 0xFF181818)`; todo lo demás del esquema base. `VoiceTheme`: `val mode = currentThemeMode()`; oscuro si `mode.resolvesToDark(isSystemInDarkTheme())`; esquema oscuro = dinámico en ≥ 31 o `darkColorScheme()`, y `.black()` si `mode == BLACK`; claro como hoy. `UIAppStartInitializer`: siempre (sin `DARK_THEME_SETTABLE`) `themeModeStore.data.distinctUntilChanged().onEach { AppCompatDelegate.setDefaultNightMode(it.nightMode()) }.launchIn(scope)`. `currentThemeMode()`: `rootGraphAs<SharedGraph>().themeModeStore.data.collectAsState(initial = ThemeMode.SYSTEM, context = Dispatchers.Unconfined).value` (mismo patrón que `isDarkTheme` hoy).

- [ ] **Step 8: Verificar que pasa**

Run: `./gradlew :core:ui:testDebugUnitTest :core:ui:lintKotlin :core:data:api:lintKotlin :core:data:impl:lintKotlin`
Expected: PASS, BUILD SUCCESSFUL.

- [ ] **Step 9: Commit**

```bash
git add core/data core/ui
git commit -m "feat(theme): ThemeMode store with a black OLED scheme"
```

---

### Task 2: Selector de tema en Ajustes › Apariencia

**Files:**
- Modify: `features/settings/src/main/kotlin/voice/features/settings/SettingsViewState.kt` (`themeMode: ThemeMode` en lugar de `useDarkTheme`/`showDarkThemePref`; `Dialog.ThemeMode`)
- Modify: `features/settings/src/main/kotlin/voice/features/settings/SettingsListener.kt` (`onThemeRowClick()`, `setThemeMode(mode: ThemeMode)` en lugar de `toggleDarkTheme()`; `noop()`)
- Modify: `features/settings/src/main/kotlin/voice/features/settings/SettingsViewModel.kt` (`@ThemeModeStore themeModeStore: DataStore<ThemeMode>` en lugar de `useDarkThemeStore`; sin `DARK_THEME_SETTABLE`)
- Rename: `features/settings/src/main/kotlin/voice/features/settings/views/DarkThemeRow.kt` → `ThemeRow.kt` (`ThemeRow(currentMode, onClick)` + `ThemeDialog(currentMode, onModeSelect, onDismiss)`)
- Modify: `features/settings/src/main/kotlin/voice/features/settings/views/AppearanceSettings.kt` (la fila siempre visible, tras `SettingsDivider()`), `views/Settings.kt` (dispatch de `Dialog.ThemeMode`, patrón de `LockscreenSliderMode`), previews que usen `useDarkTheme`
- Modify: `core/strings/src/main/res/values/strings.xml`, `values-es/strings.xml`
- Modify: `features/settings/src/test/kotlin/voice/features/settings/SettingsViewModelTest.kt`
- Delete: `core/ui/src/main/kotlin/voice/core/ui/DarkThemeSettable.kt`

**Interfaces:**
- Consumes: `ThemeMode`, `@ThemeModeStore` (Tarea 1).
- Produces: strings `pref_theme` ("Theme" / "Tema"), `theme_system` ("Follow the system" / "Seguir al sistema"), `theme_light` ("Light" / "Claro"), `theme_dark` ("Dark" / "Oscuro"), `theme_black` ("Black (OLED)" / "Negro (OLED)").

- [ ] **Step 1: Test del ViewModel**

```kotlin
@Test
fun `theme mode opens its dialog from the row and persists the choice`() = scope.runTest {
  backgroundScope.launchMolecule(RecompositionMode.Immediate) { viewModel.viewState() }.test {
    awaitItem().themeMode shouldBe ThemeMode.SYSTEM

    viewModel.onThemeRowClick()
    awaitItem().dialog shouldBe SettingsViewState.Dialog.ThemeMode

    viewModel.setThemeMode(ThemeMode.BLACK)
    viewModel.dismissDialog()
    val state = expectMostRecentItem()
    state.themeMode shouldBe ThemeMode.BLACK
    state.dialog shouldBe null
    themeModeStore.data.first() shouldBe ThemeMode.BLACK
  }
}
```

Fixture: `private val themeModeStore = MemoryDataStore(ThemeMode.SYSTEM)` reemplaza a `useDarkThemeStore` en el constructor.

- [ ] **Step 2: Verificar que falla**

Run: `./gradlew :features:settings:testDebugUnitTest --tests "*SettingsViewModelTest*"`
Expected: FAIL de compilación (`themeMode`, `onThemeRowClick`, `Dialog.ThemeMode` no existen).

- [ ] **Step 3: Implementar estado, listener, ViewModel, `ThemeRow`/`ThemeDialog`, dispatch en `Settings.kt`, strings; borrar `DarkThemeSettable.kt`**

`ThemeRow`: `ListItem` con icono `Icons.Outlined.DarkMode`, título `pref_theme`, `trailingContent = Text(stringResource(currentMode.toLabelRes()))`. `ThemeDialog`: `AlertDialog` con `Column(Modifier.selectableGroup())` y un `RadioButton` por `ThemeMode.entries` (copiar `LockscreenSliderDialog`). `toLabelRes()`: SYSTEM → `theme_system`, LIGHT → `theme_light`, DARK → `theme_dark`, BLACK → `theme_black`.

- [ ] **Step 4: Verificar que pasa**

Run: `./gradlew :features:settings:testDebugUnitTest :features:settings:lintKotlin :core:ui:lintKotlin`
Expected: PASS, BUILD SUCCESSFUL; `grep -rn "useDarkTheme\|DARK_THEME_SETTABLE\|toggleDarkTheme" --include=*.kt app core features` sin resultados fuera de `MigrationTests`/`SettingsSnapshotter`.

- [ ] **Step 5: Commit**

```bash
git add features/settings core/strings core/ui
git commit -m "feat(settings): theme selector with system, light, dark and black"
```

---

### Task 3: Licencias de código abierto sin crash

**Files:**
- Modify: `gradle/libs.versions.toml` (`aboutlibraries = "14.1.0"`; plugin id `com.mikepenz.aboutlibraries.plugin.android`)
- Modify: `features/settings/src/main/kotlin/voice/features/settings/views/OpenSourceLicensesScreen.kt`
- Create: `app/src/main/res/raw/keep.xml` (`<resources xmlns:tools="http://schemas.android.com/tools" tools:keep="@raw/aboutlibraries" />`)
- Fallback (solo si el Step 2 no compila/corre): Create `features/settings/src/main/kotlin/voice/features/settings/views/LicensesList.kt`; `features/settings/build.gradle.kts` cambia `aboutlibraries-compose-m3` por `aboutlibraries-core`.

**Interfaces:**
- Consumes: nada de las tareas anteriores.
- Produces: `OpenSourceLicensesScreen(onClose)` sin cambios de firma.

- [ ] **Step 1: Subir la versión y el plugin; adaptar la carga**

En `OpenSourceLicensesScreen`:

```kotlin
val context = LocalContext.current
val rawId = remember(context) { context.resources.getIdentifier("aboutlibraries", "raw", context.packageName) }
```

Con 14.1.0, cargar con el helper que exponga el artefacto (`rememberLibraries(rawId)` o `produceLibraries(rawId)`; comprobar con `javap`/el IDE sobre `aboutlibraries-compose-core`) y `LibrariesContainer(libraries = libraries, modifier = Modifier.fillMaxSize(), contentPadding = paddingValues)`. `rawId == 0` → `Libs(emptyList(), emptySet())`-equivalente (lista vacía), nunca excepción (Review Focus 4).

- [ ] **Step 2: Compilar y lanzar en el AVD**

Run: `./gradlew :features:settings:lintKotlin :app:assembleLibreDebug` y luego, con el emulador arrancado (`-gpu host`, con ventana y audio), `adb install -r app/build/outputs/apk/libre/debug/app-libre-debug.apk`; Ajustes › Licencias de código abierto.
Expected: BUILD SUCCESSFUL; la pantalla lista bibliotecas; `adb logcat -d -b crash` sin `FATAL EXCEPTION` de `mx.whitedot.audiolibros`.

- [ ] **Step 3 (solo si el Step 2 falla por metadata de Kotlin o `NoSuchMethodError`): pantalla propia**

`LicensesList(libraries: List<Library>, contentPadding)`: `LazyColumn` con `ListItem(headline = name, supporting = licenses.joinToString { it.name }, trailing = artifactVersion)`; carga con `Libs.Builder().withJson(context.resources.openRawResource(rawId).readBytes().decodeToString()).build()` de `aboutlibraries-core` en `remember`. Test: `LicensesListTest` con un JSON mínimo de dos bibliotecas → dos filas (molecule o Robolectric+Compose test; elegir el más barato en el módulo).

- [ ] **Step 4: Commit**

```bash
git add gradle/libs.versions.toml app/src/main/res/raw/keep.xml features/settings
git commit -m "fix(settings): open source licenses screen on AboutLibraries 14 (no FlowRow crash)"
```

---

### Task 4: Verificación en el AVD, suite completa y cierre

**Files:**
- Create: `docs/superpowers/plans/2026-10-19-audiolibros-tema-licencias-e2e.md`

**Interfaces:** ninguna.

- [ ] **Step 1: Suite completa y lint**

Run: con el emulador apagado, `./gradlew voiceUnitTest lintKotlin`
Expected: BUILD SUCCESSFUL (los tests upstream de timing que fallen bajo carga se repiten solos y se anotan).

- [ ] **Step 2: APK e instalación**

Run: `./gradlew :app:assembleLibreDebug`; emulador con ventana + audio (`emulator -avd ada_test -no-boot-anim -gpu host`); `adb install -r …`.
Expected: `Success`.

- [ ] **Step 3: Recorrido manual con capturas**

Ajustes › Apariencia › Tema: (a) Sistema con el AVD en claro → app clara; `adb shell cmd uimode night yes` → la app pasa a oscura sin reiniciar; (b) Claro con el sistema oscuro → app clara; (c) Oscuro; (d) Negro OLED → biblioteca, player y ajustes con fondo `#000000` (capturas; comprobar con `python3 -c` el píxel de fondo de la biblioteca ≈ (0,0,0)); el diálogo cierra al elegir y la hoja de Apariencia recompone sin crash; (e) Licencias abre y lista. `adb logcat -d -b crash` sin excepciones de la app.
Expected: los cinco puntos en PASS, capturas en el workspace del plan y la bitácora escrita.

- [ ] **Step 4: Commit de la bitácora**

```bash
git add docs/superpowers/plans/2026-10-19-audiolibros-tema-licencias-e2e.md
git commit -m "docs(e2e): theme selector and licenses screen on the AVD"
```
