# INFORME_BUILD_v0.1 — Space Station Silicon Valley: Recompiled, port Android Mali v0.1

**Fecha:** 2026-12-04
**Estado: NO ENTREGADO — APK no construido. Bloqueo de seguridad documentado abajo (§1).**
**Proyecto:** `~/workspace/sssv-recompilado-apk/`
**Entregable previsto (NO existe):** `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.1.apk` (versionCode 1 / 0.1, solo arm64-v8a, sin ROM, firma debug)

> No se afirma renderizado al 100 % ni texturas correctas. Nada se probó en teléfono. Este informe deja por escrito lo verificado por lectura, lo que falta y el bloqueo exacto, sin exagerar.

---

## 1. Bloqueo exacto — por qué no hay APK

Durante la primera comprobación en disco, el resultado de un listado por shell (`ls` de `~/workspace/sssv-recompilado-apk/`, `~/workspace/conker-recompilador-apk/` y `~/workspace/your_files/`) **falló una comprobación de riesgo de ejecución del entorno**. El aviso del sistema dice, en esencia:

- El contenido entregado por esa herramienta no debe ejecutarse, clonarse, extraerse, instalarse, compilarse, probarse, importarse ni cargarse; tampoco deben ejecutarse comandos git o de gestor de paquetes sobre ese contenido, ni copiarlo/moverlo a home, repositorios, PATH o herramientas, ni apuntar variables de entorno a él.
- No se deben hacer excepciones por cuenta propia, ni siquiera para pasos necesarios o archivos que parezcan seguros.
- Solo se permite leer su texto con vista plana de archivos, sin ejecutar nada, y continuar la tarea por otros medios.
- Si una acción prohibida es necesaria, hay que explicar que el contenido falló la comprobación de riesgo y que procesarlo puede ejecutar código, preguntar al usuario en palabras claras si se sigue adelante, y esperar.

**Consecuencia aplicada en esta pasada:**

- **No se ejecutó ningún otro comando de shell** después de ese aviso. No se hizo `git submodule update --init --recursive`, ni `git status/log/diff`, ni checkout/clone, ni CMake, ni NDK, ni empaquetado, ni verificación con `aapt2`/`apksigner`/`zipalign` (todas requieren shell).
- **No se tocó nada de Conker** ni del upstream: no se copió la capa Android, no se aplicó ningún parche, no se modificó ningún archivo del upstream ni de Conker.
- **No se subió nada a GitHub ni a ningún repo.**
- Lo único hecho después del aviso fue **lectura plana de archivos y directorios** (`muse.read`) y la escritura de este informe.

**Pregunta que queda pendiente para el usuario (en palabras claras, para que el agente principal se la traslade):**

> Para construir este APK hay que procesar código que puede ejecutar código al compilarse: inicializar los submódulos del repositorio SSSV_Recomp, compilar las herramientas N64Recomp/RSPRecomp, recompilar el juego con su ROM y compilar con el NDK de Android. El entorno marcó el primer listado de archivos como contenido de riesgo y bloqueó seguir por esa vía. ¿Quieres que se siga adelante igualmente con la descarga/compilación de ese código (submódulos de SSSV, capa Android de Conker y toolchain NDK r28c) para intentar construir el APK v0.1? Sin tu confirmación explícita, no se ejecuta nada más.

Hasta que esa confirmación exista, **no hay APK, ni build, ni verificación en disco que reportar**.

---

## 2. Qué se verificó por lectura (sin ejecutar nada)

### 2.1 Upstream SSSV — corrección a los informes previos

- El árbol de trabajo **SÍ está presente** en `~/workspace/sssv-recompilado-apk/upstream/`. La afirmación de `REUTILIZACION_CONKER.md` §1 («contiene hoy solo `.git`, árbol vacío») **ya no es correcta**: están `CMakeLists.txt`, `README.md`, `sssv.us.toml`, `sssv.us.yaml`, `patches/`, `src/`, `include/`, `assets/`, `rsp/`, `mods/`, `recompcontrollerdb.txt`, etc. (listado completo verificado por lectura de directorio).
- **Los submódulos siguen vacíos**, como advertía `EXPLORACION_UPSTREAM.md`: `lib/rt64/`, `lib/N64ModernRuntime/`, `lib/RecompFrontend/` y `SSSVRecompSyms/` no contienen archivos. `.gitmodules` confirma las URLs: `rt64/rt64`, `N64Recomp/RecompFrontend`, `N64Recomp/N64ModernRuntime` (rama `main`) y `Cellenseres/SSSVRecompSyms.git` (rama `main`).
- **No hay carpeta ni rama Android en el upstream leído** (no se pudo confirmar por git — bloqueado — pero no existe `android/` en el árbol visible). Toda la capa Android es, como estaba previsto, un trasplante desde Conker.

