# SSSV arm64 1.1 — Informe final de build

Fecha: 2026-12-05 · Constructor: subagente (sesión `042f29b0-97f7-4a98-8148-efe5e419701f`)
Especificación: `work/auditoria_flujo_arranque_1.1.md`, `work/unificacion_usa_eu_1.1.md`,
`work/texturas_mali_1.1.md`. **Nada subido a GitHub** (la release la crea el usuario;
carpeta lista en `github-1.1/`, tag `v1.1`).

## 1. Decisión: UN SOLO APK (plan A, conseguido)

**Veredicto: unificado.** Un solo APK `SSSV-arm64-1.1.apk` con USA + Europa dentro,
sin plan B (dos `.so`) y sin dos APK. Evidencia en disco (ver §2):

- El `.so` lleva los dos juegos: cadenas `sssv.n64.us.1.0` y `sssv.n64.eu.1.0`,
  `func_80125950` (USA) 1 vez + `eu_func_80125950` (EU) 1 vez, `sssv_patches_bin`
  y `sssv_patches_bin_eu` de 91.792 B cada uno, en direcciones distintas.
- Tamaño 49.153.563 bytes (~46,9 MB): +3,7 MB sobre la 1.0.1 USA, cerca de los
  ~47,9 MB estimados (el estimado contaba el APK completo; el real quedó un
  poco por debajo).

## 2. Entrega

| Dato | Valor |
|---|---|
| APK | `~/workspace/your_files/SSSV-arm64-1.1.apk` |
| Tamaño | 49.153.563 bytes |
| SHA-256 | `5b9b3a7749372f63c21f2c3bf9f83a7461ddaa787237342b58e61cc195955108` |
| Paquete | `com.cristhiantey.sssvrecompiled` (mismo que 1.0/1.0.1: se instala encima, guardados conservados) |
| versionCode / versionName | 13 / `1.1` |
| minSdk / targetSdk | 30 / 36 |
| ABI | solo `arm64-v8a` (`aapt2 dump badging`: `native-code: 'arm64-v8a'`) |
| Firma | apksigner v3 `true`, 1 firmante (debug keystore del toolchain, como 1.0/1.0.1) |
| zipalign | `zipalign -c -p 4` OK (páginas 16K para los `.so`) |
| ROM en el APK | 0 (comprobado por el script de empaquetado y por inspección) |
| Turnip / PanVK | 0 restos |
| Marca | «Cristhian Tey» presente en `classes.dex` |
| `.so` dentro del APK | `libSssvRecomp.so` 19.608.280 B + `libSDL2.so` 1.408.760 B |

Verificaciones del `.so` (sin strip, `work/build/host-android-1.1/libSssvRecomp.so`,
`llvm-nm --defined-only`): `func_80125950` ×1, `eu_func_80125950` ×1,
`sssv_patches_bin` 0x16690 B, `sssv_patches_bin_eu` 0x16690 B, ambas cadenas
`sssv.n64.us.1.0` / `sssv.n64.eu.1.0`.

## 3. Por qué v0.4 arrancaba y 1.0 no (causa raíz, auditoría F1)

- **1.0:** `main.cpp` llamaba `recomp::start_game()` **antes** de `recomp::start()`
  (línea ~1491 de la 1.0). Eso ponía `game_status = Running` antes de que
  existiera el hilo VI; el primer tick VI llamaba `update_vi()` con
  `next_state->mode == nullptr` → SIGSEGV cerca de 0 en el hilo VI, antes del
  primer fotograma. Sin `last_boot_error.txt` y sin mensaje: splash infinita.
- **v0.4 / 1.0-beta arrancaban** porque `start_game()` solo se llamaba desde el
  launcher, segundos después, con el modo VI dummy ya fijado.
- **1.0.1 y 1.1:** nunca `start_game()` antes de `start()`. El auto-start se
  dispara **diferido dentro de `update_gfx()`**, con VI dummy + contexto RT64 +
  ROM cargada + mods listos, en el mismo orden que el clic «Start Game»
  (`update_game_mod_id` → `start_game` → `hide_all_contexts`). La 1.1 conserva
  ese orden y lo mejora (ver §4).
