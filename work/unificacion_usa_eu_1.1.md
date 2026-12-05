# Unificación USA + Europa en UN SOLO APK de SSSV (arm64) — Investigación 1.1

Fecha: 2026-12-05. Proyecto: `~/workspace/sssv-recompilado-apk/`.
Alcance: solo investigación, sin modificar código. Todas las medidas son de los
árboles y APK 1.0.1 existentes en disco (USA 45.434.395 bytes, EU 45.446.683 bytes).

## VEREDICTO: POSIBLE — pero NO enlazando los dos árboles tal cual

**Un solo APK puede contener las dos compilaciones y arrancar el juego correcto
según la ROM que ponga el usuario.** El runtime ya está diseñado para varios
juegos registrados a la vez. Lo que lo impide hoy es el enlace, no el runtime:

1. **Las 1.682 funciones con el mismo nombre en ambos árboles tienen cuerpos
   distintos** (distintas direcciones RDRAM dentro). Con el compilador de
   Android (Clang) esas funciones son símbolos *débiles*: el enlace **no
   falla**, sino que se queda silenciosamente con UNA sola copia por nombre y
   la otra región ejecutaría código con offsets equivocados (rotura en tiempo
   de ejecución, no error de compilación).
2. **Tres piezas sí darían error de enlace directo** (símbolos fuertes
   duplicados): `sssv_patches_bin` (los parches compilados, 91.792 bytes en
   cada árbol, con contenido distinto), `aspMain` y `get_rom_name`.
3. **El registro de overlays/parches del runtime es único y global**: solo
   puede haber UN juego "registrado" en cada momento; hay que registrar la
   región elegida justo antes de arrancar, no las dos a la vez en `main()`.

Con renombrado con prefijo (`eu_…`) de todo el código generado EU, registro
por región antes de `start_game()` y detección de la ROM por hash, la
unificación es viable sin tocar el upstream `librecomp`. Plan concreto en §6.
Tamaño estimado del APK unificado: **≈ 47,9 MB** (USA 1.0.1: 45,4 MB; +2,5 MB).

---

## 1. El runtime SÍ soporta dos juegos registrados en un mismo binario

Evidencia en `upstream/lib/N64ModernRuntime/librecomp/`:

- `include/librecomp/game.hpp:21-47` — `GameEntry` lleva todo lo que distingue
  a un juego: `rom_hash`, `internal_name`, `game_id`, `mod_game_id`,
  `save_type`, `entrypoint_address`, `entrypoint` (puntero a función) y
  `on_init_callback`. Dos entradas pueden coexistir porque cada una lleva su
  propio entrypoint.
- `src/recomp.cpp:55` — `std::unordered_map<std::u8string, recomp::GameEntry> game_roms{}`
  (clave: `game_id`). No es una variable de "un juego", es un mapa.
- `src/recomp.cpp:75-91` — `recomp::register_game()` hace
  `game_roms.insert({ entry.game_id, entry })`. Nada impide llamarlo dos
  veces con dos `game_id` distintos. Además registra el `mod_game_id` en el
  contexto de mods (`mods.cpp:631-633`, `emplace`: registrar `"sssv"` dos
  veces es un no-op seguro; ambas regiones comparten `mod_game_id = "sssv"`).
- `src/main/main.cpp:1364-1366` (USA; idéntico en EU) — el propio `main()`
  ya itera el vector: `for (const auto& game : supported_games) recomp::register_game(game);`.
  Hoy el vector tiene 1 entrada; con 2, el bucle registra las 2 sin cambiar
  nada en librecomp.
- `src/recomp.cpp:215-221` — `check_all_stored_roms()` itera **todas** las
  entradas registradas y marca como válida cada ROM guardada cuyo hash
  coincida. Con las dos registradas, valida las dos ROM guardadas
  (`sssv.n64.us.1.0.z64` y `sssv.n64.eu.1.0.z64`).
- `src/recomp.cpp:538-546` — `recomp::start_game(game_id, …)` solo guarda
  `current_game = game_id` y pone `game_status = Running`. El arranque real
  (`wait_for_game_started`, `recomp.cpp:477` y ss.) busca la entrada por
  `current_game`, carga SU ROM guardada, llama a `init()` con SU
  `entrypoint_address`, a SU `on_init_callback` y ejecuta SU `entrypoint`.
  El juego que arranca es el que diga `game_id`, no hay ningún global de
  "el juego compilado".
- `src/recomp.cpp:63-65` — `GameEntry::stored_filename()` es
  `game_id + ".z64"`: cada región guarda su ROM con nombre distinto y no se
  pisan.
- El launcher de PC del mismo runtime está pensado para varios juegos:
  `lib/RecompFrontend/recompui/src/base/ui_launcher.cpp:27` declara
  `extern std::vector<recomp::GameEntry> supported_games;` (un vector, no un
  único juego). Matiz: el menú por defecto solo muestra el primero
  (`ui_launcher.cpp:633-634` y `src/main/main.cpp:1216-1219` usan
  `supported_games[0]`). En Android no afecta, porque el auto-start salta el
  launcher (`main.cpp:238-242`); pero si algún día se quisiera elegir región
  en el launcher de PC, habría que tocar esa UI. En Android la elección la
  hace el frontend nativo/Java antes de `start_game()`, no el launcher.