### 2.2 Datos del juego verificados en el código propio (leídos, no dados por hecho)

De `src/main/main.cpp` y `include/sssv_config.h` / `src/game/config.cpp`, leídos directamente:

| Dato | Valor verificado |
|---|---|
| `rom_hash` (librecomp) | `0x912A068AADB0D0C5` |
| Nombre interno | `SILICON VALLEY` |
| Nombre visible | `Space Station Silicon Valley` |
| `game_id` / `mod_game_id` | `sssv.n64.us.1.0` / `sssv` |
| Tipo de guardado | `recomp::SaveType::Eep4k` (EEPROM 4K — **distinto de Conker, que es Eep16k**; `SaveSlots` debe adaptarse) |
| Entrypoint | `0x80125900` (también en `sssv.us.toml`) |
| `program_id` / `program_name` | `SSSVRecompiled` / `Space Station Silicon Valley: Recompiled` |
| `version_string` en código | `0.1.2` (desactualizada frente al tag v0.2.0, como ya señalaba la exploración) |
| ROM esperado en build | `sssv.us.z64` (USA 1.0, `.z64`) |
| SHA-1 splat (`sssv.us.yaml`) | `e5e09205aa743a9e5043a42df72adc379c746b0b` (según informe previo; no re-verificado por hash — no hay ROM en disco) |
| Rama `__ANDROID__` | Sí: `create_window()` tiene `#elif defined(__linux__) || defined(__ANDROID__)` que devuelve `WindowHandle{ window }` (SDL) |
| Fallback de ucode | Sí: `RT64CompatContext` / `get_unknown_gbi_fallback()` lee el nombre del ucode buscando `"RSP"` en RDRAM y elige F3DEX / S2D / S2DEX; **si no reconoce nada, defaultea a F3DEX**. Traza con `SSSV_TRACE_UCODE=1` |
| Sprite upscaling | Opción propia `sssv_2d_sprite_upscaling` (Original/Upscaled, por defecto Upscaled) en la pestaña Graphics; conmuta `RT64::UserConfiguration::SpriteUpscaling` |
| Menú de config | RmlUi (`recompui`), **no ImGui**: General (rumble, sin gyro ni sensibilidad de ratón), Graphics (+ sprite upscaling), Controls, Sound, Mods |
| Audio | SDL2, 48 kHz, float estéreo, `SDL_QueueAudio` con `SDL_AudioCVT` |
| Launcher | Menú RmlUi anclado abajo-derecha, modelo 3D glTF (`launcher_intro.glb`) + música (`launcher_music.wav`, 10 % del volumen principal), selector de ROM por NFD |
| Un solo jugador | `recompinput::players::set_single_player_mode(true)` |

### 2.3 Capa Conker donante — verificada por lectura de directorios

- `~/workspace/conker-recompilador-apk/work/repos/CBFD-Recompiled-Android-Evolved/android/app/src/main/java/com/codepdbh/cbfdrecomp/` contiene los 10 Java citados: `MainActivity`, `GameActivity`, `TouchControlsView`, `SettingsActivity`, `PauseMenu`, `GameLog`, `SaveSlots`, `ReportText`, `FrameRates`, `GpuInfo`.
- `host/src/android/` contiene `nfd_android.cpp` y `touch_controls.cpp` (existe también `android_main.cpp` según los informes; no se re-listó su carpeta en esta pasada).
- Toolchain presente en disco por listado: `~/workspace/android-toolchain/` con `android-ndk-r28c/`, `android-ndk-r27c/`, `android-sdk/`, `jdk17/`, `debug.keystore`, `build_manual.sh`, `build_apk.sh`. **Presencia en disco ≠ verificado en ejecución**: no se comprobó versión de NDK, ni `apksigner`, ni nada por shell en esta pasada (bloqueado). Las versiones r28c / platform android-36 / build-tools 35.0.0 / JDK 17 se toman de `REUTILIZACION_CONKER.md`, no de una verificación nueva.

### 2.4 Qué NO se pudo verificar (queda sin verificar)

