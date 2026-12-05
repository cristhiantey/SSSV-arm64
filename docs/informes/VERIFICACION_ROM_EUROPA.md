# Verificación del ROM Europa — SSSV Mali v0.1

**Fecha:** 2026-12-04 (21:39–21:45, São Paulo)
**ROM verificado (solo lectura, en su ruta original, sin copiar ni mover):**
`~/workspace/user/files/SpaceStation_Silicon_Valley__Europe___En_Fr_De_Es_It_Nl_Pt__2_hwk3.z64`
**Proyecto:** `~/workspace/sssv-recompilado-apk/upstream/` (Cellenseres/SSSV_Recomp, fork de SSSV: Recompiled)

> **ACTUALIZACIÓN 2026-12-04 21:40 — EL ROM USA 1.0 YA ESTÁ DISPONIBLE Y ES VÁLIDO.**
> El usuario pasó después el ROM USA: `~/workspace/user/files/SpaceStation_Silicon_Valley__USA__3_xjlq.z64`
> (8.388.608 bytes, código `NSVE`, región `0x45`, CRC `BFE23884/EF48EAAF`, entrypoint `0x80125900`).
> Verificado en este informe: **SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b` — coincide exacto con `sssv.us.yaml:1`**,
> y **XXH3-64 `0x912A068AADB0D0C5` — coincide exacto con `rom_hash` de `src/main/main.cpp:660`**.
> El USA 1.0 pasa todas las validaciones del proyecto (hash, SHA-1, código, entrypoint) y es el ROM que debe usar el build.
> **La Europa queda descartada.** El resto de este informe se conserva como documentación de por qué la Europa no servía.
> Ningún ROM se copió a ningún repo ni al APK.

---

## 1. Qué valida exactamente el proyecto

| Elemento | Archivo | Valor exigido |
|---|---|---|
| Hash del ROM (runtime) | `src/main/main.cpp:660` (`supported_games[0].rom_hash`) | `0x912A068AADB0D0C5` (XXH3-64 bits sobre el archivo completo; `lib/N64ModernRuntime/librecomp/src/recomp.cpp:164-167`) |
| Nombre interno (runtime, si falla el hash) | `src/main/main.cpp:661` (`.internal_name`) | `"SILICON VALLEY"` (14 caracteres, mayúsculas) |
| ID del juego | `src/main/main.cpp:663` (`.game_id`) | `sssv.n64.us.1.0` |
| Tipo de guardado | `src/main/main.cpp:665` (`.save_type`) | `recomp::SaveType::Eep4k` (EEPROM 4 kbit) |
| Entrypoint | `sssv.us.toml` (`[input] entrypoint`) y `SSSVRecompSyms/sssv.us.syms.toml:9` (`recomp_entrypoint`) | `0x80125900` |
| SHA-1 del ROM (decomp/splat) | `sssv.us.yaml:1` (`sha1:`) | `e5e09205aa743a9e5043a42df72adc379c746b0b` |
| Símbolos de recompilación | `SSSVRecompSyms/sssv.us.syms.toml` (1.815 funciones) + `sssv.us.datasyms.toml` (14.201 símbolos de datos) | Direcciones VRAM de la build **USA 1.0** |
| Segmentos/overlays | `sssv.us.yaml` (213.941 bytes, segmentos `header`/`boot`/`main`/overlays 0x01 y 0x05, etc.) | Desplazamientos ROM y VRAM de la build **USA 1.0** |
| Parches con direcciones fijas | `sssv.us.toml` (`[[patches.hook]]`) | `dma_read` hook antes de VRAM `0x80129290`; `check_collision_against_animals_6C8C7C` hook antes de VRAM `0x802B75CC` |

**Regla del README del upstream (`README.md:83-84`):** «*You don't [choose a different ROM]. This project is **only** a port of Space Station Silicon Valley, and it will only accept one specific ROM: the US 1.0 version… This is not an emulator, and it cannot run any arbitrary ROM.*»

**Lógica de validación en runtime** (`librecomp/src/recomp.cpp:393-405`, `validate_rom`):
1. Si el XXH3-64 coincide → `Good`, el ROM se guarda y el juego arranca.
2. Si no coincide, compara el nombre interno en el offset `0x20` (14 caracteres) con `"SILICON VALLEY"`:
   - Igual → `IncorrectVersion` (mismo juego, otra versión).
   - Distinto → `IncorrectRom` (ROM incorrecto; el launcher lo rechaza).
3. Además, `check_stored_rom` (`recomp.cpp:198-207`) **borra** cualquier ROM guardado cuyo hash no coincida.

No hay ninguna ruta de código, ningún `GameEntry` alternativo y ningún archivo `sssv.eu.*` en el proyecto: solo existe **una** entrada en `supported_games[]`.

---

## 2. Comparación: ROM Europa (usuario) vs. lo esperado (USA 1.0)

| Campo | USA 1.0 esperado | Europa del usuario | ¿Coincide? |
|---|---|---|---|
| Tamaño | 8.388.608 bytes (8 MiB) | 8.388.608 bytes | ✅ mismo tamaño |
| Magic (offset 0x00) | `80 37 12 40` (.z64 big-endian) | `80 37 12 40` | ✅ |
| Nombre interno (offset 0x20) | `SILICON VALLEY` (mayúsculas) | `Silicon Valley` (mixto, resto espacios) | ❌ distinto (sensible a mayúsculas) |
| Código de juego (offset 0x3B) | `NSVE` (E = Norteamérica) | `NSVP` (P = PAL/Europa) | ❌ |
| Byte de región (offset 0x3E) | `0x45` ('E') | `0x50` ('P') | ❌ |
| Versión (offset 0x3F) | `0x00` | `0x00` | ✅ |
| Entrypoint (offset 0x08) | `0x80125900` | `0x80125900` | ✅ misma dirección (pero el código que hay ahí difiere) |
| Checksums cabecera CRC1/CRC2 | `BFE23884 / EF48EAAF` | `FC70E272 / 08FFE7AA` | ❌ (estos CRC son los de **USA 1.1**, no los de USA 1.0) |
| SHA-1 | `e5e09205aa743a9e5043a42df72adc379c746b0b` | `23710541bb3394072740b0f0236a7cb1a7d41531` | ❌ |
| SHA-256 | — | `0b13e3a0d4c7eaeda6556fdcad9bf0e6aefad2696c827a820786bb123e9387b0` | — |
| XXH3-64 (hash librecomp) | `0x912A068AADB0D0C5` | `0x9113E8C8669617A4` (calculado con `xxhash.h` del propio repo) | ❌ |

**Qué parte de la validación fallaría, en orden:**

1. **Hash librecomp — FALLA.** `0x9113E8C8669617A4 ≠ 0x912A068AADB0D0C5`. El launcher rechaza el ROM antes de arrancar, y si hubiera una copia guardada, la borraría.
2. **Nombre interno — FALLA.** `"Silicon Valley" ≠ "SILICON VALLEY"` (comparación sensible a mayúsculas). Por tanto el error clasificado es `RomValidationError::IncorrectRom` (ROM incorrecto), **no** `IncorrectVersion`. El juego ni siquiera se reconoce como «el mismo juego en otra versión».
3. **Entrypoint — la dirección coincide pero el contenido no.** `0x80125900` es igual en ambas builds, pero el código a partir de ahí difiere: la prueba de recompilación (§4) demuestra que las funciones USA ya no cuadran con el código Europa a las pocas funciones del arranque.
4. **Símbolos — FALLAN.** Los 1.815 símbolos de función y 14.201 símbolos de datos USA apuntan a direcciones que en la build Europa contienen otro código u otros datos (ver §4: `UnpackRNC` ya no recompila).

Detalle relevante: los CRC `FC70E272/08FFE7AA` de este ROM Europa son **idénticos a los de USA 1.1** según la tabla de versiones del proyecto de decompilación (mkst/sssv). Es decir, la build Europa es hermana de la USA 1.1, no de la USA 1.0 que exige el port — y ni siquiera la USA 1.1 está aceptada por el proyecto.

---

## 3. ¿Podría adaptarse la versión Europa? Qué haría falta

**Soporte EU en el proyecto de recompilación (upstream): NO EXISTE.**
- Búsqueda en todo `upstream/` (`.toml`, `.yaml`, `.md`, `.cpp`, `.h`): cero archivos `sssv.eu.*`, cero menciones a una versión EU/PAL como objetivo. Las únicas menciones a «Pal»/«Europe» son símbolos de libultra (`osViModePalLan1`, `osViModeMpalLan1`, `gEuropeSegmentBase`) que ya existen dentro del ROM USA 1.0; no son soporte EU.
- README del upstream: solo acepta USA 1.0 (ver §1).

**Soporte EU en el proyecto de decompilación (mkst/sssv, fuente de los símbolos): EXISTE, pero mínimo.**
- El README de mkst/sssv documenta `Building EU Version`: colocar `baserom.eu.z64` y añadir `VERSION=eu` a cada `make`. Pero advierte literalmente: *«Note that whilst this will build the EU ROM, minimal effort has been made to decompile this version.»*
- Su tabla de versiones confirma este ROM: `P - European | FC70E272/08FFE7AA | 23710541bb3394072740b0f0236a7cb1a7d41531 | EU | 1.37` (SHA-1 idéntico al calculado aquí).
- También documenta una diferencia estructural: *«In the EU ROM this section [Overlay1: selección de idioma e intro] is compiled without optimisation!»* — es decir, el layout de código del Overlay 1 Europa difiere del USA aunque el juego sea el mismo.

**Trabajo necesario para un port EU (estimación, no existe atajo):**

| Pieza | Qué habría que hacer |
|---|---|
| `sssv.eu.yaml` (splat) | Re-derivar todos los segmentos, desplazamientos ROM/VRAM y subsegmentos para la build EU (el `.us.yaml` tiene ~214 KB y cientos de entradas). |
| `sssv.eu.syms.toml` + `sssv.eu.datasyms.toml` | Re-derivar ~1.815 funciones y ~14.201 símbolos de datos en sus direcciones EU. El decomp EU está «con esfuerzo mínimo», así que no hay un juego de símbolos EU emparejado listo para reutilizar: habría que hacer el trabajo de emparejamiento desde casi cero. |
| `sssv.eu.toml` (N64Recomp) | Nuevo entrypoint (si cambia), nuevos hooks de parches: `dma_read` (USA `0x80129290`) y `check_collision_against_animals_6C8C7C` (USA `0x802B75CC`) hay que re-localizarlos en EU. |
| `src/main/main.cpp` | Añadir un segundo `GameEntry`: nuevo `rom_hash` (XXH3-64 EU = `0x9113E8C8669617A4`), `game_id` tipo `sssv.n64.eu.1.0`, `internal_name` `"Silicon Valley"`. |
| PAL 50 Hz | Re-trabajar temporización: el juego PAL corre a 50 Hz frente a 60 Hz NTSC; la sincronización audio–visual y la lógica dependiente de frames (el upstream presume timings NTSC corregidos) habría que revisarla. |
| Idiomas | La build EU trae 7 idiomas (En/Fr/De/Es/It/Nl/Pt) con selector de idioma en el Overlay 1 (sin optimizar); el flujo de arranque y los textos difieren del USA. |
| QA | Partida completa de principio a fin en EU para cazar regresiones de símbolos mal emparejados. |

**Cuantificación:** no es un cambio de configuración ni de un par de archivos; es rehacer el trabajo de emparejamiento de símbolos y segmentos para una segunda build del juego, del orden de **semanas de trabajo de ingeniería inversa por alguien con experiencia en N64Recomp/splat**, partiendo de un decomp EU declarado «con esfuerzo mínimo». El port USA 1.0 existente no se puede reutilizar tal cual: la prueba de §4 demuestra que ni siquiera recompila.

---

## 4. Prueba controlada con N64Recomp (ROM Europa + config USA)

**Método (sin copiar el ROM a ningún repo ni al APK):**
- Copia temporal del `.toml` en `/tmp/sssv_eu_test/sssv.eu.toml`, con `rom_file_path` absoluto apuntando al ROM **en su ruta original** y `symbols_file_path` absoluto al `sssv.us.syms.toml` del proyecto. Salida a `/tmp/sssv_eu_test/RecompiledFuncs/`.
- Binario ya compilado: `~/workspace/sssv-recompilado-apk/work/host-tools/N64RecompSource/cmake-build/N64Recomp`
- Comando: `cd /tmp/sssv_eu_test && N64Recomp sssv.eu.toml`
- Log completo: `/tmp/sssv_eu_test/n64recomp_eu.log` (10 líneas)

**Resultado: FALLO, código de salida 1.** Salida exacta (íntegra):

```
[Warn] Function func_8012A588 is branching outside of the function (to 0x8012A760)
[Warn] Function func_8012A588 is branching outside of the function (to 0x8012A760)
[Warn] Function no_controller_message is branching outside of the function (to 0x8012A87C)
[Warn] Function draw_rectangle is branching outside of the function (to 0x8012B100)
Unhandled branch in UnpackRNC at 0x8012B148 to 0x8012B1A4
Error in recompiling UnpackRNC, clearing output file
Error recompiling UnpackRNC
Function count: 1812
Working dir: /tmp/sssv_eu_test
[Info] Indirect tail call in recomp_entrypoint
```

**Interpretación:**
- N64Recomp **no valida el hash del ROM**: intenta recompilar lo que le den con los símbolos USA. Por eso el fallo no es «ROM incorrecto» sino un error de recompilación.
- El fallo llega muy pronto: a la 5.ª función con problemas (`UnpackRNC`, descompresión RNC de assets), un salto a `0x8012B1A4` cae fuera de la función según los límites USA. Las funciones USA ya no coinciden con el código Europa casi desde el arranque (4 avisos previos de saltos fuera de función).
- Salida parcial e inutilizable: `funcs.h` quedó en **0 bytes** (borrado al fallar), solo quedaron `funcs_0.c` (463.551 bytes) y `funcs_1.c` (65.683 bytes) parciales. No hay build.
- Los artefactos de la prueba quedaron solo en `/tmp/sssv_eu_test/`; el ROM no se copió a `upstream/`, `android-port/` ni a ningún repo, y no se incluyó en ningún APK.

---

## 5. Conclusión

**La Europa queda descartada y el USA 1.0 es el válido: el usuario ya entregó el ROM USA 1.0 (`SpaceStation_Silicon_Valley__USA__3_xjlq.z64`, SHA-1 y hash XXH3-64 exactos, código NSVE), así que el build puede seguir con ese ROM y la Europa no se usa. La Europa no servía para este port — el proyecto solo acepta USA 1.0, su hash y su nombre interno fallan, y la recompilación con símbolos USA se rompe ya en `UnpackRNC` — y adaptarla habría exigido rehacer el trabajo de símbolos, segmentos, parches y validación PAL para una segunda build (semanas de ingeniería inversa).**