Conclusión §1: **ningún cambio upstream en librecomp hace falta para registrar
los dos juegos**. Lo que falta es todo lo demás (§2–§5).

## 2. Colisiones de símbolos: el verdadero obstáculo

### 2.1 Funciones recompiladas: 1.682 nombres comunes, cuerpos distintos

Medido en los `funcs.h` generados (no en estimaciones):

| | USA `upstream/RecompiledFuncs/` | EU `work/rea-eu-100/eu-tree/RecompiledFuncs/` |
|---|---|---|
| Funciones en `funcs.h` | 1.736 | 1.727 |
| Nombres comunes | **1.682** | |
| Solo USA | 54 (`language_select_menu`, `perform_behavior_*`, `func_80294E50_6384F0`, …) | |
| Solo EU | 45 (`func_0x80131090`, `func_0x80138624`, …) | |

Confirmado también en los `.so` ya compilados (símbolos dinámicos,
`readelf --dyn-syms`): USA 12.874 símbolos, EU 12.865, comunes 12.820,
solo-USA 54, solo-EU 45 — los mismos 54/45 que en `funcs.h`. Y las funciones
de parches: 317 nombres, **los 317 idénticos** en ambos árboles
(`RecompiledPatches/funcs.h`, diff 0 líneas).

**El mecanismo que lo rompe todo** —
`upstream/lib/N64ModernRuntime/N64Recomp/include/recomp.h:22`:

```c
#define RECOMP_FUNC extern inline __attribute__((weak,noinline))   // rama __clang__
```

El build de Android usa el NDK (Clang), así que **toda** función recompilada
(`recomp_entrypoint`, `func_80125950`, `dma_read`, …) y toda función de
parches es un símbolo **débil**. Consecuencia precisa:

- Enlazar los dos árboles tal cual **NO produce error de enlace**. El linker
  se queda con una sola definición por nombre (según el orden de enlace) y
  descarta la otra silenciosamente.
- Pero las funciones se llaman entre sí **directamente por nombre en C**
  (p. ej. `funcs_0.c:466`: `func_8012635C(rdram, ctx);`) y la tabla de
  overlays guarda punteros a esas mismas funciones
  (`RecompiledFuncs/recomp_overlays.inl`: `{ .func = func_80125950, … }`).
  Con una sola copia superviviente, **las dos regiones ejecutarían el mismo
  código nativo**.
- Y ese código **no es intercambiable**: los cuerpos difieren. Pruebas:
  - `set_region`: USA lee `0x80204240`, EU lee `0x80204260`
    (`funcs_0.c`, mismo nombre, distinta dirección RDRAM).
  - `funcs_0.c` completo: **2.759 líneas de diff** entre USA y EU.
  - `RecompiledPatches/patches.c`: **7.868 líneas de diff** (offsets
    `0x3FD2`→`0x3FF2`, `0x2AA2`→`0x7AF2`, etc.).
  - Tablas de secciones: Overlay 1 USA en ROM `0x006384F0` / RAM
    `0x80294E50`; EU en ROM `0x00639DA0` / RAM `0x80294E70`
    (`RecompiledFuncs/recomp_overlays.inl:1728-1730` vs `:1739-1741`).
    El `entrypoint_address` sí coincide (`0x80125900` en ambos
    `lookup.cpp`, idénticos), pero el código a partir de ahí difiere
    (ya documentado en `VERIFICACION_ROM_EUROPA.md:60-68`).
  - Resultado si se enlazara tal cual: la región perdedora leería datos y
    saltaría a funciones de la otra región → comportamiento corrupto o
    cuelgue, **sin ningún aviso en compilación**. Es el fallo más peligroso
    de esta investigación porque es silencioso. (En MSVC/Windows la rama de
    `RECOMP_FUNC` no es débil y esto sí sería error de enlace; en Android no.)

### 2.2 Símbolos fuertes: estos SÍ darían error de enlace

Medido en los `.so` 1.0.1 (`readelf --dyn-syms`, ambos `GLOBAL`):

| Símbolo | USA | EU | Origen |
|---|---|---|---|
| `sssv_patches_bin` (OBJECT) | 91.792 B | 91.792 B, **contenido distinto** | `RecompiledPatches/patches_bin.c` (generado por `file_to_c` desde `patches.bin`) |
| `_Z7aspMainPhj` (`aspMain`) | 98.908 B | 98.908 B | `rsp/aspMain.cpp` |
| `_Z12get_rom_namev` (`get_rom_name`) | 12 B | 12 B | `RecompiledFuncs/lookup.cpp` |
| `section_addresses` (OBJECT) | 8 B | 8 B | `librecomp/src/overlays.cpp:46` (runtime, se compila una sola vez) |

- `sssv_patches_bin`: **colisión real e inevitable si se compilan los dos
  `patches_bin.c`**. Hay que renombrarlo (`sssv_patches_bin_us` /
  `sssv_patches_bin_eu`) y que cada `register_patches()` use el suyo.
- `aspMain` y `get_rom_name`: los archivos son **byte a byte idénticos**
  (`diff` vacío en los tres casos: `rsp/aspMain.cpp` USA vs EU-tree vs
  `n64recomp-eu/rsp-eu/`, y `lookup.cpp` USA vs EU). Solución trivial:
  compilarlos **una sola vez** y no duplicarlos.
