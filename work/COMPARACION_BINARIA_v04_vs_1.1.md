# Comparación binaria SSSV v0.4 USA vs 1.1 unificada

Fecha: 2026-12-05. Herramientas: `aapt2 dump badging/xmltree/resources` (build-tools 34.0.0),
`unzip -l`, `sha256sum`, `nm -D`, `readelf`, `strings`, `apksigner verify --print-certs`
(JDK 17 Temurin). Trabajo en `/tmp/sssv_cmp/` (v04/ y v11/ extraídos).

## 1. Qué APK v0.4 se encontró (exacto)

**NO existe ningún `SSSV-arm64-v0.4.apk` en el disco.** Buscado en `~/workspace/your_files/`
y en `~/workspace/sssv-recompilado-apk/work/build/` (y `find` por todo `~/workspace`):
la v0.4 existe con otro nombre:

- **Ruta:** `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.4.apk`
  → symlink a `~/workspace/goals/space-station-silicon-valley-android-port-for-mali/files/SpaceStationSiliconValley-Mali-v0.4.apk`
- **Tamaño:** 45.810.183 bytes — **SHA-256:** `62ae3273cdf6284d4025ac2971b00ae0738edc55e55e3bcd4f9e2cf86c3da911`
- **aapt2:** package `com.cristhiantey.sssvrecompiled`, versionCode **4**, versionName **0.4**,
  label `Space Station Silicon Valley: Recompiled`, minSdk 30 / targetSdk 36, native-code `arm64-v8a`
- Origen confirmado por el script `android-port/build/package_apk_sssv_v04.sh`
  (`OUT=~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.4.apk`, `--version-code 4 --version-name 0.4`).

**En `work/build/` NO hay APK v0.4:** `apk-build/app-aligned.apk` (45.418.484 B,
SHA `ab584dc417f0…`) no es la 1.0 entregada (45.430.299 B, SHA `dc70ed91…`) ni la v0.4;
es un intermedio de la era 1.0. `apk-libs/arm64-v8a/libSssvRecomp.so`
(SHA `5003a5e6…`) no coincide con la v0.4 extraída (`9143d395…`).
En cambio `apk-libs-1.1/arm64-v8a/libSssvRecomp.so` (SHA `ab91f524…`) **es byte a byte
la 1.1 extraída** — procedencia de la 1.1 confirmada.

## 2. Identidad de la 1.1

- **Ruta:** `~/workspace/your_files/SSSV-arm64-1.1.apk` — **49.153.563 bytes**,
  **SHA-256 `5b9b3a7749372f63c21f2c3bf9f83a7461ddaa787237342b58e61cc195955108`** (coincide con el dato de la tarea).
- **aapt2:** mismo package `com.cristhiantey.sssvrecompiled`, versionCode **13**, versionName **1.1**,
  label **`SSSV arm64`**, mismos SDK (min 30 / target 36 / compile 36) y mismos permisos
  (`MANAGE_EXTERNAL_STORAGE`, `VIBRATE`).
- **Firma: MISMA en ambas** — `apksigner`: `CN=Android Debug, O=Android, C=US`,
  SHA-256 del certificado `8594ea8a80230e5d788c49e9872356b68e67e0bfb98bccfc0aff131ea77778d4`
  (debug keystore del toolchain). La 1.1 se instala encima de la v0.4 sin desinstalar.
  (Los `.RSA` difieren en hash porque firman contenido distinto, el certificado es el mismo.)
- **Delta APK:** +3.343.380 bytes (+7,3 %), 62 → 76 ficheros, total sin comprimir 48.064.349 → 51.419.695.

## 3. Manifest / actividades / dex

| | v0.4 | 1.1 |
|---|---|---|
| Manifest: única diferencia | versionCode 4 / 0.4, label `Space Station Silicon Valley: Recompiled` | versionCode 13 / 1.1, label `SSSV arm64` |
| Actividades | MainActivity (launcher, exported, landscape), SettingsActivity, GameActivity (`:game`) | **idénticas, 3, sin cambios** |
| Permisos / features | MANAGE_EXTERNAL_STORAGE, VIBRATE; Vulkan requerido 0x00401000 | idénticos |
| classes.dex | 174.440 B, SHA `38461e5d…` | 202.032 B (+27.592), SHA `0d017371…` |
| Strings únicas dex | 2.383 | 2.758 (+375) |
| Clases nuevas | — | `MainActivity$RomHeader` (+ lambdas de splash/FPS/boot en GameActivity) |
| Clases perdidas | — | ninguna de la app (solo lambdas sintéticas renumeradas) |