- **Residual grave de la 1.0.1 (F7), corregido en 1.1:** `sssv_has_presented` se
  ponía con *cualquier* present (dummy/launcher/juego) y la splash escribía
  `boot_ok.txt` aunque el juego no hubiera arrancado. Ahora hay dos flags:
  `sssv_has_presented` (quita la splash) y `sssv_game_presented` (solo si el
  present ocurre con el juego ya iniciado), y `boot_ok.txt` solo se escribe
  con el segundo (`main.cpp:112,139,311`, `GameActivity.java:45,129`,
  `touch_controls.cpp: nativeHasGamePresented`).

## 4. Flujo de arranque propio (1.1) — paso a paso

Estados visibles en español en la splash (sondeo cada 250 ms de
`logs/boot_state.txt`, `GameActivity.java:261,313`):

| Estado (`boot_state.txt`) | Texto en pantalla |
|---|---|
| `ROM_USA <bytes>` / `ROM_EU <bytes>` | «ROM encontrada: USA/Europa · 8.388.608 bytes» |
| `ROM_VERIFICADA USA/EU` | «ROM verificada ✓» |
| `ROM_NO_VALIDA` | motivo exacto de `last_boot_error.txt` |
| `MOTOR` | «Motor inicializando…» |
| `JUEGO` | «Juego cargando…» |
| `PRIMER_FOTOGRAMA` | «Primer fotograma…» |

Pasos (nativo + Java):

1. **Menú** (`MainActivity.java`): `prepareFolder()` prepara `SSSVRecompiled/`
   para **ambas** regiones (`rom-us.z64`/`rom-eu.z64`, guardados
   `sssv.n64.us/eu.1.0.z64`). El `rom.z64` heredado de 1.0 se migra a su región
   por byte `0x3E` + nombre (F13: las copias `rom-us/rom-eu` **ya no se borran**
   cuando el guardado existe — son el respaldo si el guardado sale corrupto).
   Si `prepareFolder` falla, `prepareFailed` bloquea el auto-start y el menú
   muestra el motivo exacto (F16).
2. **Elegir ROM** (`importRom`, `MainActivity.java`): copia a `.part`, valida
   **antes de aceptar**: cabecera N64 (3 órdenes de bytes), tamaño exacto
   8.388.608, nombre `0x20` = `"Silicon Valley"`, código `NSVE` (USA) o `NSVP`
   (Europa). Cualquier otro juego/versión se rechaza en milisegundos (F10).
   Solo se borra el guardado de **esa** región; se fija la región activa en
   `active_region.txt` y el contador de fallos vuelve a 0.
3. **Arranque** (`startGame` → `GameActivity`): `--data`, `--start`,
   `--region us|eu` (preferencia) y `--rom <archivo de la región activa>`
   (`GameActivity.java: getArguments`). Antes de lanzar, `endGameProcess()`
   mata el proceso `:game` viejo **y verifica que murió** (sondeo hasta 2 s,
   F14 — antes solo dormía 300 ms y un proceso viejo colgaba el arranque).
4. **Selección por hash** (`sssv_android_frontend.cpp:243`,
   `sssv_android_select_rom_if_any()`): con `--rom`, prueba `select_rom` con
   la región del hint primero y luego la otra (el intento fallido no escribe
   nada). Éxito → fija `g_active_game_id`, escribe `ROM_USA/EU <bytes>` +
   `ROM_VERIFICADA <REGION>` y el marcador por región+versión. Doble fallo →
   estado `ROM_NO_VALIDA` + `last_boot_error.txt` con el motivo más específico
   (`rom_error_text()`: FailedToOpen / NotARom / IncorrectRom /
   IncorrectVersion / NotYet / OtherError, en español) + `return false` (F2).
   Sin `--rom`: `check_all_stored_roms()` hashea ambas guardadas; activa = hint
   si válida, si no la única válida; si ninguna y `--start` → error «No hay
   ninguna ROM guardada válida…» + `return false`; sin `--start` (launcher) →
   sigue al menú.
