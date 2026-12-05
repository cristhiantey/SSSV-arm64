# INFORME — Ingeniería inversa SSSV Europa (REA + Ghidra + MIPS)

**Fecha:** 2026-12-05 (noche, 01:12–04:40 São Paulo)
**ROM (solo lectura, no incluido en ningún entregable):**
`~/workspace/user/files/SpaceStation_Silicon_Valley__Europe___En_Fr_De_Es_It_Nl_Pt__2_1ftc.z64`
8.388.608 bytes, SHA-1 `23710541bb3394072740b0f0236a7cb1a7d41531`, NSVP, PAL.
**Trabajo:** `~/workspace/sssv-recompilado-apk/work/rea-eu-100/`

## 1. Resumen ejecutivo — los números honestos

| Medida | Valor |
|---|---|
| Funciones detectadas por Ghidra (total) | **2.103** (main 561 + overlay1 17 + overlay2 1.525) |
| En C (limpio + crudo) | **2.103 / 2.103 = 100%** de lo detectado |
| C limpio (`ok_clean`, sin warnings) | **705 (33,5%)** |
| Pseudocódigo crudo (`ok_crude`, con warnings) | **1.398 (66,5%)** |
| Solo MIPS / stub (`failed`) | **0 (0,0%)** — ninguna función quedó fuera del árbol C |
| Funciones con nombre real verificado | **270 (12,8%)**; el resto `func_0xADDR` |
| Funciones USA 1.0 con equivalente EU localizado | main 525/525 (523 exactas + 2 en dirección sin desplazar); anclas byte-idénticas 248/248 (100%) |
| Cobertura en bytes del `.text` de main | **96,8%** (mayor hueco: 1.252 bytes de código de excepciones) |
| Decompilación *matching* (recompila al ROM byte a byte) | **0%** |
| Símbolos de datos EU derivados (~14.201 en USA) | **0** (solo 3 globales verificados) |
| Código fuente original de DMA Design | **No existe en público; no se puede entregar** |

**Lo que esto significa en una frase:** al despertar hay un árbol C completo y
organizado con las 2.103 funciones del juego en pseudocódigo legible (un
tercio limpio, dos tercios crudo), con el mapa de segmentos, las funciones
críticas localizadas y la ruta N64Recomp medida — pero **no** es el fuente
original ni un decompilado *matching*, y **no** compila como port. Eso último
es trabajo de semanas/meses, no de una noche (ver §8).

## 2. Método, herramientas y versiones

| Herramienta | Versión | Papel |
|---|---|---|
| REA | 6.9.0 | Doctor verificado (`healthy=true`, proveedor Ghidra). **No pudo abrir el ROM**: `inspect` devuelve `unsupported binary format` — REA 6.9.0 no ingiere ROMs N64 crudos (sin ELF/PE). Se usó su motor, Ghidra, directamente. Log: `logs/rea_doctor.json`, `logs/rea_inspect.txt` |
| Ghidra | 12.1.4 PUBLIC + JDK 21.0.13.1 | Análisis y decompilación. MIPS `MIPS:BE:32:default`, binario crudo por segmento, rebase a VRAM, creación de funciones en candidatos, decompilación de todas las funciones |
| Capstone | 5.0.7 (venv Python) | Escaneo independiente: prólogos + destinos `jal`, diff EU vs USA, desensamblado del entrypoint |
| N64Recomp | compilado en `work/host-tools/` | Prueba de ruta EU (§6) |
| xxhash | (venv) | XXH3-64 del ROM EU: `0x9113E8C8669617A4` |
| Python | 3.12.3 | `analyze_eu.py` (mapa/diff), `build_src.py` (árbol C) |

**Pipeline real (3 pasadas Ghidra):**
1. `analyze_eu.py` → diff por bloques de 4 KiB, comparación byte a byte de las
   1.812 funciones USA, candidatos (prólogos + `jal`) por segmento.
2. Ghidra v1 → 2.007 funciones. Auditoría contra USA: Ghidra fusionaba
   funciones pequeñas vecinas (p. ej. `strcpy`/`strncpy`/`strcmp` dentro de
   una sola función) y no veía el entrypoint.
3. Ghidra v2 (candidatos + anclas ausentes) → 2.070. Auditoría de huecos en
   main: 33 funciones USA empezaban en huecos sin cubrir.
4. Ghidra v3 (solo main, +33) → **2.103**. Entrypoint, `strcpy`,
   `__osException`, familia `guRotate`, EEPROM del juego, todo presente.

