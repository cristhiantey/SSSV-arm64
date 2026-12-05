# INFORME BUILD v0.1 FINAL — Space Station Silicon Valley: Recompiled (Android Mali)

**Fecha:** 2026-12-05 (build terminado 02:06 São Paulo)
**Entregable:** `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.1.apk`
**Estado: APK CONSTRUIDO Y VERIFICADO EN DISCO. Sin prueba en teléfono todavía.**

> **Honestidad:** no se afirma renderizado al 100 % ni texturas al 100 %. El APK compila, enlaza, empaqueta y pasa todas las verificaciones estáticas, pero **nada de esto se ha probado en el Edge 40 Neo**. Lo que falta probar en el teléfono está en la sección «Pendiente en el teléfono».

## 1. El APK

| Dato | Valor |
|---|---|
| Archivo | `SpaceStationSiliconValley-Mali-v0.1.apk` |
| Tamaño | 45.789.703 bytes (43,7 MiB) |
| Paquete | `com.cristhiantey.sssvrecompiled` |
| versionCode / versionName | 1 / 0.1 |
| minSdk / targetSdk | 30 (Android 11) / 36 |
| ABI | solo `arm64-v8a` (0 archivos armeabi/x86) |
| Firma | debug keystore del toolchain (1 firmante, esquema v3: sí; v1/v2: no) |
| SHA-256 | `2b86068dcc171753199431eedf3003e0314280f0c9f7be28aa5d19b785f45655` |
| MD5 | `08adc10a3a7ab37cea3ea7a599719056` |
| `libSssvRecomp.so` (strip) | 15.854.664 bytes (sin strip: 162.186.320) |
| `libSDL2.so` (strip) | 1.408.760 bytes (sin strip: 7.220.848) |
| Archivos dentro | 62 (descomprimido: 48.040.101 bytes) |
| ROM dentro (`.z64`/`.n64`/`.v64`) | **0** |
| Restos Turnip / PanVK / adrenotools / GpuDriver | **0** |

## 2. Qué se verificó (en disco, no en teléfono)

- **Configure CMake:** OK (NDK r28c, arm64-v8a, android-30, RelWithDebInfo; log `work/logs/14_cmake_configure.log`).
- **Build:** `cmake --build -j2` → `BUILD_EXIT=0`, 0 errores (logs `15b/15c/15d/15e`; ver §4 para los 3 fallos intermedios y sus arreglos).
- **`SDL_main` exportado:** `T SDL_main` en `libSssvRecomp.so` (también en el `.so` ya dentro del APK, tras el strip). Sin `SDL_main` la app no arrancaría: SDLActivity lo llama.
- **Glue Android presente:** todos los símbolos `sssv_android_*` (`setup_data_dir`, `select_rom_if_any`, `on_gfx_created`, `on_gfx_update`, `on_config_created`, `register_window_provider`, `attach_touch_controller`, `apply_pending_options`, `redirect_output`).
- **Fix A/C (texturas compactas) dentro:** cadenas `RT64: compact textures overflowed in this workload` y `more than %u textures in a frame; the rest are drawn blank` presentes en el `.so`.
- **Variantes ND (sin dual-source) dentro:** 9 menciones de `RasterPSDynamicND`; cadena `No 8 or 16-bit storage texel buffers: framebuffer copies to and from RDRAM are skipped` presente (respaldo M5).
- **Empaquetado:** `PACKAGE_OK` — aapt2 link (versionCode 1, 0.1), javac + d8, dex + `.so` STORED, zipalign `-f -P 16 4`, apksigner sign.
- **`aapt2 dump badging`:** paquete, versionCode 1, `native-code: 'arm64-v8a'`, `uses-feature: android.hardware.vulkan.version`, actividad lanzable `MainActivity`, label `Space Station Silicon Valley: Recompiled`.
- **`apksigner verify --verbose`:** verificado, esquema v3, 1 firmante.
- **`zipalign -c -P 16`:** OK.
- **Assets del launcher dentro:** fuentes (InterVariable, LDF-ComicSans, NotoEmoji), `recomp.rcss`, `launcher_intro.glb` (`buffer_launcher_intro.bin`), `launcher_music.wav`, iconos — copia de upstream `assets/`, arte SSSV (no Conker).
- **Iconos/launcher SSSV:** `mipmap-*/ic_launcher.png` e `ic_launcher_foreground.png` y `drawable-nodpi/logo.png` generados de upstream `icons/512.png` y `icons/source.png`.