5. **Registro de la región** (`main.cpp:1588`): tras la selección,
   `sssv::register_region(sssv_android_active_game_id())` registra **solo** la
   región activa (parches + overlays), una sola vez por proceso
   (`upstream/src/main/register_region.cpp:10`). En no-Android, USA.
   Después, estado `MOTOR`.
6. **Errores de versión/audio** (`main.cpp:1335` y `reset_audio`): escriben
   `last_boot_error.txt` en español en vez de fallar en silencio (F9).
7. **`recomp::start()`** (`main.cpp`): crea VI dummy, contexto RT64, mods.
   Si el renderer falla, `events.cpp:240` pone dummy antes de `update_vi()` y
   `init_events()` escribe en Android el mensaje «La GPU no se pudo iniciar
   (Vulkan). Prueba «Modo seguro Mali» en Ajustes…» (F8; el `throw` posterior
   sigue, pero el error ya quedó en el archivo).
8. **Auto-start diferido** (`update_gfx()` en `main.cpp`): usa
   `sssv_android_active_game_id()` (no `supported_games[0]`), busca el
   `mod_game_id` por `game_id`, escribe estado `JUEGO`, y arranca en el orden
   del clic «Start Game». El primer present con juego iniciado marca
   `sssv_game_presented` y escribe `PRIMER_FOTOGRAMA`.
9. **Splash** (`GameActivity.java`): se quita al primer present. Error a los
   25 s sin present: vista de error con el motivo de `last_boot_error.txt` +
   «Reintentar» + «Volver al inicio» (F2/F5). `boot_ok.txt` lo escribe un
   sondeo **aparte** cada 500 ms solo cuando `nativeHasGamePresented()` es
   true (F7).
10. **Vuelta al menú** (`MainActivity.java: maybeAutoStart`): con 1 o ≥2 fallos
    muestra el motivo exacto de `last_boot_error.txt` si es reciente; con 2
    fallos seguidos, no más auto-start.
11. **Canal único de error**: `logs/last_boot_error.txt`, escrito por
    `sssv_android_write_boot_error()` (`sssv_android_frontend.cpp:80`) y por
    `recompui::message_box()` en Android, que **no** llama a
    `SDL_ShowSimpleMessageBox` (bloqueante, detrás de la splash): escribe el
    error y retorna (`ui_state.cpp:909`, F5).
12. **ROM corrupta** (F6): `check_stored_rom()` / `load_stored_rom()` en
    `recomp.cpp:202,244` **renombran** el guardado a `<nombre>.z64.corrupta`
    (borrando `.corrupta` previa) en vez de borrarlo, con el mensaje «La ROM
    guardada estaba dañada y se retiró… Elige de nuevo tu ROM en el menú.»
13. **Marcador `.rom_validated`**: por región y versión
    (`.rom_validated_us_1.1` / `_eu_1.1`); **nunca sustituye al hash**
    (`recomp::start()` re-hashea siempre; el marcador solo ahorra la
    re-lectura en el camino con `--rom`).
14. **Guarda `mode==nullptr`** (F4): `vi_thread_func()` en `events.cpp:240`
    pone `set_dummy_vi(false)` si `get_next_state()->mode == nullptr` justo
    antes de `update_vi()`.
15. **Guardados por región** (`SaveSlots.java`): `SAVE_NAME` dinámico vía
    `MainActivity.activeSaveName()` (`sssv.n64.us/eu.1.0.bin`); copias
    `slotN.bin` (USA) / `slotN-eu.bin` (EU) para no mezclar partidas.
16. **FPS por defecto por región** (`SettingsActivity.java`): `writeDefaults()`
    y `currentFrameRate()` usan 50 si EU (PAL) y 60 si USA.