## 4. Bibliotecas nativas

| | v0.4 | 1.1 |
|---|---|---|
| libSDL2.so | 1.408.760 B, SHA `105dff3c…` | 1.408.760 B, SHA `51aec2e0…` |
| libSssvRecomp.so | 15.877.192 B, SHA `9143d395…` | **19.608.280 B (+3.731.088, +23,5 %)**, SHA `ab91f524…` |
| NEEDED (ambos .so) | liblog, libandroid, libSDL2, libm, libdl, libc | idénticos |
| Símbolos exportados libSssvRecomp | 12.879 | **14.829 (+1.950)** |
| Símbolos solo en v0.4 | — | **0 (la 1.1 es superconjunto estricto: ningún símbolo USA eliminado)** |
| Símbolos solo en 1.1 | — | 1.950 = **1.929 con prefijo `eu_`** (incl. **1.043 `eu_func_*`**) + 21 no-EU (ver §5) |
| libSDL2 símbolos | 1.233 exportados | 1.233, **lista idéntica**; strings 7.948 en ambas, solo 2 cadenas basura difieren (byte 793, ruido de build-id/timestamp, sin efecto funcional) |
| Secciones libSssvRecomp | .text 0x861374, .rodata 0x38c074 | .text 0xB7B184 (+~3,27 MB), .rodata 0x3A79F4 |
| Strings totales .so | 90.181 | 136.034 (+45.853, casi todo EU) |

## 5. Cadenas clave (grep -a sobre libSssvRecomp.so y classes.dex)

| Cadena / símbolo | v0.4 | 1.1 | Lectura |
|---|---|---|---|
| `sssv.n64.us.1.0` | 1× | 2× | USA presente en ambas |
| `sssv.n64.eu.1.0` | 0 | 1× | EU añadida |
| `eu_func_80125950` (cadena) / `eu_func_0x80125950` (símbolo) | 0 | 1× | entrypoint EU presente |
| `sssv_safe_textures` | 0 | 2× (id de opción + log) | opción nueva, solo 1.1 |
| `Texturas seguras (Mali)` | 0 | 1× | etiqueta de la opción (menú nativo recompui, no en dex) |
| `get_safe_textures_enabled` (`_ZN4sssv25get_safe_textures_enabledEv`) | ausente | presente | getter nuevo |
| `RT64: tiles: %u validas, %u rawTMEM, %u tileCopy…` | 0 | 3× | **Fix A (re-evaluación rawTMEM) + diagnóstico de tiles, nuevo** |
| `RT64: texture cache MISS for tile hash 0x%016lx … drawing blank instead of cache index 0` | 0 | 1× | **Fix B probado en binario: en MISS dibuja en blanco en vez del índice 0 rancio** |
| `[SSSV][BOOT] auto-start…` | 0 | 5× | auto-start nuevo respecto a v0.4 |
| `sssv_android_start_directly` | ausente | presente | salto directo al juego |
| `sssv_android_write_boot_state` / `write_boot_error` | ausente | presentes | `boot_state.txt`, `last_boot_error.txt` |
| `sssv_android_active_game_id`, `has_presented`, `has_game_presented`, `present_fps` | ausentes | presentes | detección de primer present + FPS |
| `sssv_android_register_region`, `register_patches_eu`, `register_overlays_eu`, `eu_get_entrypoint_address` | ausentes | presentes | registro de región EU |
| `sssv_patches_bin_eu`, `sssv_patch_trophy_collision_guard_eu`, `eu_sssv_patch_pipeline_anchor` | ausentes | presentes | parches EU separados (USA: `sssv_patches_bin` sigue en ambas) |
| `recomp::start_game` (mangled `_ZN6recomp10start_gameE…`) | presente | presente | punto de arranque común, sin cambio de nombre |
| `send_dummy_workload` / `dummy_check_interrupts` | presente (3× `dummy`) | presente (3×) | workload dummy sin cambio |
| `set_app_version` + `Error interno de versión de la app. Reinstala el APK.` | ausente | presente | chequeo de versión nuevo |
| Dex: `ROM_USA`/`ROM_EU`, `ROM_FILE_US`/`ROM_FILE_EU`, `STORED_ROM_US`/`STORED_ROM_EU`, `active_region.txt`, `activeRegion`/`setActiveRegion`, `--region`, `.rom_validated`, `ROM_VERIFICADA` | ausentes | presentes | selección de región en Java |
| Dex: `maybeAutoStart`, `auto_start_failures`, `bootPrefs`/`sssv_boot`, `boot_ok.txt`, `last_boot_error.txt` | ausentes | presentes | auto-start + anti-bucle |
| Dex: `showSplash`/`hideSplash`/`showSplashError`, `splashStartedMs`, `Mostrar FPS en pantalla`, `android_show_fps`, `nativeGetFps`/`nativeHasPresented`/`nativeHasGamePresented` | ausentes | presentes | splash con estados + overlay FPS |
| Dex: `NTSC (USA, 60 Hz)… Recomendado.` / `PAL (Europa, 50 Hz)…` / `ROM encontrada: USA/Europa` / `ROM verificada` / `…se necesita la 1.0 USA o la 1.0 Europa` | solo `Elige tu ROM … (USA) para empezar.` | presentes | mensajes bilingües USA/EU |
| `[SSSV][MALI] fallback automatico ACTIVADO…`, `safe mode…`, `three-point texture filtering`, `framebuffer copies` | presentes | **idénticos** | fallback Mali de v0.4 conservado |
| NSVE / NSVP | 0 en .so | 0 en .so (están en **dex/Java**) | detección de región es Java: byte 0x3E + NSVE/NSVP + tamaño 8.388.608 (`MainActivity.java:413,425,674-688`); el hash fuerte lo hace el nativo (`check_hash`, presente en ambas) |