**Fallos encontrados y resueltos (documentados, no ocultos):**
- REA no abre ROM crudo (ver arriba).
- Scripts Ghidra en Python (`.py`) fallan en headless: *“Ghidra was not
  started with PyGhidra”*. Reescritos en Java (`PreRebase.java`,
  `PostExport.java`).
- `PostExport.java` no compilaba: `getDefaultOperandRepresentation()` exige
  índice en Ghidra 12.1 (`getDefaultOperandRepresentation(i)` por operando).
- El primer renombrado de nombres reales no funcionó: Ghidra escribe los
  identificadores **sin `0x`** (`func_80125900`), los ficheros **con `0x`**
  (`func_0x80125900.c`). Se corrigió el patrón; ahora definición y llamadas
  usan el nombre real y las rutas MIPS quedan intactas.
- Mi primera predicción de direcciones EU para overlays confundió
  desplazamiento **ROM** (+0x2D90) con desplazamiento **VRAM** (+0x20/+0x30).
  Corregido; la auditoría válida es por anclas byte-idénticas (248/248).

## 3. Mapa del ROM Europa

| Segmento | ROM | VRAM | Contenido |
|---|---|---|---|
| header/boot | `0x0–0x1000` | — | Cabecera N64 + boot |
| main | `0x1000–0x398F0` | `0x80125900` | Boot, núcleo, RNC, fuentes, audio, libultra. Código hasta ROM `0x28AB0`; `.data`/`.rodata` después |
| segment1 | `0x398F0–0x7F7B0` | `0x01000000` | Objetos del juego (binario) |
| Overlays de nivel | `0x7F7B0–0x116BF0` | `0x05000000` | 40+ niveles (Dan Danger, Smashing Start, …) |
| Menú/texturas/niveles/idiomas | `0x116BF0–0x639DA0` | — | Bancos de sonido, texturas RNC, 36 `lang*.dat` RNC (7 idiomas) |
| overlay1 | `0x639DA0–0x6A9290` | `0x80294E70` | Selección de idioma + intro. **Compilado SIN optimizar** |
| overlay2 | `0x6A9290–0x7DF890` | `0x80294E70` | Código del juego (mismo VRAM que overlay1: se cargan por turnos) |
| trailer | `0x7DF890–0x800000` | — | Relleno `0xFF` (único bloque de 4 KiB idéntico a USA: 32/2.048 bloques, 1,56%) |

- Entrypoint `0x80125900`: limpia la BSS (`0x8015E1F0`, `0x136C80` bytes) y
  salta a `0x80125950`, que llama `osInitialize` → `clear_framebuffer` →
  `init2` (verificado en el C decompilado).
- Strings: 30.194 cadenas ASCII (≥5). Sin `osVi*` ni `libultra` como texto
  (los nombres de libultra no están en el ROM como cadenas).
- Magia RNC: 310 ocurrencias de `RNC\x01`, 0 de `RNC\x02`.

## 4. Funciones: inventario (la cuenta cuadra al 100%)

`src-reconstruido/INVENTARIO.md` (generado desde `decomp/*/manifest.csv`):

| Segmento | Detectadas | C limpio | Pseudocódigo crudo | Solo MIPS/stub |
|---|---:|---:|---:|---:|
| main | 561 | 353 | 208 | 0 |
| overlay1 | 17 | 5 | 12 | 0 |
| overlay2 | 1.525 | 347 | 1.178 | 0 |
| **TOTAL** | **2.103** | **705 (33,5%)** | **1.398 (66,5%)** | **0 (0,0%)** |

Reconciliación con las referencias:
- USA 1.0 tiene 1.812 funciones (525 + 17 + 1.270). Ghidra EU detecta 2.103:
  **258 más**. Son en su mayoría divisiones extra en overlay2 (1.525 vs 1.270),
  donde Ghidra también crea funciones sobre tablas de salto/datos (los cuerpos
  se solapan en algunos rangos: hay que revisarlos antes de usarlos como
  funciones reales). Main: 561 vs 525 (+36: entrypoint + divisiones de
  funciones fusionadas + alguna falsa). Overlay1: 17 = 17 exacto.
- Capstone independiente: 1.671 candidatas (prólogos + `jal`).
- Main: 523/525 USA en dirección predicha exacta; las 2 restantes
  (`thread6`, `thread6_loop`) están presentes en la dirección **sin**
  desplazar (la función misma contiene los 0x20 extra). Cobertura en bytes
  del `.text` de main: 96,8%.

**Definiciones (para no inflar nada):** `ok_clean` = el decompilador no puso
marcas WARNING/ERROR; `ok_crude` = decompiló con warnings (huecos, solapes,
`undefined`). Ninguna de las dos es “C limpio de verdad”: todo el árbol
sigue siendo pseudocódigo automático con tipos genéricos y globales
`DAT_XXXXXXXX` sin nombrar.