17. **Versión en la app**: `main.cpp:94` `version_string = "1.1"`; pie de
    ajustes «Cristhian Tey · SSSV arm64 · 1.1».

Invariantes de la auditoría §5.2, todas cumplidas: nunca `start_game()` antes
de `start()`; nunca `EXIT_FAILURE` silencioso sin `last_boot_error.txt`;
`message_box` no bloqueante en Android; marcador nunca sustituye al hash; no
borrar ROM guardada (renombrar a `.corrupta`); `boot_ok.txt` solo con juego
iniciado + present posterior a `start_game()`; guarda en `update_vi()`; launcher
es estado válido, no fallo; cada fallo deja línea `[SSSV][BOOT]` en `game.log`.

## 5. Unificación USA+EU — cómo se hizo

- **Base**: el runtime ya soporta N juegos (`recomp.cpp:55 game_roms`,
  `register_game:75-91`, `main.cpp` itera `supported_games`, ahora con 2
  entradas: USA `game_id sssv.n64.us.1.0`, hash XXH3 `0x912A068AADB0D0C5`,
  entrypoint `0x80125900`; EU `game_id sssv.n64.eu.1.0`, hash
  `0x9113E8C8669617A4`, entrypoint `eu_recomp_entrypoint` (mismo valor
  `0x80125900`), mismo `on_init_callback = sssv::on_init`.
- **Renombrado EU** (`work/rename_eu_1.1.py`, ~205 s): 1.991 nombres, 15.180
  sustituciones en 41 archivos, 0 originales restantes. Copias en
  `upstream/RecompiledFuncs_eu/` y `upstream/RecompiledPatches_eu/` (origen
  intacto en `work/rea-eu-100/eu-tree/`). Especiales: `get_entrypoint_address`
  → `eu_get_entrypoint_address` (definida en `lookup_eu.cpp`),
  `sssv_patches_bin(_size)` → `sssv_patches_bin_eu(_size)`,
  `sssv_patch_trophy_collision_guard` → `..._guard_eu`
  (`upstream/src/game/trophy_collision_patch_eu.cpp`, constante EU
  `0x803AD423`; USA `0x803AD3F3`). Compartidos sin renombrar (una sola copia):
  `load_overlays`, `recomp_get_*`, `aspMain`, `get_rom_name`.
- **CMake** (`android-port/host/CMakeLists.txt`): libs `RecompiledFuncsEU`,
  `PatchesLibEU`, `SssvOverlaysEU`, `SssvPatchesEU` (separadas porque ambos
  `.inl` incluyen un `"funcs.h"` distinto) + `register_region.cpp` y
  `trophy_collision_patch_eu.cpp` en `SssvRecomp`. Checks fatales si faltan
  `RecompiledFuncs_eu/funcs.h` o `RecompiledPatches_eu/patches.c`.
- **Registro por región**: `register_overlays_eu.cpp` /
  `register_patches_eu.cpp` / `register_region.cpp` (`sssv_game.h` declara las
  tres). Registrar dos veces rompería (`manual_patch_symbols` duplicado →
  `quick_exit`; `register_patches` no es idempotente): una sola llamada por
  proceso, después de `select_rom_if_any()` y antes de `recomp::start()`.
- **Problema de enlace encontrado y corregido (2026-12-05)**: el renombrado
  inicial también renombró 62 símbolos `*_recomp` del **runtime**
  (`osInitialize_recomp`, `osGetTime_recomp`, `__ll_div_recomp`, …),
  definidos **una sola vez** en librecomp/ultramodern
  (`ultra_translation.cpp` y demás) e idénticos para ambas regiones. El
  enlace fallaba con `undefined symbol: eu_osInitialize_recomp` (y 60 más).
  Fix: esos 62 nombres volvieron a su forma sin prefijo en el árbol EU
  (las 14 `*_recomp` que **sí** son código del juego — `memcpy_recomp`,
  `sprintf_recomp`, `__cosf_recomp`, … — conservan `eu_` porque el juego las
  define). Lista completa en `work/runtime_recomp_names.txt` (139 nombres) y
  exclusión permanente en `NEVER` de `work/rename_eu_1.1.py` (146 entradas):
  si el script se re-ejecuta, no vuelve a romper el enlace.
- **Detección de región**: el nombre interno de cabecera `0x20` es
  `"Silicon Valley"` en AMBAS ROM — nunca se usa para distinguir regiones
  (tampoco `internal_name "SILICON VALLEY"` de la 1.0.1). Detección por byte
  `0x3E` (`'E'` USA / `'P'` Europa) como pre-filtro rápido en Java
  (`MainActivity.java: romHeaderOf/parseRomHeader`, con normalización de
  byte order `.z64`/`.v64`/`.n64`) + código `NSVE`/`NSVP` + **hash XXH3
  completo** en el nativo. Entrypoint USA/EU `0x80125900`, `dma_read` +
  hook `load_overlays` `0x80129290` en ambas; colisión USA `0x802B75CC`,
  EU `0x802B75EC`; hitbox trofeo USA `0x803AD3F3`, EU `0x803AD423` (+0x30).

## 6. Texturas Mali — Fix A/B/C (RT64)

- **Fix A (principal)** — `upstream/lib/rt64/src/hle/rt64_state.cpp`
  (re-evaluación por coordenadas reales): eliminado el guarda `bigTextureCheck`
  (FIXME); la re-evaluación con `maxTexcoord` se aplica ahora a **todos** los
  tiles rawTMEM, limpiando el flag solo cuando el rango es finito
  (`maxTexcoord.x/y` en `[0, 0x10000)`). Si el rango falló (INT_MIN/INT_MAX),
  el tile se queda rawTMEM. Suelos grandes genuinos siguen rawTMEM (trabajo
  de 1.2, no de 1.1).
- **Fix B (defensivo)** — `upstream/lib/rt64/src/render/rt64_framebuffer_renderer.cpp`
  (`createGPUTiles`): un MISS de `useTexture()` en modo compacto liga el slot
  reservado en blanco (`compactTextureLimit - 1`, siempre ligado al dummy en
  `updateShaderDescriptorSet`) con `rawTMEM=false`, en vez del índice 0. Log:
  «drawing blank instead of cache index 0».
- **Fix C (diagnóstico)** — `rt64_state.cpp`: `RT64: tiles:` cuenta solo tiles
  válidos (`%u validas`); cuando `rawTMEM == 0` y hay tile-copies, detalla el
  primer tile-copy (`fmt/siz/line/tmem/WxH` + `copy WxH`).
- **«Texturas seguras (Mali)» sigue OFF por defecto** (en defaults Android
  casi no-op; encenderlo no cura el suelo y quita efectos reales). NO se
  fuerza decodificación de suelos genuinamente rawTMEM (eso es 1.2).
- **Render al 100% SIN confirmar** hasta prueba en teléfono.

## 7. Qué se conserva de 1.0/1.0.1 (sin regresión)

Iconos táctiles v2, ajustes morados, FPS reales 20/30/50/60 + VSync +
contador, watermark «Cristhian Tey», deadzone 5%, multitouch, logo SSSV,
50 Hz EU por defecto (de config de refresco, no de `osTvType`, NTSC en
ambos), sin launcher de PC visible; ajustes/cambio de ROM/mods desde menú de
inicio y pausa.

## 8. Build — cómo se hizo (reproducible)

Toolchain `~/workspace/android-toolchain/` (NDK r28c, JDK 17), **sin Gradle**,
build supervisado (nada detached), `TMPDIR` en disco workspace.

```sh
./work/build_native_1.1.sh configure   # CMake → work/build/host-android-1.1
./work/build_native_1.1.sh build       # -j2 → libs a work/build/apk-libs-1.1/arm64-v8a
./android-port/build/package_apk_sssv_1.1.sh   # aapt2 + javac + d8 + zipalign + apksigner
```

Incidencias del build (todas resueltas en esta sesión, quedan en el código):
1. `SssvPatchesEU`/`SssvOverlaysEU` sin includes del runtime → faltaban
   `sse2neon.h`, `lightweightsemaphore.h`, `json/json.hpp`. Fix: los dos
   targets espejan la lista de includes de `SssvRecomp` (con su dir de región
   primero). Nota: el include de JSON es `thirdparty/`, no `thirdparty/json`
   (el archivo es `thirdparty/json/json.hpp`).
2. `main.cpp:1600: #endif without #if` — un `#endif` sobrante tras el bloque
   `#if defined(__ANDROID__) … #else … #endif` del registro de región.
   Eliminado.
3. Enlace: 62 `eu_*_recomp` sin definir (ver §5). Fix: revertidos a la forma
   del runtime; exclusión permanente en `rename_eu_1.1.py`.

Logs: `work/logs/cmake_configure_usa_1_1.log`, `work/logs/cmake_build_usa_1_1.log`.
Build 1.0.1 intacto aparte (`work/build/host-android/`, `apk-libs/`,
`apk-build/`, scripts `*_1.0.1.sh` sin tocar).

## 9. Prueba en teléfono (pendiente — Edge 40 Neo, Dimensity 7030, Mali-G68)

Instalar `SSSV-arm64-1.1.apk` encima de la 1.0.1 (mismo paquete; los guardados
se conservan). Pasar después `SSSVRecompiled/logs/game.log` +
`last_boot_error.txt` si algo falla.

1. **USA**: con el ROM USA 1.0 guardado, abrir la app → debe entrar directo
   al juego; la splash debe mostrar «ROM encontrada: USA» → «ROM verificada ✓»
   → «Motor inicializando…» → «Juego cargando…» → primer fotograma. Jugar y
   comprobar guardado (`saves/sssv.n64.us.1.0.bin`) y 60 FPS.
2. **EU**: en el menú, «Cambiar ROM» → elegir el ROM Europa 1.0 → debe entrar
   directo; splash «ROM encontrada: Europa» → «ROM verificada ✓»; menús en
   español, 50 FPS, guardado separado (`saves/sssv.n64.eu.1.0.bin`). Volver a
   USA sin reinstalar (cambiar ROM de nuevo) y comprobar que cada región
   conserva su partida.
3. **Sin ROM**: borrar `rom-us.z64`, `rom-eu.z64` y ambos guardados (o instalar
   en limpio) → el menú debe pedir la ROM y **no** entrar al juego ni quedarse
   en splash infinita.
4. **ROM de la otra región / ROM no válida**: elegir un ROM que no sea SSSV
   1.0 USA/EU → pantalla de ERROR con el motivo exacto (no silencio, no
   cierre sin mensaje). Repetir con un ROM corrupto (guardado con hash
   incorrecto) → debe retirarse a `.corrupta` y mostrar «La ROM guardada
   estaba dañada y se retiró. Elige de nuevo tu ROM.»
5. **Texturas**: jugar en zonas con suelos/HUD/sprites que antes salían con
   rayas multicolor; comprobar si el Fix A las cura y pasar el log
   `RT64: tiles:` si alguna persiste.
6. **2 fallos seguidos**: forzar dos arranques fallidos seguidos → el tercero
   ya no debe auto-arrancar.

## 10. Pendientes y riesgos conocidos

- **Nada de la 1.1 está probado en teléfono** (ni USA, ni EU, ni el cambio de
  región, ni los errores). El build está verificado en disco; el arranque real
  y el render solo se confirman con la prueba del §9.
- `on_launcher_init` sigue usando `supported_games[0]` (USA) para el menú
  launcher — aceptado en Android porque el auto-start salta el launcher.
- El fix de texturas no cubre suelos genuinamente rawTMEM (1.2).
- GitHub: `github-1.1/` lista (README + PARA_GITHUB + `.gitignore` copiados
  de `github-1.0.1/` y actualizados a 1.1 / code 13 / un solo APK). **Sin
  subir**: la release la crea el usuario a mano desde su cuenta cristhiantey.