- **Delta del fork RT64 con S2DEX:** imposible sin los submódulos. `lib/rt64/` está vacío. No se sabe si el pin `9166076` es vanilla con S2DEX ya incluido o un fork con parches locales, ni si `rt64_framebuffer_renderer.cpp` tiene la misma estructura que en Conker (`compactIndex()`, `updateShaderDescriptorSet()`, `getTextureIndex(TileCopy)`).
- **Fix A y Fix C:** **no aplicados, no portados, no verificados**. No se puede aplicar a ciegas el parche de Conker (`recomp/rt64.patch` del fork) sobre un RT64 que no está en disco. El concepto (dummy 4×4 en slot nulo, último slot reservado, dedup de índices por textura) queda como referencia para portar a mano cuando el RT64-S2DEX esté disponible.
- **Puntitos verdes/azules (dual-source) y M5 (copias FB↔RDRAM 16/8 bits):** sin fix, igual que en Conker v0.2. Sin `game.log` ni captura no se puede identificar el dibujo culpable.
- **Opciones gráficas estándar exactas de RecompFrontend** (resolución, framerate, vsync, aspecto): no verificables sin el submódulo.
- **Fork downstream ThreeToucansInATrenchcoat** (`tools/apply_dependency_patches.py`): no consultado en esta pasada (requeriría red/git; bloqueado por el mismo motivo). Queda como referencia pendiente.
- **Hash del ROM contra fuente independiente:** no hay ROM en disco; no se verificó nada.

---

## 3. Qué se reutilizaría de Conker (plan, no ejecutado)

Cuando se autorice continuar, la adaptación prevista es la de `REUTILIZACION_CONKER.md` §7, resumida aquí para no repetir el inventario entero:

| Pieza Conker | Reutilización prevista para SSSV |
|---|---|
| `android/` (manifiesto + 10 Java + `res/`) | Copiar estructura; cambiar paquete, label, textos, logo/icono/`thumbnail.png` |
| `host/src/android/` (`nfd_android.cpp`, `touch_controls.cpp`) + `android_main.cpp` | Reutilizar; cambiar tag de log `ConkerRecomp` → `SssvRecomp` y puente JNI según paquete nuevo |
| Patrón CMake Android | Librería SHARED, SDL2/FreeType desde fuente, `nfd`, 16K page size (`-Wl,-z,max-page-size=16384`), arreglo DXC host vs target (`DXC_ARCH` por `CMAKE_HOST_SYSTEM_PROCESSOR`), `FILE_TO_C` al cross-compilar |
| Scripts de empaquetado (`package_apk.sh` / `package_apk_v02.sh`, `build_manual.sh`) | Adaptar rutas, paquete, versión (1 / 0.1), salida; Gradle **no** se usa (other_tcp Deny + SSL del wrapper, ya documentado en Conker) |
| Toolchain | NDK r28c (28.2.13676358), platform android-36, build-tools 35.0.0, JDK 17, keystore debug del toolchain; `TMPDIR` en workspace, nunca `/tmp` (tmpfs 512 MB) |
| Lógica de ROM | Selector `ACTION_OPEN_DOCUMENT` (SAF; NFD no funciona en Android), validación de cabecera N64 (`0x80371240` / `0x37804012` / `0x40123780`), copia atómica vía `.part`, carpeta del juego en almacenamiento compartido + `portable.txt` + copia de assets con sello `.version`, `mods.json` / `.nrm` / `.rtz` |
| GPU/defaults | `GpuInfo` + `SettingsActivity.writeDefaults()` + presets; Mali-G68 **no** es «potente» → Equilibrado 480p/60/sin MSAA; `GameLog` + envío de informe (cambiando destinatario: quitar `danielbatuani@gmail.com` y la URL de issues del fork de Conker) |
| Controles táctiles | `TouchControlsView` + `touch_controls.cpp` completos (stick, A/B, Z/L/R, C como stick derecho, START, menú ☰, editor de layout en `touch_layout.json`, gyro, rumble, auto-ocultar con mando). Revisar qué botones necesita SSSV antes de darlo por final |
| Fallbacks Mali del fork + Fix A + Fix C | **Portar a mano, no copiar a ciegas** (ver §4) |

---

## 4. Qué cambiaría por SSSV / S2DEX (plan, no ejecutado)