- El resto de símbolos fuertes comunes (`sssv::register_patches`,
  `sssv::on_init`, `sssv_android_select_rom_if_any`, `recomp_get_*`,
  `osVi*_recomp`, …) viven en `src/` y `src/game/` — código **compartido**,
  idéntico en ambos árboles (el `diff -r upstream/src eu-tree/src` solo
  muestra `main.cpp` y una constante en `trophy_collision_patch.cpp`, ver
  §2.4). Se compilan una vez; no hay colisión.

### 2.3 Datos y símbolos de datos: por juego, pero sin colisión en C

- `SSSVRecompSyms/sssv.us.datasyms.toml` (14.201 líneas) vs
  `sssv.eu.datasyms.toml` (14.203 líneas): son tablas **para N64Recomp**,
  no símbolos C. En el código generado no existe ningún símbolo de dato
  (`grep D_80…` en `funcs_0.c`: 0 ocurrencias en ambos árboles). Los datos
  del juego se acceden siempre como offsets sobre `rdram` (macros `MEM_W`,
  `MEM_BU`, … en `recomp.h`) y las direcciones van embebidas como inmediatos
  en el código. Por eso no hay colisión de datos que renombrar — pero
  tampoco se puede "compartir" nada: cada región lleva sus direcciones
  embebidas en su propio código, y por eso los cuerpos difieren (§2.1).
- Las tablas `section_table`, `export_table`, `manual_patch_symbols` y
  `overlay_sections_by_index` de los `.inl` son `static` (o `const` con
  enlace interno en C++): **no colisionan** entre unidades de compilación.
  El problema no es su enlace, sino el registro global (ver §2.5).

### 2.4 El resto de `src/`: casi idéntico; dos excepciones

`diff -r upstream/src work/rea-eu-100/eu-tree/src` da solo:

1. `src/main/main.cpp` — únicamente las 3 líneas de `supported_games`
   (`rom_hash`, `internal_name`, `game_id`). Es la prueba de que el resto
   del programa principal ya es común.
2. `src/game/trophy_collision_patch.cpp:10` — una constante:
   USA `0x803AD3F3`, EU `0x803AD423` (+0x30). El símbolo
   `sssv_patch_trophy_collision_guard` es el mismo en ambos, así que en el
   build unificado hacen falta **dos** funciones guard (`…_us` / `…_eu`)
   con su constante cada una, y el hook de cada `sssv.*.toml` debe llamar a
   la suya (`before_vram` USA `0x802B75CC`, EU `0x802B75EC`).
3. `src/game/recomp_api.cpp` y `config.cpp` (`sssv::on_init`,
   `recomp_get_target_aspect_ratio`, `recomp_get_draw_distance_mode`, …)
   son **idénticos**: se compilan una vez. Ojo: `on_init` llama a
   `restore_runtime_patch_symbols()` (`config.cpp:413-419`), que repone los
   puentes `0x8F000000…` — esos puentes apuntan a funciones de `recomp_api.cpp`
   (comunes), no a código por región, así que `on_init` puede seguir siendo
   compartido.

### 2.5 El registro de overlays/parches es global y único (el 2.º obstáculo)

`upstream/lib/N64ModernRuntime/librecomp/src/overlays.cpp`:

- `:15, :39, :46` — `sections_info`, `func_map` y `section_addresses` son
  **globales únicos** (un solo juego a la vez).
- `:49-50` — `register_overlays()` hace `sections_info = sections;`
  (**sobrescribe**, no añade). Registrar EU después de USA borraría USA.
- `:274` y ss. — `init_overlays()` vacía `func_map`, reordena las secciones
  y reconstruye todo desde `sections_info`. Y se llama **en cada arranque**
  del juego (`recomp.cpp:496`, dentro de `init()`, invocado desde
  `wait_for_game_started()`).
- `register_patches()` igual: `patch_code_sections`, `patch_data` y
  `patch_code_sections_by_rom` son globales únicos (`overlays.cpp:20-23, :52-63`).

Consecuencia: **no se pueden registrar las dos regiones a la vez**. Pero
tampoco hace falta: basta registrar **solo la región elegida, justo antes
de `start_game()`**. Como `init_overlays()` se re-ejecuta en cada arranque,
cambiar de región en un arranque posterior también funciona si se vuelve a
registrar antes del siguiente `start_game()`. Lo que hay que cambiar es el
momento: hoy `main.cpp:1372-1373` registra overlays/parches una vez al inicio
(`sssv::register_patches(); sssv::register_overlays();`); en el build
unificado ese registro debe moverse a después de elegir la ROM y debe ser
por región (dos funciones `sssv::register_overlays_us/eu()` y
`register_patches_us/eu()`, cada una en su TU con su `.inl` renombrado).

## 3. Tamaños: el APK unificado pesaría ≈ 47,9 MB

Medido (no estimado a ojo):