## 5. Funciones críticas

| Función | EU VRAM | Estado |
|---|---|---|
| `recomp_entrypoint` (boot) | `0x80125900` | Presente, `ok_crude` (warning de stack pointer; el cuerpo es el bucle de limpieza BSS) |
| Boot `0x80125950` | `0x80125950` | `ok_clean`: `osInitialize(); clear_framebuffer(); init2();` |
| `UnpackRNC` | `0x8012B110` | `ok_clean`: comprueba magia `RNC`, método 1 → `0x8012B1B4`, método 2 → `0x8012B3D8`; errores 0 / 0xFFFE / 0xFFFF |
| `dma_read` | `0x80129290` **(probable, sin confirmar)** | 78,6% de palabras iguales a USA en esa dirección; el resto son constantes de dirección cambiadas por el desplazamiento +0x20 |
| `check_collision_against_animals_*` | `0x802B75EC` **(candidato, sin confirmar)** | Función de 1.544 bytes en la posición equivalente a USA `0x802B75CC` (1.532 bytes); decompila con warnings de solape en `0x802B7880` |
| EEPROM juego | `junk_eeprom` 0x80130BE4, `clear_player_eeprom_state` 0x80130C24, `write_eeprom` 0x80130C50, `read_eeprom` 0x80130CF4 (previstas +0x20) | Presentes tras la pasada v3; `eeprom_checksum` es byte-idéntica a USA (0x80130E30) |
| `osEepromRead` / `osEepromWrite` (libultra) | ~0x80143EB0 / ~0x801438B0 | Difieren de USA (constantes cambiadas) |
| `osInitialize`, `osGetTime`, `osCreateThread`, `memcpy`, `strlen`, `strchr`, `guPerspective`, `guScale`, `guLookAt`, `guTranslate`, `font_init`, `load_level_text_data`, `get_message_address_by_id`, `draw_rectangle`, `clear_framebuffer`, `end_display_lists`, `init2` | Ver `src-reconstruido/NOMBRES.md` | Nombres EU verificados por `symbol_addrs.eu.txt` (33) o identidad byte a byte con USA |
| `language_select_menu` | `0x8029A270` | Selector de 7 idiomas (overlay1) |
| Globales verificados | `gControllerInput` 0x802910F0, `gScreenWidth` 0x80203FF0, `gScreenHeight` 0x80203FF2 | Solo 3; el resto de ~14.201 símbolos de datos USA no está derivado para EU |

## 6. Diferencias EU vs USA 1.0 (medidas)

- **Solo 274/1.812 funciones USA son byte-idénticas en EU (15,1%)**: 18 en el
  mismo desplazamiento, 256 desplazadas. El resto difiere (aunque sea por
  constantes de dirección).
- Desplazamientos dominantes: main **+0x20** desde ~`0x80129B10`
  (`thread6` trae 0x20 extra); segment1/niveles **+0x20** en ROM; overlay1
  **+0x18B0** en ROM (y código sin optimizar); overlay2 **+0x2D90/+0x2DA0**
  en ROM pero solo **+0x20/+0x30** en VRAM.
- `UnpackRNC` es el punto donde N64Recomp con símbolos USA ya fallaba
  (salto fuera de función en `0x8012B148`): en EU está en `0x8012B110`
  (+0x20) y su código difiere.
- PAL 50 Hz vs NTSC 60 Hz; 7 idiomas vs 1; nombre interno con mayúsculas
  distintas (`Silicon Valley` vs `SILICON VALLEY`); CRC `FC70E272/08FFE7AA`
  = los de USA 1.1 (la EU es hermana de USA 1.1, no de USA 1.0).

## 7. Ruta port EU (N64Recomp) — hasta dónde llega

Borrador en `n64recomp-eu/`: `sssv.eu.syms.toml` (275 funciones: las 274
byte-idénticas + `recomp_entrypoint`), `sssv.eu.toml`, `sssv.eu.yaml`.

Pruebas (logs en `logs/n64recomp_eu_draft*.log`):
1. Sin `recomp_entrypoint` → *“No entrypoint provided in symbol file”*.
   (N64Recomp lo busca como **función** con ese nombre, no como campo TOML.)
2. Con entrypoint → falla en `func_801282C4`: *“No function found for jal
   target: 0x8012826C”* (`advance_random_seed` no está en el syms parcial).
   `funcs.h` queda en 0 bytes. **Conclusión: un syms parcial no recompila;
   N64Recomp exige todas las funciones, incluidas las llamadas.**