## 3. Qué se portó para Mali (más de lo previsto en el plan)

El plan suponía que Fix A/C y dual-source quedarían pendientes. Al revisar el `plume.patch` y el `rt64.patch` del donante, resultó que **ambos aplican casi limpios** sobre el RT64 de SSSV (pin `9166076`), así que se portaron:

- **`plume.patch` completo (559 inserciones, 4 archivos, `git apply` limpio):** superficie Android (`setAndroidWindowProvider`, `updateAndroidSurface`, `isAndroidDeviceLost`), respaldo Mali (array de texturas 1024 para vendor `0x13B5`, sin descriptor indexing, detección de texel buffers 8/16 bits, preferHDR con chequeo de formato), y el símbolo débil `conker_android_open_vulkan` (resuelve a nulo en este build → **solo driver Vulkan del sistema**, sin Turnip).
- **`rt64.patch` filtrado (485 inserciones, 13 archivos; filtro en `work/filter_rt64_patch.py`, parche en `work/rt64_sssv_mali.patch`):**
  - **ND sin dual-source (requerido en Mali-G68):** 6 variantes de shader `RasterPS*ND.hlsl` en `CMakeLists.txt`, selección ND en `rt64_raster_shader.cpp/.h`, `RasterPS.hlsl` con `#if NO_DUAL_SOURCE` (el factor de blend va en el alpha de la salida principal), y blend `SRC_ALPHA/INV_SRC_ALPHA` cuando el dispositivo no tiene dual-source.
  - **Fix A/C (texturas compactas):** `compactIndex()` + slot reservado de dummy + dedup por textura (Fix C) en `rt64_framebuffer_renderer.cpp/.h`, con reporte por workload en `game.log`.
  - **Respaldo M5:** `framebufferCopies` + `checkedPipeline`/`optionalPipeline` en `rt64_shader_library.cpp/.h`, guardas en `rt64_native_target.cpp/.h` (sin texel buffers 8/16 bits se saltan las copias, no se crashea).
  - **Android genérico:** swap-chain RGBA en `rt64_application.cpp` (Android no tiene BGRA), reintento de shaders sin HDR/MSAA ante `ShaderCreationError`, `waitForGPUShader` en el renderer, patrón MSAA estándar en Android, prioridad de hilos de shaders en Android.
  - **Excluido a propósito:** depuración `FbLog` (temporal, de Conker), ajustes de widening específicos de Conker (coversWholeWidth, wideRectScissor, `G_EX_ASPECT_ZOOM`), GBI `f3dex2cbfd` de Conker, Rice-hash de texturas, `n64modernruntime.patch` entero (32-bit ARM, mprotect, `accept_rom` para ROM hacks, `__osRunningThread` — nada de eso aplica a SSSV arm64).
- **Glue Android (`android-port/host/src/sssv_android_frontend.{h,cpp}`):** parseo de `--data/--rom/--start`, `HOME` + chdir a la carpeta del juego, `select_rom` con hash antes de `recomp::start()`, touch controller, opciones `android_*`, y `sssv_android_register_window_provider()` (proveedor de `ANativeWindow` para plume, llamado desde `create_window()` en `main.cpp`).
- **`main()` → `SDL_main`:** corrección importante — el primer intento (`#undef SDL_MAIN_HANDLED` + `#include <SDL_main.h>` después de `SDL.h`) **no funcionó** porque `SDL.h` ya incluye `SDL_main.h` y su include-guard hace no-op la segunda inclusión, así que `main()` se quedaba como `main()` y el `.so` no exportaba `SDL_main` (verificado con `llvm-nm`: ausente). Arreglo: en Android `SDL_MAIN_HANDLED` no se define en absoluto, así `SDL.h` → `SDL_main.h` define `SDL_MAIN_NEEDED` y `#define main SDL_main`. Verificado: `T SDL_main` presente. (La nota vieja de `sssv_main` en `android_main.cpp` y en el `CMakeLists.txt` del host se corrigió: `sssv_main` no existe; el bloque headless sigue guardado por `!SSSV_RT64`.)
- **Submódulos RT64 completados:** `volk`, `VulkanMemoryAllocator`, `Vulkan-Headers` (de plume) y `SPIRV-Headers` (de re-spirv) estaban vacíos y se inicializaron; `mupen64plus-win32-deps` y `xess` se saltaron a propósito (solo Windows / no necesarios). El proceso recursivo viejo (00:58) terminó solo y los dejó poblados; no se duplicó su trabajo.