## 6. Assets / recursos (lo único que cambió fuera del código)

- **assets/*: hash idéntico en ambas** (fuentes, `Logo.svg`, `launcher_intro.glb`, `recomp.rcss`, iconos SVG… sin cambios).
- **res/logo.png:** 363.640 → 110.193 B, **mismo 900×900 RGBA** (imagen distinta o recomprimida; contenido visual no verificado en binario).
- **res/mipmap ic_launcher*:** todos más pequeños (p. ej. xxxhdpi foreground 120.775 → 47.671 B; xxxhdpi 33.188 → 22.544 B), mismas dimensiones (192×192 / 432×432).
- **14 drawables nuevos** `res/drawable/ic_sssv_{a,b,c_up,c_down,c_left,c_right,edit,l,menu,r,save,start,stick,z}.xml` (botones táctiles).
- **15 colores nuevos** `sssv_*` (púrpura/lavanda: fondo `#ff1b0e05`→`#ff1b0b33`, etc.), `resources.arsc` 3.092 → 4.848 B.
- **layout activity_main.xml:** título `Space Station Silicon Valley` 22sp → **`SSSV arm64` 26sp** +
  subtítulo `Space Station Silicon Valley: Recompiled` 14sp + pie **`Cristhian Tey`**;
  `drawable/logo` pasa de id 0x7f020003 a 0x7f020011 (reordenación de R, interna).
- **Default de Texturas seguras: `false`** (fuente `upstream/src/game/config.cpp:218-228`,
  `add_bool_option(…, false)`; `get_safe_textures_enabled()` devuelve `false` si no existe
  la opción). En 1.1 con el toggle apagado el comportamiento es el de v0.4.
- **Auto-start anti-bucle** (fuente `MainActivity.java:276-347`, corroborado por dex/.so):
  ≥2 fallos seguidos → no reintenta solo; 1 fallo → avisa y espera JUGAR; éxito
  (`boot_ok.txt` al quitar la splash o salida por pausa) resetea el contador. Sin
  ROM válida guardada, sin auto-start. El auto-start como tal es de 1.0/1.0.1, no de v0.4.

## 7. Clasificación A / B / C

### (A) Mejora segura
| Diferencia | Evidencia |
|---|---|
| Soporte EU aditivo | 1.929 símbolos `eu_*` nuevos, 0 símbolos perdidos; `sssv.n64.eu.1.0`, `eu_func_80125950`, `register_patches_eu`/`register_overlays_eu` |
| Boot/splash/errores + FPS | `boot_state.txt`/`last_boot_error.txt`/`boot_ok.txt`, `write_boot_state/error`, `nativeHasGamePresented`, overlay FPS — solo observabilidad, no tocan el render |
| Anti-bucle de auto-start | contador persistente `auto_start_failures`, parada a los 2 fallos (evita el bucle que v0.4/1.0 podían tener) |
| Texturas seguras OFF por defecto | `add_bool_option(…, false)`; `get_safe_textures_enabled()` → false sin opción; no cambia nada hasta activarla |
| Fix B (MISS → blanco) | cadena literal `…drawing blank instead of cache index 0`; sustituye textura incorrecta (índice 0) por blanco: es el fix, no una regresión |
| Fallback Mali v0.4 conservado | cadenas `[SSSV][MALI] fallback automatico…` / safe mode idénticas en ambas |

### (B) Puede romper lo que en v0.4 funcionaba — exige prueba en teléfono
| Diferencia | Evidencia / riesgo |
|---|---|
| **Recompilación completa de libSssvRecomp** | .text +~3,27 MB, todas las direcciones USA desplazadas; 0 símbolos perdidos prueba que no se borró código USA, **pero no prueba que el codegen USA sea idéntico**. Solo lo dirime probar USA en el teléfono. |
| **Fix A (rawTMEM) toca el camino de texturas compartido USA+EU** | Las 3 cadenas `RT64: tiles: … rawTMEM … tileCopy` son nuevas; el log prueba el diagnóstico, el cambio de clasificación de tiles afecta también a USA (puede cambiar texturas que en v0.4 se veían, bien o con rayas). Probar la escena de la captura 08:13 en USA. |
| **Auto-start salta el launcher** | `sssv_android_start_directly`, 5 cadenas `[SSSV][BOOT] auto-start…`; v0.4 siempre mostraba el launcher. Mitigado por validación de ROM + anti-bucle + splash de error, pero es un camino nuevo sin probar en teléfono. Si la ROM guardada está corrupta, el primer intento va directo a GameActivity. |
| **Detección/selección de región** | `active_region.txt` + inferencia por ROM guardada + `--region`; con ambas ROMs o un fichero mal nombrado podría arrancar la región equivocada. Mitigado por mensajes `ROM encontrada: USA/Europa` y `ROM verificada`. |
| **Chequeo de versión nuevo** | `set_app_version` + `Error interno de versión de la app. Reinstala el APK.` — si la versión embebida no coincide, bloquea el arranque donde v0.4 no comprobaba nada. |

### (C) Innecesaria / riesgo (cosmético o neutro)
| Diferencia | Evidencia |
|---|---|
| Rebranding `SSSV arm64` + tema púrpura + pie `Cristhian Tey` | label, título 26sp, 15 colores `sssv_*`, logo 363 kB→110 kB (mismo 900×900). No afecta al juego; el logo nuevo no está verificado visualmente. |
| 14 iconos `ic_sssv_*` | drawables de botones táctiles; aditivos, sin uso forzado nuevo en dex |
| libSDL2 reconstruida con bytes distintos | mismo tamaño, mismos 1.233 símbolos, mismas 7.948 strings (2 basura) — ruido de build, sin efecto funcional |
| Salto versionCode 4 → 13 | salta 5-12 (1.0=11, 1.0.1=12); irrelevante con el mismo firmante |

## 8. Veredicto y qué falta por probar (no demostrable en binario)

- **Binario: la 1.1 es un superconjunto estricto de la v0.4** (0 símbolos, 0 actividades,
  0 permisos y 0 assets perdidos; misma firma; mismos SDK). El riesgo no está en algo
  borrado, sino en lo recompilado y en los 3 caminos nuevos que tocan USA:
  arranque directo, clasificación de tiles (Fix A) y selección de región.
- **Probar en teléfono, en este orden:** (1) USA con la ROM que funcionaba en v0.4 —
  debe arrancar directo y verse igual; escena de la captura 08:13 (rayas);
  (2) EU 1.0 — arranque, `eu_func_80125950`, cambio USA↔EU sin reinstalar;
  (3) ROM corrupta — debe mostrar el error, no entrar en bucle (2 fallos → menú);
  (4) `Texturas seguras` ON — si las rayas desaparecen, el culpable era un lever
  forzado; si siguen, mirar el `game.log` (`RT64: tiles:` dirá rawTMEM/tileCopy).
- No verificado aquí: contenido visual del logo nuevo (mismo tamaño, distinto hash),
  ni comportamiento en ejecución (todo lo anterior es evidencia estática).