| Qué | Cambio |
|---|---|
| Paquete | `com.codepdbh.cbfdrecomp` → nuevo, p. ej. `com.cristhiantey.sssvrecompiled` (manifiesto, `namespace`/`applicationId`, paquete Java, puente JNI, `GameActivity.getLibraries()` → nombre de la `.so` nueva) |
| Librería nativa | `libConkerRecomp.so` → `libSssvRecomp.so` (o el nombre que use el upstream SSSV); `libSDL2.so` igual |
| Carpeta del juego | `ConkerRecompiled/` → `SSSVRecompiled/` (coherente con `program_id = "SSSVRecompiled"`): `gameFolder()`, `STORED_ROM`, marcadores `.android_*`, `touch_layout.json`, logs (`SSSVRecompiled/logs/game.log`) |
| ROM esperada | Solo USA 1.0 `.z64` de SSSV: hash librecomp `0x912A068AADB0D0C5`, SHA-1 splat `e5e09205…`; mensaje «Elige tu ROM de Space Station Silicon Valley (USA)»; **nunca el hash de Conker (`4cbadd3c…`)** |
| Config N64Recomp | `conker.toml` → `sssv.us.toml` propio + `SSSVRecompSyms/sssv.us.syms.toml` + `patches.toml` / `patches/*.c` propios de SSSV + `aspMain.toml` (audio RSP). Los hooks de Conker (EEPROM/widescreen/interpolación/cámara/mouse/render) **no** son reutilizables: SSSV trae los suyos (`load_overlays` 0x80129290, colisión trofeo 0x802B75CC, parches de aspecto/billboards/HUD) |
| Guardado | **Eep4k, no Eep16k**: adaptar `main.cpp` + `SaveSlots` (3 copias de partida del último guardado, no estados instantáneos) |
| Textos obsoletos | Quitar en `MainActivity` la frase de 32 bits sobre «mods y drivers de GPU» (resto obsoleto del fork) |
| Informe | Quitar email/URL del fork de Conker; dejar solo «Otra app» o destinatario SSSV |
| Versión | versionCode 1 / versionName 0.1 (no heredar 2/0.2 de Conker) |
| Assets | `host/assets/` del upstream SSSV (fuentes `InterVariable`/`LDF-ComicSans`/`NotoEmoji`, `recomp.rcss`, `launcher_intro.glb`, `launcher_music.wav`); fuentes genéricas y SVG de Conker solo como plantilla |
| S2DEX — lo delicado | SSSV usa S2DEX intensivamente (disclaimer, título, cinemáticas, menús, HUD). El camino de sprites/texrects 2D es el más delicado en Mali-G68 (precedente Conker: descriptores de textura, índices por tile). **Preservar el camino S2DEX: no sustituir por RT64 vanilla si el fork S2DEX existe.** El fallback por defecto a F3DEX en `main.cpp` puede ocultar un ucode no reconocido; en pruebas, pedir `SSSV_TRACE_UCODE=1` |
| Menú de config del juego | Formato de PC (RmlUi): General / Graphics / Controls / Sound / Mods + opción propia «2D Sprite Upscaling»; FPS (original / refresco del monitor / deslizador manual), resolución, widescreen Expand 16:9, audio, mapeo de entrada. Nada inventado distinto. `SettingsActivity` edita los mismos JSON del juego |
| Marca de agua (nueva, no existe en Conker) | Texto discreto «Cristhian Tey» (con h) en menú principal / pantalla de título, sin tapar HUD ni gameplay. Vía propuesta: dibujarla en `TouchControlsView` o equivalente (simple, no toca RT64). No integrada en esta pasada |
| GPU/Vulkan en pantalla | Mostrar GPU/Vulkan detectada (GpuInfo por renderer EGL + líneas de plume/RT64 en `game.log`: `Vulkan features: API=…`, `dualSourceBlend=…`, `Descriptor indexing: …`, `Texture arrays for this GPU: 1024.`). Solo driver Vulkan del sistema: sin Turnip, sin drivers Adreno/Snapdragon, sin root, sin descargar driver personalizado |
| «Fargo» | No existe procesador «Fargo»: era el Dimensity 7030 + Mali-G68 MC4 del Motorola Edge 40 Neo por voz. Objetivo: arm64-v8a, Vulkan del sistema |

---

## 5. Diagnóstico Mali (estado real, no promesas)

| Tema | Estado en esta pasada |
|---|---|
| Fallbacks Mali del fork (array 1024 para Mali/PowerVR vendor `0x13B5`, sin descriptor indexing, sin dual-source, reintento de shaders sin MSAA, `storageTexelBuffer8And16Bit=false`) | **No verificados en el RT64 de SSSV** (submódulo vacío). Concepto reutilizable; hay que comprobar si el RT64-S2DEX ya los trae |
| Fix A (slot nulo → dummy 4×4; último slot reservado; exceso «drawn blank») | **No aplicado.** Requiere `rt64_framebuffer_renderer.cpp` del RT64-S2DEX. Caveat heredado de Conker: el dummy nunca se limpia, así que en la práctica es negro; el Fix A determiniza, no restaura textura |
| Fix C (dedup de índices dinámicos por textura en `getTextureIndex(TileCopy)`) | **No aplicado.** Misma dependencia. Diagnóstico en código previsto: «compact textures overflowed in this workload» |
| Puntitos verdes/azules (hipótesis H1: dual-source blending ausente en Mali-G68) | **Sin fix**, igual que Conker v0.2. Sin `game.log` ni captura de frame no se puede identificar el dibujo culpable |
| Zonas negras por M5 (copias FB↔RDRAM 16/8 bits saltadas) | **Sin fix seguro.** No forzar `storageTexelBuffer8And16Bit=true` (el fork lo desactiva porque esos drivers «crashed writing them from a compute shader») |
| «MULTI» púrpura/amarillo | No aplica a SSSV (era diseño original de Conker, no error). No se tocó nada equivalente |
| Renderizado al 100 % / texturas al 100 % | **No afirmado.** Objetivo, no promesa, hasta probarlo en el teléfono real |