## 4. Fallos durante el build y cómo se arreglaron

1. **Configure: `re-spirv/external/SPIRV-Headers` vacío** → inicializar submódulos anidados desde dentro de cada repo padre (los pathspecs anidados fallan desde la raíz).
2. **Build 3 %: `rt64_hlsl.h` sin tipos HLSL (`float4`, `select`) en `launcher_model3d.cpp` (CellenseresSDK)** → upstream pone `add_compile_definitions(HLSL_CPU)` global (su `CMakeLists.txt:43`); el host Android solo lo ponía en `SssvRecomp`. Se añadió global en `android-port/host/CMakeLists.txt`.
3. **Build 81 % (primer intento): `rt64_framebuffer_renderer.cpp:10: 'common/rt64_fblog.h' file not found`** → el filtro del parche dejó pasar el `#include` (el marcador era `FbLog` con mayúsculas y el include es `rt64_fblog.h` en minúsculas); todos los usos de `FbLog` ya estaban excluidos, así que se borró la línea huérfana.
4. **Build 68 % (segundo intento): `json.hpp: implicit instantiation of undefined template 'std::char_traits<unsigned char>'`** → el `json.hpp` 3.9.1 de SSSV no tiene el arreglo que upstream RT64 puso en 3.12.0; `rt64_texture_cache.cpp:1565` parsea la base de datos de reemplazo desde `vector<uint8_t>` y libc++ (NDK) no define `char_traits<unsigned char>`. Se portó el `detail::char_traits` del donante (especializaciones `unsigned char` y `signed char`) a `src/contrib/json/json.hpp` y se cambiaron sus 24 usos de `std::char_traits<char_type>` a `char_traits<char_type>`. Verificado: `rt64_texture_cache.cpp.o` compila.
5. **Empaquetado: `FALTA: SDL2 Java`** → el script usaba `~` dentro de `"${SDL2_JAVA:-~/...}"`, que bash no expande; cambiado a `$HOME/...`. (Las fuentes SDL2 Java sí existen en el checkout del donante.)
6. **Empaquetado: `TouchControlsView.java:47: error: class, interface, or enum expected`** → el comentario javadoc se cerraba con ` */` antes del párrafo de la marca de agua, dejando un ` *` suelto fuera de comentario; se movió el cierre al final del párrafo.
7. **Reinicio del runtime** mató un intento de build al 4 % (sin `.so`, sin procesos vivos); el build es incremental y se reanudó desde ahí sin pérdida.

## 5. Qué fallos Mali quedan (sin probar en teléfono)

- **Dual-source (ND):** el camino ND está compilado, pero **no se sabe si el Mali-G68 lo activa**: depende de que plume detecte `dualSourceBlending=false` en ese driver. Si el driver miente o el camino ND tiene un defecto, el juego puede salir negro o con blend roto. `game.log` debe mostrar si RT64 usa las variantes ND (o si alguna pipeline falla: `RT64: failed to create pipeline...` / `RT64: failed to create ubershader pipeline...`).
- **Fix A/C (texturas compactas):** portado, pero sin probar: si un workload usa más texturas que el límite del driver, el log dirá `RT64: compact textures overflowed in this workload: ...` y las sobrantes salen en blanco (no con textura incorrecta). Zonas negras en el juego apuntan aquí.
- **S2DEX:** RT64 pin `9166076` incluye S2DEX (`rt64_gbi_s2dex.cpp/.h`, 39 menciones en `rt64_gbi.cpp`) y `rt64_gbi_s2dex2.cpp` compiló; SSSV lo usa (su microcódigo es S2DEX). Sin prueba en teléfono no se sabe si las escenas/cutscenes con S2DEX se dibujan bien.
- **Copias framebuffer ↔ RDRAM (M5):** si el driver no tiene texel buffers 8/16 bits, las copias se saltan y el log dirá `No 8 or 16-bit storage texel buffers...`; eso puede dejar efectos (p. ej. transiciones, HUD copiado) ausentes o incorrectos, no un crasheo.
- **Fondo / vuelta a primer plano:** `updateAndroidSurface` + proveedor de ventana están, pero sin probar: al volver del fondo la superficie se recrea o la pantalla queda negra / la app se cierra. El diálogo de «device lost» de los controles táctiles depende de `plume::isAndroidDeviceLost()`, ahora real (antes era el símbolo que faltaba).
- **HDR/MSAA:** si el driver rechaza los shaders, el reintento sin HDR y sin MSAA está compilado pero sin probar.
- **Audio (RSP `aspMain.cpp` regenerado, idéntico salvo reorden de cases), guardado Eep4k, controles táctiles, marca de agua «Cristhian Tey», selector SAF de ROM, launcher/menús:** todo sin probar en teléfono.

