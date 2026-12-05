# INFORME DE AVANCE EU — N64Recomp EU completa (runs 7–11)

**Fecha:** 2026-12-05 (São Paulo) · **ROM EU (solo lectura, no incluido):** `~/workspace/user/files/SpaceStation_Silicon_Valley__Europe___En_Fr_De_Es_It_Nl_Pt__2_1ftc.z64`
SHA-1 `23710541bb3394072740b0f0236a7cb1a7d41531` · XXH3-64 `0x9113E8C8669617A4` · NSVP · PAL 50 Hz · 7 idiomas · 8.388.608 bytes.
**ROM USA de referencia:** `~/workspace/sssv-recompilado-apk/upstream/sssv.us.z64` (SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b`).

**Estado: N64Recomp EU COMPLETA (exit 0). No hay APK EU.** Falta el pipeline de parches (datasyms EU), la validación del yaml y la compilación del juego EU completo.

---

## 1. Resultado

| Métrica | Valor |
|---|---|
| N64Recomp EU (config `n64recomp-eu/sssv.eu.v2.toml`) | **exit 0** (runs 7, 8, 9, 10 y 11; run 11 con hooks) |
| Funciones recompiladas | **1.821** (`Function count: 1821`) |
| Salida | `n64recomp-eu/RecompiledFuncs_v2/` — `funcs.h` (108.764 bytes, 1.729 declaraciones `recomp`) + **34 archivos `.c`, 30 MB** + `lookup.cpp` + `recomp_overlays.inl` |
| `RECOMP_FUNC` definidos | 1.663 (el resto son reimplementados/ignorados por el runtime) |
| Avisos (benignos) | `Ambiguous jal target 0x80294E70 in thread7` (entrada de overlay, fallback a lookup) · `Indirect tail call` en `recomp_entrypoint` y `func_0x80140E50` |
| Hooks | **2/2 confirmados y verificados en el código generado** (sección 4) |
| Syms EU v2 | `n64recomp-eu/sssv.eu.syms.v2.toml` — 1.821 funciones finales |
| Datasyms EU | **0 / 11.010** (USA tiene 11.010 en `SSSVRecompSyms/sssv.us.datasyms.toml`) |
| `sssv.eu.yaml` | Borrador, **sin validar con splat** (splat no instalado) |

Punto de partida de este ciclo: el syms parcial REA EU 100 (`n64recomp-eu/sssv.eu.syms.toml`, 275 funciones) fallaba en N64Recomp en `func_801282C4: No function found for jal target: 0x8012826C` (`advance_random_seed`). Ese fallo ya no existe.

---

## 2. El hallazgo que desbloqueó el run 7

**`mapa/func_match.csv` calculaba mal `eu_vram` en los overlays.** `analyze_eu.py` lo computaba como `USA_vram + (idx − USA_rom)`, mezclando la base USA con el offset de archivo EU. El desplazamiento de ROM (+0x2D90 en overlay2, +0x18B0 en overlay1) NO es el desplazamiento de VRAM (+0x20/+0x30). Error resultante: **+0x2D70 en overlay2, +0x1890 en overlay1**; `.main` no afectado.

Ejemplo: `set_fog_factor_and_color` — el csv decía EU `0x8029D344`; la dirección real es **`0x8029A5D4`** (USA `0x8029A5B4` + 0x20). La dirección del csv apuntaba a otra función, y su branch no se podía resolver: último error del run 6, `Unhandled branch in set_fog_factor_and_color at 0x8029D374 to 0x8029D868`.

**Corrección** (`build_eu_syms_v2.py`, rama `identical_*`): recomputar desde el desplazamiento de archivo registrado (`idx = USA_rom_offset + shift`; `eu_vram = EU_vram + (idx − EU_rom)`) y verificar que los bytes en la dirección recomputada coinciden; si no, `UNMAPPED`. Además se mantiene la lógica de «siguiente ocurrencia» para duplicados libultra idénticos.

También se corrigió de paso la interpretación del csv: `different_Xpct_words` significa X% de palabras **iguales** en el mismo offset (0,0% = la función se movió), no X% diferentes.

---

## 3. Syms EU v2 — cómo se construyeron

Scripts: `build_eu_syms_v2.py` (builder) + `fix_jal_targets.py` (ciclo de corrección jal/branch, idempotente) + config `n64recomp-eu/sssv.eu.v2.toml` (entrypoint `0x80125900`, `renamed = ["strncpy"]`, salida `RecompiledFuncs_v2`).

**Bases de sección EU usadas:** `.main` rom `0x1000` vram `0x80125900` size `0x388F0` · `.overlay1` rom `0x639DA0` vram `0x80294E70` size `0x6F4F0` · `.overlay2` rom `0x6A9290` vram `0x80294E70` size `0x130600`. Fines de código: main `0x8014D3B0`, ovl1 `0x8029AC30`, ovl2 `0x803A0510`. Desplazamientos: main +0x20 desde ~`0x80129B10`; overlay1 VRAM +0x20 / ROM +0x18B0 (código sin optimizar); overlay2 VRAM +0x20/+0x30, ROM +0x2D90/+0x2DA0.

**Método del builder** (por función USA, 1.812): idéntica → dirección EU recomputada; ≥50% palabras iguales en el mismo offset → misma dirección; si no, `shift_search` sobre starts de Ghidra + usa/+0x20/+0x30 puntuado por igualdad de palabras (≥60% + primera palabra); funciones diminutas (≤0x10) solo con coincidencia exacta; resoluciones manuales: `thread6_loop` → `0x80129DC0`, `__osCleanupThread` → `0x80141750`, `func_80327DA8_739458` → `0x80327DD8` (9/9 callers USA desplazados +0x30 jalan a `0x80327DD8`). Funciones solo-EU de Ghidra añadidas como `func_0xADDR` para cobertura de jal. Huecos ≤0x40 extendidos (epílogos compartidos); última función extendida hasta el fin de código de la sección (tope 0x100).

**Números del builder** (`n64recomp-eu/build_eu_syms_v2.json`):

| Método | Funciones |
|---|---|
| `shift_search` | 1.479 |
| `identical_shifted` | 228 |
| `identical_same` | 18 |
| `identical_shifted_next` | 13 |
| `same_addr_high_match` | 29 |
| manuales (Ghidra / forma jal / callers 9/9) | 3 |
| **Total mapeadas** | **1.770** |
| `UNMAPPED` | 42 (16 en overlay1 + diminutas/duplicadas perdedoras) |
| EU-only añadidas | 47 (350 solapadas descartadas, 1.706 duplicadas descartadas) |
| Baja confianza | 108 |
| **Total builder** | **1.817** |

**Ciclo de corrección** (`n64recomp-eu/syms_fixes.json`, 3 pasadas hasta 0):
- Pasada 1: 4 splits + **1 merge** (sección 5) · Pasada 2: 1 split + 1 extend · Pasada 3: 0 cambios (convergencia).
- Splits jal-probados: `__scSchedule` en `0x801386D4` y `0x80138624`, `load_level_texture_data` en `0x8031B3C0`, `func_0x802B75D4` en `0x802B75EC`.
- Lección registrada: los splits **solo** sobre targets probados por jal. Dividir incondicionalmente en starts de Ghidra rompió `__osException` (EU `0x8014134C`) y expuso `mfc0 $8` (BadVAddr) → `Unhandled cop0 register in mfc0: 8`. N64Recomp solo maneja COP0_Status en mfc0/mtc0; las funciones TLB/Count/Exception de libultra las salta/reimplementa el runtime (`ignored_funcs`/`reimplemented_funcs` en `symbol_lists.cpp`, p. ej. `osGetCount` en `librecomp/src/ultra_translation.cpp`).
- Los targets jal en VRAM compartida de overlays usan la sección del **llamante** (overlay1/overlay2 comparten VRAM `0x80294E70` con ROMs distintas; defaultear a overlay1 desensambló datos como código → error `swc2` en `func_0x8029CF10`).

**Total final: 1.821 funciones** (1.817 del builder + 4 splits − 1 merge + ajustes de extends).

---

## 4. Hooks — confirmados con direcciones EU

Formato correcto: `[[patches.hook]]` con `text` (código C inline), como en `upstream/sssv.us.toml`. Un array top-level `hooks = [...]` con `hook_func` es **ignorado en silencio** por N64Recomp (lo comprobé: run 10 salió exit 0 pero sin código de hook en la salida). La sintaxis TOML de este parser no admite tablas inline multilínea.

| Hook | USA | EU (confirmado) | Evidencia | Código generado (verificado) |
|---|---|---|---|---|
| `dma_read` | `0x80129290` | **`0x80129290`** (misma dirección; 78,6% palabras iguales, `same_addr_high_match`) | misma dirección + alta similitud | `load_overlays(ctx->r4, ctx->r5, ctx->r6);` primera línea de `dma_read` |
| `check_collision_against_animals_6C8C7C` | `0x802B75CC` | **`0x802B75EC`** | **5/5 callers USA jalan a `0x802B75EC` en EU** (sección 5) | `sssv_patch_trophy_collision_guard(rdram, ctx);` primera línea de la función |

---

## 5. Corrección de la función de colisiones (el caso que casi se mapea mal)

`shift_search` mapeó `check_collision_against_animals_6C8C7C` a EU `0x802B75FC` (85,9% de palabras iguales). **Estaba mal por 0x10.** La comprobación por callers lo demostró:

- Los 5 callers USA de `check_collision` (`0x802B7FE4`, `0x802B8074`, `0x8030E24C`, `0x8030E958`, `0x8037F410`), desplazados +0x30 en EU, jalan a **`0x802B75EC`**. Nadie llama a `0x802B75FC`.
- El desensamblado de EU `0x802B75EC` muestra el prólogo exacto de USA (`addiu $sp,$sp,-0x90; sw $ra,0x54($sp); sw $fp…`) y lógica real de colisión (tabla por `$s5`, bucle `lw $s5,($s5)`, comparaciones de coordenadas), sin llamar a `0x802B75FC`: es la función completa, no un wrapper. `0x802B75FC` es una función hermana de la familia de colisiones (cuerpo parecido, 85,9%).
- El `word_match` a 0x10 de desplazamiento puntúa alto porque las dos funciones comparten la mayor parte del cuerpo (mismo algoritmo, distinto inicio): **el caller cross-check es la verdad de base cuando hay familias de funciones parecidas**.

**Fix:** nuevo paso de merge en `fix_jal_targets.py`: una pieza de split diminuta (≤0x40) seguida inmediatamente por una función con nombre USA se fusiona en ella (la pieza es el prólogo, la entrada nombrada es el cuerpo). Resultado: `check_collision_against_animals_6C8C7C` en EU **`0x802B75EC`, size `0x60C`** (0x10 de prólogo + 0x5FC de cuerpo), y el hook apunta ahí. El merge queda registrado en `syms_fixes.json` y es reproducible (el builder regenera los syms y el fix loop re-aplica splits + merge).

---

## 6. Qué falta para el port EU (sin inflar)

1. **Datasyms EU: 0 / 11.010.** Los necesita el pipeline de parches (`patches.toml` → `data_reference_syms_files`), no N64Recomp. Es el siguiente trabajo grande: mapear los 11.010 símbolos de datos USA→EU (los segmentos de datos también se desplazan por región). Solo 3 globales se verificaron en trabajos anteriores.
2. **`sssv.eu.yaml`: borrador sin validar.** Falta completar los subsegmentos de datos/assets (hoy resumidos como `bin`) y validar con `splat sssv.eu.yaml --check` (splat no instalado en este entorno).
3. **Patches EU:** adaptar `patches.toml` (referencias a `sssv.eu.syms.toml` + datasyms EU) y regenerar `RecompiledPatches` EU. Los parches MIPS en sí (C) se reutilizan en su mayoría; lo que cambia son las direcciones.
4. **GameEntry EU:** APK separado con `rom_hash 0x9113E8C8669617A4`, nombre «Silicon Valley», selector de ROM Europa, PAL 50 Hz y selector de 7 idiomas.
5. **Compilación completa EU + APK Android** (solo arm64-v8a, Vulkan sistema, sin Turnip, sin ROM dentro, marca «Cristhian Tey», mismos controles táctiles que v0.4 USA) y prueba en el Edge 40 Neo.
6. **42 funciones sin mapear + 108 de baja confianza:** revisarlas antes de dar el syms por cerrado; algunas pueden ser funciones solo-USA o duplicados libultra.

**No se afirma que la versión EU esté portada. No hay APK EU.**

---

## 7. Archivos y logs

- Config: `n64recomp-eu/sssv.eu.v2.toml` · Syms: `n64recomp-eu/sssv.eu.syms.v2.toml` (+ `build_eu_syms_v2.json`, `syms_fixes.json`)
- Salida: `n64recomp-eu/RecompiledFuncs_v2/` (funcs.h + 34 `.c`, 30 MB)
- Scripts: `build_eu_syms_v2.py`, `fix_jal_targets.py`, `analyze_eu.py`, `build_src.py`
- Mapa: `mapa/func_match.csv` (274 coincidencias byte-idénticas; **eu_vram de overlays incorrecto — ver sección 2**, no reutilizar sin la corrección)
- Logs N64Recomp: `logs/n64recomp_eu_v2_run1.log` … `run6.log` (fallidos), `run7.log` (primer exit 0), `run8.log` (exit 0 tras merge de colisiones), `run9_hooks.log` (exit 0, hooks top-level ignorados en silencio), `run10_hooks.log` (primer intento: error de sintaxis TOML exit 1 por tabla inline multilínea; tras corregir a una línea: exit 0, pero sin código de hook — formato aún ignorado), `run11_hooks.log` (exit 0, hooks `[[patches.hook]]` verificados en el código generado)
- Informe REA EU 100 (base): `INFORME_REA_EU_100.md`
- Binario N64Recomp: `~/workspace/sssv-recompilado-apk/work/host-tools/N64RecompSource/cmake-build/N64Recomp`