3. Hooks: `dma_read` (probable `0x80129290`) y colisiones (candidato
   `0x802B75EC`) **no** están confirmados; se omitieron del `.toml` a
   propósito y quedan como TODO.

Lo que falta para el port: syms EU completo (1.812 funciones + ~14.201
datasyms en direcciones EU), `sssv.eu.yaml` validado con splat, hooks
confirmados, entrada `GameEntry` EU en el launcher
(`rom_hash 0x9113E8C8669617A4`, nombre `Silicon Valley`), revisión PAL 50 Hz
y del flujo de 7 idiomas.

## 8. Qué falta para el 100% real (estimación honesta)

| Objetivo | Estado | Estimación |
|---|---|---|
| Cobertura C (todas las funciones en el árbol) | **100% de lo detectado** | Hecho esta noche |
| C limpio legible (sin warnings) | 33,5% | Semanas de revisión manual función a función |
| C limpio de verdad (tipos/globales correctos, compilable) | 0% | Meses; exige nombrar ~14.201 datos y tipar cada función |
| Nombres reales | 12,8% (270/2.103) | Semanas, comparando con USA y con el comportamiento |
| Decompilación *matching* (byte a byte) | 0% | Años (la comunidad tardó años con USA 1.0, con compilador IDO y permuter); no es realista como objetivo individual |
| Port N64Recomp EU funcional | Borrador + prueba fallida documentada | Semanas de emparejamiento de símbolos + QA de partida completa |
| Port Android | Sin empezar (depende de lo anterior) | El port USA 1.0 ya existe y funciona; el EU es un segundo port completo |

## 9. Entregables (lista exacta)

Todo bajo `~/workspace/sssv-recompilado-apk/work/rea-eu-100/` (el ROM **no**
está en ningún entregable):

- **`src-reconstruido/` (ENTREGABLE PRINCIPAL, 6,2 MB)**
  - `INDICE.md` — guía en español para otra IA: estructura, mapa, estados,
    funciones críticas, cómo compilaría en teoría y qué falta.
  - `INVENTARIO.md` — la cuenta que cuadra: 2.103 = 705 limpio + 1.398 crudo + 0 stub.
  - `NOMBRES.md` — mapa de nombres verificados (270) y su justificación.
  - `include/sssv_eu.h` — tipos y mapa de memoria EU.
  - `main/funcs_*.c` (15 archivos, 561 funciones), `overlay1/funcs_*.c`
    (1 archivo, 17 funciones), `overlay2/funcs_*.c` (39 archivos, 1.525
    funciones). 55 archivos `.c`, ≤40 funciones por archivo.
- **`decomp/` (26 MB, referencia cruda)** — `main/`, `overlay1/`,
  `overlay2/`, cada uno con `c/func_0xADDR.c` (2.103), `asm/func_0xADDR.asm`
  (2.103 listados MIPS) y `manifest.csv` (dirección, tamaño, estado).
- **`mapa/`** — `summary.json`, `segment_diff.csv` (diff 4 KiB),
  `func_match.csv` (1.812 funciones USA vs EU), `prologues_*.csv` (v1/v2/v3),
  `strings_eu.txt` (30.194 cadenas), `audit_missing.json`.
- **`rea-project/`** — proyecto Ghidra (`ghidra_proj`, programas
  `SSSV_EU_main`, `SSSV_EU_main_v3`, `SSSV_EU_overlay1`, `SSSV_EU_overlay2`),
  `scripts/PreRebase.java`, `scripts/PostExport.java`,
  `main.bin`, `overlay1.bin`, `overlay2.bin` (segmentos extraídos, sin ROM
  completo).
- **`n64recomp-eu/`** — `sssv.eu.syms.toml`, `sssv.eu.toml`, `sssv.eu.yaml`
  (borradores), `RecompiledFuncs/` (salida parcial de la prueba).
- **`logs/`** — `rea_doctor.json`, `rea_inspect.txt`, `analyze_eu_run*.log`,
  `ghidra_*.log`, `n64recomp_eu_draft*.log`.
- **`analyze_eu.py`, `build_src.py`, `rerun_ghidra_v2.sh`** — scripts propios
  reproducibles (operan sobre los ROMs en sus rutas originales).
- **`mkst-sssv/`** — clon superficial (sparse) del decomp de la comunidad,
  solo como referencia leída (`sssv.eu.yaml`, `symbol_addrs.eu.txt`); no se
  ejecutó nada de él ni se copió a ningún repo.
- **`venv/`** — entorno Python (capstone 5.0.7, xxhash).
- **Este informe:** `INFORME_REA_EU_100.md`.