| Pieza | USA 1.0.1 | EU 1.0.1 | Notas |
|---|---|---|---|
| APK total | 45.434.395 B | 45.446.683 B | 76 entradas cada uno, idéntica estructura |
| `lib/arm64-v8a/libSssvRecomp.so` (dentro del APK, sin comprimir) | 15.889.056 B | 15.905.104 B | `.so` strippeado; el sin-strippear de compilación es ~156 MB por los símbolos de depuración, no va en el APK |
| `lib/arm64-v8a/libSDL2.so` | 1.408.760 B | 1.408.792 B | idéntico, se comparte |
| `classes.dex` | 196.096 B | 196.096 B | un solo dex, muy lejos del límite de 64K métodos |
| Assets (música launcher 21,7 MB + intro 4,9 MB + fuentes…) | ~28,9 MB sin comprimir | idénticos | se comparten: no se duplican |

Desglose del `.so` por símbolos dinámicos (`readelf --dyn-syms -W`):

- Código de funciones recompiladas (`func_*` + `recomp_entrypoint`):
  USA **2.175.932 B**, EU **2.227.080 B** (nombres comunes: 2.167.156 B en USA;
  solo-USA 8.776 B; solo-EU 60.228 B).
- Funciones de parches (317 nombres): USA 198.984 B, EU 199.000 B.
- `sssv_patches_bin`: 91.792 B por región.
- Resto compartido (RT64, librecomp, ultramodern, RecompFrontend, SDL,
  `src/`, assets embebidos…): **13.422.348 B** (USA menos sus partes por región).

Estimación del `.so` unificado (una sola copia del runtime + las dos
compilaciones del juego + los dos parches):

> 13.422.348 + 2.175.932 (funcs USA) + 2.227.080 (funcs EU)
> + 198.984 + 199.000 (parches) + 2 × 91.792 (`patches_bin`)
> = **18.406.928 B (~17,6 MiB)**

APK unificado estimado: **45.434.395 + (18.406.928 − 15.889.056)
= 47.952.267 B ≈ 47,9 MB (+2,5 MB, +5,5 %)**. Margen de error orientativo
±0,5 MB (tablas de overlays duplicadas, alineación). No hay ningún límite
que lo impida: ni el límite dex (un dex de 196 KB), ni assets (se comparten),
ni tamaño de APK en Play (48 MB ≪ 150 MB), ni métodos. El coste es solo esos
~2,5 MB extra.

## 4. ROM: detección, validación y guardados

### 4.1 Cómo se valida una ROM hoy (todo en librecomp, sin tocar)

- `src/recomp.cpp:164-167` — `check_hash()` = **XXH3-64 del archivo completo**
  contra `GameEntry.rom_hash`.
- `src/recomp.cpp:360-408` — `select_rom(ruta, game_id)`: busca el `game_id`
  en el mapa, lee el archivo, normaliza el byteswap por los 4 primeros bytes
  (`0x80 0x37 0x12 0x40`, `:322-357`), comprueba el hash y **solo si es
  bueno** lo copia a `config_path / stored_filename()` (o sea,
  `sssv.n64.<región>.1.0.z64`). Un intento fallido **no escribe nada**.
- `src/recomp.cpp:393-406` — si el hash falla, clasifica el error por el
  nombre interno de cabecera (offset `0x20`): `IncorrectVersion` si coincide
  el nombre, `IncorrectRom` si no.
- `src/recomp.cpp:215-221` — `check_all_stored_roms()` valida todas las ROM
  guardadas registradas; `is_rom_valid(game_id)` (`:211-213`) consulta el
  conjunto resultante. `recomp::start()` vuelve a llamar a
  `check_all_stored_roms()` (`:837`).

### 4.2 `select_rom` NO detecta la región sola: hay que probar las dos

`select_rom` recibe el `game_id` como **entrada**; no hay ninguna función
"adivina el juego por el archivo". El frontend actual lo tiene cableado:
`android-port/host/src/sssv_android_frontend.cpp:184-186` usa siempre
`u8"sssv.n64.us.1.0"` (EU: `…eu.1.0`). Para el build unificado el frontend
debe hacer:

1. Leer el archivo elegido y probar `select_rom(ruta, us)`; si devuelve
   `Good`, región = USA.
2. Si no, probar `select_rom(ruta, eu)`; si devuelve `Good`, región = EU.
3. Si ninguno es `Good`, rechazar con mensaje claro (la ROM no es ni USA
   1.0 ni EU 1.0).

Como el intento fallido no escribe nada (§4.1), probar en orden es seguro.
Atajo opcional (no necesario): leer el byte `0x3E` de la cabecera antes de
hashear — ver §4.3.

### 4.3 La cabecera NO distingue por el nombre: corrección de un dato de 1.0.1

Medido directamente en los archivos (no en comentarios):

| Offset | USA `sssv.us.z64` (SHA-1 `e5e09205…`, verificado) | EU `…_Europe_…_2_1ftc.z64` (SHA-1 `23710541…`, verificado) |
|---|---|---|
| `0x20` (nombre interno, 20 B) | `Silicon Valley` | `Silicon Valley` (**idéntico**) |
| `0x3B-0x3E` (código del juego) | `NSVE` | `NSVP` |
| `0x3E` (byte de región) | `0x45` `'E'` | `0x50` `'P'` |
| XXH3-64 | `0x912A068AADB0D0C5` | `0x9113E8C8669617A4` |

**El nombre interno de cabecera es el mismo en ambas ROMs.** Por tanto:

- El comentario de `MainActivity.java:69-75` y la constante
  `INTERNAL_NAME = "SILICON VALLEY"` de la build USA (y su espejo en la EU)
  **no corresponden a lo medido**: ningún ROM real devuelve `"SILICON VALLEY"`
  en `0x20`. El `internal_name` de `main.cpp` USA (`"SILICON VALLEY"`,
  `main.cpp:1045`) tampoco coincide con su propio ROM. En la práctica no
  rompe nada hoy, porque el hash se comprueba **antes** y el nombre solo se
  usa para clasificar el error cuando el hash ya falló (`recomp.cpp:393`):
  un USA de otra versión se clasificaría como `IncorrectRom` en vez de
  `IncorrectVersion`. Detalle cosmético en 1.0.1, pero…
- …**sí es un bug latente en la migración del `rom.z64` heredado**:
  `MainActivity.java:344-356` decide migrar o no el `rom.z64` de 1.0
  comparando `romInternalName()` con `"SILICON VALLEY"` (USA) o
  `"Silicon Valley"` (EU). Como **ambos** ROM reales leen `"Silicon Valley"`,
  la build USA clasificaría un `rom.z64` USA legítimo como "de la otra
  región" (no lo migra) y la build EU migraría como propio un `rom.z64` USA
  (que el nativo rechazaría después). En el build unificado **no se debe
  usar jamás el nombre `0x20` para distinguir regiones**.
- Detección correcta (en orden de preferencia): **(1)** el hash XXH3
  probando los dos `game_id` (§4.2, es la comprobación fuerte y ya existe);
  **(2)** el byte `0x3E` (`'E'`/`'P'`) o el código `NSVE`/`NSVP` como
  pre-filtro rápido en Java antes de copiar.

### 4.4 Guardados: separados por `game_id`, sin colisión

- `lib/N64ModernRuntime/librecomp/src/pi.cpp:107-113` —
  `set_save_file_path()` construye `config_path / "saves" / (nombre + ".bin")`.
- `pi.cpp:244` — `init_saving()` llama
  `set_save_file_path(u8"", recomp::current_game_id())`, y
  `current_game_id()` es el del juego arrancado. Resultado:
  `saves/sssv.n64.us.1.0.bin` y `saves/sssv.n64.eu.1.0.bin` — **archivos
  distintos, el progreso USA y EU no se mezclan ni se borran entre sí**.
  (El `diff` de `SaveSlots.java` entre árboles confirma que solo cambia el
  nombre: `SAVE_NAME` USA vs EU.)
- Config, mods y ajustes se comparten bajo `mod_game_id = "sssv"` (mismo en
  ambas entradas). Es lo deseado: los mods de usuario y los ajustes valen
  para las dos regiones. El marcador `.rom_validated_<región>_<versión>`
  ya es por región en ambos frontends (`sssv_android_frontend.cpp:79-88`,
  `:103-121`); en el unificado debe parametrizarse por la región elegida,
  no cablearse.
- PAL 50 Hz: el modo de TV lo fija **el propio código del juego** a partir
  de los datos de su ROM (`initialise_tv_mode` es idéntica en ambos árboles;
  `set_region` solo cambia la dirección que lee; `osViSetMode` en
  `ultramodern/src/events.cpp:468` aplica el modo que pide el juego). El
  pre-ajuste del host (`recomp.cpp:520`, `MEM_W(osTvType) = 1` NTSC) es solo
  el valor inicial antes del entrypoint. No hay nada NTSC cableado en el
  host que impida los 50 Hz EU. **Riesgo residual**: el 50 Hz real solo se
  confirma jugando la EU en el teléfono; la unificación no cambia ese
  pendiente (el APK EU 1.0.1 ya entregado es el vehículo para probarlo).

### 4.5 Java: casi todo ya es común

- `GameActivity.java`: **idéntico** en ambos árboles (diff vacío).
- `MainActivity.java`: solo difieren las constantes de región
  (`STORED_ROM`, `ROM_FILE` `rom-us.z64`/`rom-eu.z64`, `REGION_NAME`,
  `INTERNAL_NAME`, `SSSV_ROM_HASH`, textos). En el unificado pasan a ser
  variables según la región detectada (§4.2–§4.3).
- `SaveSlots.java`: solo `SAVE_NAME` (ver §4.4).
- El resto de Java (`FrameRates`, `GameLog`, `GpuInfo`, `PauseMenu`,
  `ReportText`, `SettingsActivity`, `TouchControlsView`): idénticos.

## 5. Si NO se pudiera: qué lo impediría exactamente (y qué haría falta upstream)

No es el caso — el veredicto es POSIBLE — pero para dejar constancia de qué
piezas serían bloqueantes si el renombrado no se hiciera:

| Bloqueante si no se renombra | Símbolos / archivos en conflicto |
|---|---|
| Funciones recompiladas con el mismo nombre y distinto cuerpo (fallo silencioso en ejecución, no de enlace) | 1.682 nombres: `recomp_entrypoint`, `func_80125950`, `dma_read`, `set_region`, `initialise_tv_mode`, … (`upstream/RecompiledFuncs/funcs_*.c` vs `work/rea-eu-100/eu-tree/RecompiledFuncs/funcs_*.c`; `recomp.h:22` los hace débiles en Clang) |
| Parche binario duplicado (error de enlace, símbolo fuerte) | `sssv_patches_bin` / `sssv_patches_bin_size` (`RecompiledPatches/patches_bin.c` en ambos árboles) |
| Microcódigo de audio duplicado (error de enlace; archivos idénticos) | `aspMain` (`rsp/aspMain.cpp` en ambos árboles) |
| `get_rom_name` duplicado (error de enlace; archivos idénticos) | `get_rom_name` (`RecompiledFuncs/lookup.cpp` en ambos árboles) |
| Guarda de colisión del trofeo con la misma firma y distinta constante | `sssv_patch_trophy_collision_guard` (`src/game/trophy_collision_patch.cpp:10`, `0x803AD3F3` vs `0x803AD423`) |
| Registro global único de overlays/parches (el segundo registro borraría el primero) | `sections_info`, `func_map`, `section_addresses`, `patch_code_sections` (`librecomp/src/overlays.cpp:15-50`); requeriría cambiar librecomp a registros por juego si se quisieran los dos activos a la vez — **no hace falta**: basta registrar solo la región elegida antes de cada `start_game()` (§2.5) |

N64Recomp **no ofrece opción de prefijo de símbolos** (revisados los
`.toml` y el generador: no existe ninguna clave de prefijo; los nombres
salen de `SSSVRecompSyms/*.syms.toml`). Por eso el renombrado debe hacerse
**después de generar** (script sobre los fuentes generados, o
`objcopy --redefine-syms` sobre los objetos). No hay atajo en el generador.

## 6. Plan concreto de unificación (1.1)

Sin tocar `librecomp` ni el runtime. Un solo árbol, una sola app, mismo
paquete `com.cristhiantey.sssvrecompiled` (el APK unificado actualiza a
quien tenga cualquiera de los dos instalados).

### Paso 1 — Renombrar todo el código generado EU con prefijo `eu_`

Script (Python/sed) aplicado a **copias** del árbol EU, nunca a mano:

- `work/rea-eu-100/eu-tree/RecompiledFuncs/` → `RecompiledFuncs_eu/`:
  renombrar los 1.727 nombres de `funcs.h` + `funcs_*.c` + `lookup.cpp` +
  `recomp_overlays.inl` (`recomp_entrypoint` → `eu_recomp_entrypoint`,
  `func_80125950` → `eu_func_80125950`, `dma_read` → `eu_dma_read`, …).
  `get_entrypoint_address()` devuelve `0x80125900` en ambos: renombrar la
  función a `eu_get_entrypoint_address()` (el valor no cambia).
  `get_rom_name()` y `aspMain`: **no copiarlos** (son idénticos; se compila
  la copia USA una vez, §2.2).
- `work/rea-eu-100/eu-tree/RecompiledPatches/` → `RecompiledPatches_eu/`:
  renombrar los 317 nombres de `funcs.h`/`patches.c` **y** las referencias
  a funciones del juego que `patches.c` hace por nombre
  (`func_80127D30`, `func_80127ED4` → sus `eu_…`); renombrar
  `sssv_patches_bin` → `sssv_patches_bin_eu` en `patches_bin.c/.h`.
- `src/game/trophy_collision_patch.cpp` EU → `trophy_collision_patch_eu.cpp`
  con `sssv_patch_trophy_collision_guard_eu` y su constante `0x803AD423`;
  la USA queda como `…_us` (o sin sufijo). Actualizar el texto del hook en
  `sssv.eu.toml` para llamar a la versión `_eu`.
- Verificación del paso: `readelf --dyn-syms` del `.so` unificado debe dar
  **cero** nombres `func_*`/`recomp_entrypoint` sin prefijo que existan en
  las dos regiones; y los conteos deben ser 1.736 USA + 1.727 EU.

### Paso 2 — CMake: dos bibliotecas estáticas por región, un solo `.so`

En `android-port/host/CMakeLists.txt` (siguiendo el patrón actual,
líneas 110-111 y 144-147):

- `RecompiledFuncsUS` ← `upstream/RecompiledFuncs/funcs_*.c` (+ `lookup.cpp`).
- `RecompiledFuncsEU` ← `RecompiledFuncs_eu/` (sin `lookup.cpp`, sin `aspMain.cpp`).
- `PatchesLibUS` ← `upstream/RecompiledPatches/patches.c` + `patches_bin.c`.
- `PatchesLibEU` ← `RecompiledPatches_eu/`.
- `aspMain.cpp` (USA) se compila una sola vez.
- `SssvRecomp` enlaza las cuatro + `librecomp` + `ultramodern` + resto
  (línea 216 actual). Las dos `RecompiledFuncs` no comparten ya ningún
  símbolo global, así que el enlace es limpio.

### Paso 3 — `main.cpp`: dos entradas, un solo vector

En `upstream/src/main/main.cpp:1042-1060` (misma ubicación en EU):

```cpp
std::vector<recomp::GameEntry> supported_games = {
    {   // USA 1.0 (sin cambios)
        .rom_hash = 0x912A068AADB0D0C5ULL,
        .internal_name = "SILICON VALLEY",
        .display_name = "Space Station Silicon Valley",
        .game_id = u8"sssv.n64.us.1.0",
        .mod_game_id = "sssv",
        .save_type = recomp::SaveType::Eep4k,
        .entrypoint_address = get_entrypoint_address(),       // 0x80125900
        .entrypoint = recomp_entrypoint,
        .on_init_callback = sssv::on_init,
    },
    {   // EU 1.0 (PAL)
        .rom_hash = 0x9113E8C8669617A4ULL,
        .internal_name = "Silicon Valley",
        .display_name = "Space Station Silicon Valley",
        .game_id = u8"sssv.n64.eu.1.0",
        .mod_game_id = "sssv",
        .save_type = recomp::SaveType::Eep4k,
        .entrypoint_address = eu_get_entrypoint_address(),   // 0x80125900
        .entrypoint = eu_recomp_entrypoint,
        .on_init_callback = sssv::on_init,                   // compartido (§2.4)
    },
};
```