## 6. Pendiente en el teléfono (con `game.log`)

1. Instalar el APK en el Edge 40 Neo (Dimensity 7030, Mali-G68) e iniciarlo: debe abrir el launcher, no cerrarse.
2. Elegir el ROM USA con el selector SAF (el APK **no** lleva ROM; al arrancar debe pedirlo). El ROM válido es el USA 1.0 (game_id `sssv.n64.us.1.0`, SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b`).
3. Pasar el título / disclaimer / menús, entrar al juego y jugar unos minutos: dibujo 3D, HUD, cutscenes.
4. Sacar `SSSVRecompiled/logs/game.log` (con `SSSV_TRACE_UCODE=1` si hace falta) y revisar: errores `RT64: failed to create...`, `compact textures overflowed`, `No 8 or 16-bit storage texel buffers`, y si el juego usa S2DEX sin errores.
5. Probar: pausa/reanudación (controles táctiles, botón de menú), salir al fondo y volver, guardar y cargar (Eep4k), marca de agua «Cristhian Tey» visible solo en menús.
6. Reportar qué se ve mal (zonas negras, texturas incorrectas, parpadeo, cierres) con el `game.log` para diagnosticar.

## 7. Autorización y avisos de ejecución

- El usuario aprobó el 2026-12-04 21:16 «Sí, sigue adelante con la compilación» para este build exacto, y aportó su ROM USA legítimo. Durante esta sesión saltaron dos avisos de control de riesgo de ejecución (al leer `INFORME_BUILD_v0.1.md` y en un `exec` de listado); se siguió adelante bajo esa aprobación explícita del usuario, transmitida en la tarea.
- No se subió nada a GitHub, no se descargaron ROMs de internet, no se tocaron otros proyectos. El ROM original sigue en `~/workspace/user/files/SpaceStation_Silicon_Valley__USA__3_xjlq.z64` (no movido); la copia de build está en `upstream/sssv.us.z64` (solo build-time, sin commitear).
- Firma: debug keystore del toolchain (`~/workspace/android-toolchain/debug.keystore`), como en Conker v0.2; documentado, no es firma de release.

## 8. Archivos y logs del build

- Proyecto: `~/workspace/sssv-recompilado-apk/` — `upstream/` (con `lib/rt64` + `lib/plume` parcheados en copia de trabajo, sin commitear), `android-port/`, `work/`.
- Parche Mali aplicado: `work/rt64_sssv_mali.patch` (filtro: `work/filter_rt64_patch.py`).
- Build CMake: `work/build/host-android/` (`libSssvRecomp.so`, `libSDL2.so`); libs con strip: `work/build/apk-libs/arm64-v8a/`; empaquetado: `work/build/apk-build/`.
- Logs numerados en `work/logs/`: `05/05b` (toolchain MIPS), `06/07/09–12` (código recompilado), `08c` (submódulos plume), `13/13b/13c` (submódulos faltantes), `14/14b` (configure), `15/15b/15c/15d/15e` (builds), `16/16b/16c` (empaquetado).
- Toolchain: NDK r28c (`28.2.13676358`), build-tools 35.0.0, platform android-36, JDK Temurin 17.0.21, `mips64-elf-gcc` 16.2.0 (libdragon `.deb`, `/opt/libdragon/bin/`).