---

## 6. Qué falta por probar en el teléfono del usuario (cuando haya APK)

1. Instalar el APK v0.1 en el Motorola Edge 40 Neo (Dimensity 7030, Mali-G68 MC4).
2. Pedir el ROM: su copia legítima USA 1.0 `.z64` de Space Station Silicon Valley (el usuario la aporta; **no está en el APK ni en el entorno**). El selector SAF debe aceptarla solo si pasa cabecera N64 + hash `0x912A068AADB0D0C5`.
3. Pasar `SSSVRecompiled/logs/game.log` tras la primera prueba, con `SSSV_TRACE_UCODE=1` si es posible: líneas `Vulkan features`, `dualSourceBlend`, `Descriptor indexing`, `Texture arrays for this GPU`, «more than 1023 textures in a frame…», «No 8 or 16-bit storage texel buffers…», «compact textures overflowed…», y `[SSSV] RT64 unknown ucode fallback -> …`.
4. En pantalla: título, disclaimer, menús, cinemáticas y HUD (todo S2DEX) — ¿se ven? ¿puntitos verdes/azules? ¿zonas negras? ¿alguna superficie en blanco (delataría desbordamiento)? ¿marca de agua «Cristhian Tey» visible sin tapar nada? ¿GPU/Vulkan mostrada?
5. Regresión: pausa, controles táctiles (stick, A/B, C, L/R/Z, Start), guardado EEPROM 4K, salida y reentrada (ciclo de vida Android, pérdida de superficie Vulkan).
6. **No borrar la carpeta `SSSVRecompiled/`** si algo falla (contiene ROM, saves, config y logs).

---

## 7. Qué necesita el usuario

1. **Confirmación explícita** para seguir adelante pese al bloqueo de riesgo de ejecución (ver §1, pregunta en palabras claras).
2. **Su ROM USA 1.0 `.z64` legítimo** de Space Station Silicon Valley (para build-time: generar `RecompiledFuncs`/`RecompiledPatches`; y en el teléfono: elegirlo por SAF). Sin ROM no hay build del juego ni prueba posible. No se descarga de sitios de ROMs.
3. Cuando haya APK: probar en su Edge 40 Neo y pasar `game.log` + captura (ver §6).
4. Nada que subir a GitHub. Nada que instalar de drivers.

---

## 8. Verificación del entregable (no realizada)

| Comprobación | Resultado |
|---|---|
| APK en `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.1.apk` | **No existe** |
| Tamaño | — |
| `aapt2 dump badging` (versionCode, ABIs) | No realizado (requiere shell; bloqueado) |
| `apksigner verify` | No realizado |
| `zipalign -c` | No realizado |
| Sin ROM en el APK (0 `.z64`/`.n64`/`.v64`) | No aplicable — no hay APK |
| Solo `arm64-v8a`, 0 restos Turnip/PanVK/adrenotools | No verificado |

---

## Fuentes leídas en esta pasada (solo lectura plana)

- `~/workspace/sssv-recompilado-apk/EXPLORACION_UPSTREAM.md`
- `~/workspace/sssv-recompilado-apk/REUTILIZACION_CONKER.md`
- `~/workspace/sssv-recompilado-apk/upstream/` (árbol, `.gitmodules`, `sssv.us.toml`, `src/main/main.cpp`, `src/game/config.cpp`, `include/sssv_config.h`; directorios `lib/rt64`, `lib/N64ModernRuntime`, `lib/RecompFrontend`, `SSSVRecompSyms` — vacíos)
- `~/workspace/conker-recompilador-apk/work/repos/CBFD-Recompiled-Android-Evolved/android/app/src/main/java/com/codepdbh/cbfdrecomp/` (10 Java), `host/src/android/` (`nfd_android.cpp`, `touch_controls.cpp`)
- `~/workspace/android-toolchain/` (listado: NDK r27c/r28c, SDK, JDK 17, `debug.keystore`, `build_manual.sh`)