El bucle `main.cpp:1364-1366` ya registra ambas sin cambios.

### Paso 4 — Registrar overlays/parches POR REGIÓN, antes de arrancar

- Dividir `src/main/register_overlays.cpp` y `register_patches.cpp` en
  variantes `_us` / `_eu` (cada TU incluye su `.inl` y su `patches_bin`;
  las tablas son `static`, así que no colisionan).
- **Quitar** las llamadas `main.cpp:1372-1373` del arranque.
- Nueva función `sssv::register_region(game_id)` que llama a la variante
  que corresponda. Se invoca desde el auto-start (`main.cpp:238-242`,
  `update_gfx()`), justo antes de `recomp::start_game(game_id, {})`,
  con el `game_id` que devolvió el frontend. Como `init_overlays()` se
  re-ejecuta en cada arranque (`recomp.cpp:496`), cambiar de región en un
  arranque posterior funciona si se vuelve a registrar antes del siguiente
  `start_game()`. El launcher de PC seguiría mostrando solo `[0]` (§1):
  en Android no se usa; no bloquear 1.1 por eso.

### Paso 5 — Frontend nativo: elegir la región por hash

En `android-port/host/src/sssv_android_frontend.cpp`
(`select_rom_if_any()`, hoy `:182-230`):

- Añadir un global `g_active_game_id` (y `g_active_region`).
- Al recibir `--rom`: probar `select_rom(ruta, "sssv.n64.us.1.0")`; si no es
  `Good`, probar `select_rom(ruta, "sssv.n64.eu.1.0")`. Guardar el que
  funcionó; si ninguno, rechazar (mensaje "ROM no válida: ni USA 1.0 ni
  EU 1.0").
- Sin `--rom`: `check_all_stored_roms()` ya valida ambas guardadas; elegir
  la válida (si hay dos guardadas, preferir la última elegida / la que
  indique Java; no hay ambigüedad si solo hay una).
- El marcador `.rom_validated_<región>_<versión>` y el fingerprint del ROM
  guardado (`:79-88`, `:103-121`) se parametrizan con la región activa.
- `update_gfx()` (`main.cpp:238`) usa `g_active_game_id` en vez de
  `supported_games[0].game_id`.

### Paso 6 — Java: constantes de región → variables

En `MainActivity.java` y `SaveSlots.java`:

- Al elegir ROM en el selector (SAF): leer los primeros 64 bytes y mirar
  el byte `0x3E` (`'E'` → USA, `'P'` → EU; respaldo: código `NSVE`/`NSVP`
  en `0x3B`). **Nunca** el nombre `0x20` (§4.3).
- Copiar a `rom-us.z64` o `rom-eu.z64` según lo detectado y pasar ese
  `--rom` a `GameActivity`. `STORED_ROM` pasa a ser el archivo guardado de
  la región activa; `SAVE_NAME` igual. Los textos "USA/Europa" y el hash
  mostrado salen de la región detectada. `GameActivity.java` no cambia.

### Paso 7 — Versión y pruebas de aceptación (1.1)

- `version_string` en `main.cpp` → `"1.1"` (mismo paquete y firma: actualiza
  a ambas instalaciones 1.0.1 sin desinstalar).
- Checklist antes de entregar: (1) el `.so` enlaza sin duplicados
  (conteo de símbolos §6 paso 1); (2) arranca con ROM USA y guarda en
  `saves/sssv.n64.us.1.0.bin`; (3) arranca con ROM EU y guarda en
  `saves/sssv.n64.eu.1.0.bin`; (4) cambiar de ROM (USA→EU y EU→USA) sin
  reinstalar, cada una arranca su juego; (5) una ROM que no es ni USA 1.0
  ni EU 1.0 se rechaza con mensaje claro; (6) tamaño del APK ≈ 48 MB;
  (7) partida EU completa en el teléfono para el pendiente PAL 50 Hz (§4.4).

## 7. Alternativas si el renombrado resultara demasiado frágil

1. **Dos `.so` en un mismo APK** (`libSssvRecompUs.so` +
   `libSssvRecompEu.so`, cada uno con su runtime completo, y un `.so`
   lanzador mínimo que haga `dlopen` del que toque): evita renombrar nada,
   porque cada `.so` es su propio espacio de símbolos. Coste: el runtime
   compartido (~13,4 MB) se duplica → APK ≈ **61 MB**; y `SDLActivity` /
   `SDL_main` / JNI habría que re-cablearlos al `.so` cargado. Peor que el
   plan §6, pero viable como plan B.
2. **Seguir con dos APK desde EL MISMO código, sin copias divergentes**
   (lo que hay que hacer de todos modos si no se unifica): un solo árbol
   `upstream/` + `android-port/` con la región como parámetro de build
   (`REGION=us|eu`): `supported_games`, el frontend y las constantes Java se
   generan desde ese parámetro; se acabaron las copias `eu-tree/`, `eu-host/`,
   `eu-app/` que divergen. Es el mínimo imprescindible aunque no se unifique:
   hoy un arreglo en USA no llega a EU salvo copiándolo a mano.

## 8. Hallazgo lateral (no pedido, pero afecta al diseño)

La lógica de migración del `rom.z64` heredado de 1.0 en
`MainActivity.java:344-356` clasifica la región por el nombre interno
`0x20` (`"SILICON VALLEY"` vs `"Silicon Valley"`). Medido: **ambos ROM
reales devuelven `"Silicon Valley"`** (§4.3). En la build USA un `rom.z64`
USA legítimo se marca como "de la otra región" y no se migra; en la build
EU un `rom.z64` USA se migraría como propio y el nativo lo rechazaría
después. Recomendación: en 1.1, migrar por byte `0x3E` o por hash, nunca por
el nombre `0x20`. (También conviene corregir el `internal_name` USA de
`main.cpp:1045` a `"Silicon Valley"` para que un USA de otra versión se
clasifique como `IncorrectVersion` en vez de `IncorrectRom`.)

## 9. Límites de esta investigación

- No se modificó ni compiló ningún código; el plan §6 no está probado en
  compilación. El riesgo principal es práctico (que el script de renombrado
  deje algún nombre sin renombrar: la verificación del paso 1 lo caza antes
  de compilar la app).
- No se probó en teléfono: el PAL 50 Hz EU y el cambio de región en caliente
  quedan para la checklist §6 paso 7.
- La estimación de tamaño (±0,5 MB) usa tamaños de símbolos dinámicos
  (`readelf --dyn-syms`); el tamaño final real puede variar ligeramente por
  alineación y por la tabla de overlays EU.

## Fuentes (archivos:líneas verificados en disco)

- `upstream/src/main/main.cpp:1042-1060` (USA `supported_games`),
  `:238-242` (auto-start), `:1364-1366` (registro), `:1372-1373`,
  `:1216-1219` (`supported_games[0]`), `:1523` (`recomp::start()`).
- `work/rea-eu-100/eu-tree/src/main/main.cpp:1042-1060` (EU `supported_games`).
- `upstream/lib/N64ModernRuntime/librecomp/include/librecomp/game.hpp:21-47,88-92,125`.
- `upstream/lib/N64ModernRuntime/librecomp/src/recomp.cpp:55,63-65,75-91,164-167,198-221,360-408,477,496,520,538-546,837`.
- `upstream/lib/N64ModernRuntime/librecomp/src/overlays.cpp:15-50,274-300`.
- `upstream/lib/N64ModernRuntime/librecomp/src/pi.cpp:107-113,240-244`.
- `upstream/lib/N64ModernRuntime/N64Recomp/include/recomp.h:22` (`RECOMP_FUNC` débil en Clang).
- `upstream/lib/N64ModernRuntime/ultramodern/src/events.cpp:427-470` (modo VI dummy, `osViSetMode`).
- `upstream/lib/RecompFrontend/recompui/src/base/ui_launcher.cpp:27,633-634`.
- `android-port/host/src/sssv_android_frontend.cpp:79-88,103-121,182-230`;
  `android-port/host/CMakeLists.txt:110-111,144-147,216`.
- `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/MainActivity.java:65-82,344-356,455-467`;
  `SaveSlots.java:18-24`; `GameActivity.java` (idéntico).
- `upstream/RecompiledFuncs/funcs.h` (1.736), `funcs_0.c` (diff 2.759 líneas),
  `recomp_overlays.inl:1728-1730`; EU: `funcs.h` (1.727), `recomp_overlays.inl:1739-1741`.
- `upstream/RecompiledPatches/funcs.h` (317, diff 0), `patches.c` (diff 7.868 líneas),
  `patches_bin.h:5-6`, `recomp_overlays.inl:375,383` (tablas `static`).
- `upstream/rsp/aspMain.cpp` = `eu-tree/rsp/aspMain.cpp` (diff vacío);
  `upstream/RecompiledFuncs/lookup.cpp` = EU (diff vacío).
- `upstream/src/game/trophy_collision_patch.cpp:10` vs EU (`0x803AD3F3` vs `0x803AD423`).
- `VERIFICACION_ROM_EUROPA.md:60-91` (hashes, entrypoint, 2.º `GameEntry` ya anticipado).
- APK 1.0.1: `~/workspace/your_files/SSSV-arm64-1.0.1.apk` (45.434.395 B),
  `SSSV-arm64-EU-1.0.1.apk` (45.446.683 B); `.so` en
  `work/build/apk-libs[-eu]/arm64-v8a/libSssvRecomp.so`.
- ROM: `upstream/sssv.us.z64` (SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b`,
  8.388.608 B); EU `~/workspace/user/files/SpaceStation_Silicon_Valley__Europe___En_Fr_De_Es_It_Nl_Pt__2_1ftc.z64`
  (SHA-1 `23710541bb3394072740b0f0236a7cb1a7d41531`, 8.388.608 B); cabeceras
  leídas con `od` (nombre `0x20`, código `NSVE`/`NSVP`, byte `0x3E`).
