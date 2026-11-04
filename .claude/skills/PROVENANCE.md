# Skills de terceros en este repo

Copias **congeladas** (no auto-actualizan) de skills auditadas antes de instalar.
Fecha de auditoría: 2026-11-04.

## Origen

| Skill | Repo | Commit | Fecha |
|---|---|---|---|
| `evaluate`, `fortify`, `include`, `articulate`, `organize`, `journey`, `specify` | https://github.com/ghaida/intent (CC0 1.0) | `1806110106a472bc588d7a8a2b7e3d39aee4a4b8` (v1.7.4) | 2026-11-04 |
| `impeccable` (solo `SKILL.md` + `reference/`) | https://github.com/pbakaus/impeccable (Apache 2.0) | HEAD del 2026-11-04, v4.8.0 | 2026-11-04 |

## Por qué congeladas

- **intent**: el instalador por marketplace auto-actualiza y el clasificador de
  seguridad lo frenó. Copia manual = inmune a updates upstream, sin hooks ni
  subagentes registrados.
- **impeccable**: su plugin registra hooks PreToolUse/PostToolUse/Stop que
  descargan y ejecutan un binario precompilado en cada edición, más telemetría
  opt-out. Se copió **solo el texto**: no se incluyó `scripts/` (el launcher que
  baja el motor) ni `hooks/`. Sin binario, sin ejecución automática.
  Para el motor completo habría que compilar `crates/` y apuntar `IMPECCABLE_BIN`.

## Auditoría

Informes completos: sesión del 2026-11-04. Resumen veredictos:
PFD (instalado como plugin) = limpio; intent = limpio (sin hooks registrados,
agents sin Bash); impeccable = no apto como plugin (hooks + binario opaco).

Ninguna de estas copias contiene scripts ejecutables:

```bash
find .claude/skills \( -name '*.sh' -o -name '*.py' -o -name '*.js' -o -name '*.mjs' \)
# (vacío)
```
