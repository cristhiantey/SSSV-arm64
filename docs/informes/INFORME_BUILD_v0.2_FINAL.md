# INFORME BUILD v0.2 FINAL — Space Station Silicon Valley: Recompiled (Android, Mali)

**Fecha:** 2026-12-05 (madrugada, São Paulo) · **APK:** `SpaceStationSiliconValley-Mali-v0.2.apk`
**Paquete:** `com.cristhiantey.sssvrecompiled` · **versionCode 2 / versionName 0.2** · **Teléfono objetivo:** Motorola Edge 40 Neo (Dimensity 7030, Mali-G68 MC4, Vulkan del sistema, sin Turnip, sin root)
**ROM del usuario:** USA 1.0 (`SpaceStation_Silicon_Valley__USA__3_xjlq.z64`, SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b`) — **no va dentro del APK**.

---

## 1. Causa más probable de la pantalla negra (medida, no supuesta)

La v0.1 dejaba la pantalla en negro al entrar al juego (menú sí se veía, app viva, sin crash). La investigación de esta v0.2 encontró que **el ROM USA 1.0 no contiene ningún ucode S2DEX**:

- Búsqueda en todo el ROM (8 MB): solo tres cadenas `"RSP "`: `0x37100` y `0x380C0` = `"RSP SW Version: 2.0H, 02-12-97"` (ucode **S2D 2.0H**) y `0x390C0` = `"RSP Gfx ucode F3DEX 1.23"` (**F3DEX 1.23**). Cero apariciones de `"S2DEX"`.
- Escaneo XXH3 de todo el ROM (pasos 8 y 1) contra **todos** los segmentos de la base de datos GBI de RT64: **cero coincidencias** para F3DEX 1.23 (texto 0x1430 / `0xAC03DE5B7B1E710F`, datos 0x800 / `0x3828B4F75B0A0E6A`), S2D (texto 0xEA0 / `0x76CC0F7EDCB9D6AD`, datos 0xFC0 / `0xDC8A6B7535C3EC67`) y S2DEX 1.03–1.07.
- Consecuencia: `GBIManager::getGBIForUCode` devuelve `nullptr` para **cada** tarea gráfica del juego (tanto S2D como F3DEX). El mecanismo de identificación por nombre era el único que quedaba, y estaba roto de dos formas:
  1. El fallback de `main.cpp` solo rellenaba `gbiCache[Unknown]`, que **nunca se consume** en el camino de hash no coincidente: `loadUCodeGBI` dejaba `hleGBI` con el valor viejo del task anterior (o null en el primer task → SIGSEGV en `processDisplayLists`; el `assert` es no-op en RelWithDebInfo + `-DNDEBUG`).
  2. El nombre S2D `"RSP SW Version: 2.0H, 02-12-97"` no contiene `"S2D"`, `"S2DEX"` ni `"F3DEX"`, así que el fallback devolvía None y el código caía por defecto a F3DEX, interpretando mal las display lists S2D.

**Causa secundaria (H2):** en `rt64_framebuffer_renderer.cpp` el parche v0.1 añadió un `break` al encontrar una pipeline nula/inválida que **abortaba el frame entero**. Si el driver Mali-G68 rechaza una sola pipeline (p. ej. por dual-source), todo el frame se pierde aunque el resto de draws fuera válido.

> ⚠️ **Desviación del encargo original (documentada a propósito):** el encargo pedía default **S2DEX** para SSSV. El ROM prueba que el ucode 2D del juego es **S2D 2.0H** y que **no existe S2DEX** en él; además el mapa S2DEX de RT64 no es un superconjunto del mapa S2D (asignaciones de opcode distintas: S2D usa `F3D_G_SPRITE2D_BASE`, S2DEX usa `S2DEX_G_OBJ_*`/`S2DEX_G_BG_*`), así que parsear listas S2D como S2DEX las malinterpretaría. **El default es ahora S2D, no S2DEX.** Es un cambio de una línea si el coordinador decide otra cosa.

---

## 2. Fixes aplicados (archivo / función)

Parche guardado en `work/rt64_sssv_mali_v02.patch` (14 archivos, 928 líneas, verificado con `patch -p1 --dry-run` sobre la copia base v0.1 — aplica limpio). Baselines en `work/tmp/baseline_v01/`.

### H1 — Identificación de ucode

| Archivo | Cambio |
|---|---|
| `lib/rt64/src/hle/rt64_interpreter.cpp` — `loadUCodeGBI` | Si `getGBIForUCode` devuelve `nullptr`: log `RT64: no GBI match for ucode text … (probe text[S2D 0xEA0]=… text[F3DEX 0x1430]=… data[S2D 0xFC0]=… data[F3DEX 0x800]=…)` con los hashes XXH3 medidos en RDRAM, y **fallback real a `gbiCache[Unknown]`** (poblado como S2D + RDP si estaba vacío, con `state->rsp->setGBI`). |
| `lib/rt64/src/hle/rt64_interpreter.cpp` — `processDisplayLists` | Guardia de null en `hleGBI`: log y retorno en vez de desreferenciar. |
| `src/main/main.cpp` — `read_ucode_name` / `get_unknown_gbi_fallback` | Ventana de lectura 0x800 → 0x17E0; F3DEX primero, luego S2DEX (antes que S2D porque `"S2DEX"` contiene `"S2D"`), luego S2D por `"S2D"`, `"2.0H"` o `"SW Version"`; **default None → S2D** (con comentario citando la evidencia del ROM). No se añadieron hashes inventados a la DB: los límites texto/datos del ROM no se pudieron determinar con certeza, y un hash sin verificar no sirve. La línea *probe* del log da los hashes reales medidos en ejecución para añadirlos después. |

### H2 — Pipelines inválidas en Mali-G68 (Fix D + ND)

| Archivo | Cambio |
|---|---|
| `lib/rt64/src/render/rt64_framebuffer_renderer.cpp` — `submitRasterScene` | **Fix D: `break` → `continue`** (saltar solo ese draw, no todo el frame). Contadores por escena (draws totales, draws saltados, hash del primer shader saltado) + log rate-limited `RT64: scene: %u draw calls, %u skipped (no valid pipeline), first skipped shader hash 0x…`. |
| `lib/rt64/src/render/rt64_raster_shader.h` / `.cpp` | Nuevos helpers `useDualSourceBlending(device)` y `maliSafeModeEnabled()` (leen `SSSV_MALI_SAFE_MODE` en vivo + override `SSSV_FORCE_NO_DUAL_SOURCE=1` para pruebas). Centralizan la decisión dual-source: antes estaba en 3 sitios con el flag del driver. |
| `lib/rt64/src/render/rt64_raster_shader_cache.cpp` — `setup` / `CompilationThread::loop` | `optimizerCacheSPIRV.initialize(...)` usa el helper + log `RT64: dual-source blending OFF (ND variants) (driver reports %u, safe mode %s)`; log de shader fallido con hash de descripción, tipo de ciclo y flags (`RT64: raster shader failed for desc hash 0x…`). |
| `lib/rt64/src/contrib/plume/plume_vulkan.cpp` | Si el driver reporta `dualSrcBlend` pero `maxFragmentDualSrcAttachments == 0`, se fuerza `capabilities.dualSourceBlending = false` con log. El flag del driver ya no se confía solo. |

### F3 — Sprite upscaling por defecto

| Archivo | Cambio |
|---|---|
| `src/game/config.cpp` — `get_2d_sprite_upscaling_enabled` | Default **Original en Android** (Upscaled fuera de Android); devuelve false si el modo seguro está activo o si la opción falta/no se lee en Android. |

### Instrumentación en game.log (obligatoria)

| Archivo | Línea de log |
|---|---|
| `rt64_interpreter.cpp` | `RT64: no GBI match for ucode text 0x… data 0x…, using Unknown fallback (probe …)` |
| `main.cpp` | `[SSSV] RT64 unknown ucode fallback -> S2D (default)` / `-> %s for "%s"` |
| `rt64_state.cpp` — `updateScreen` | `RT64: present VI fb=0x… visible=%u size=%ux%u siz=%u early=%u` (primeros 5, cambios de VI, latido cada 600) |
| `rt64_present_queue.cpp` — `threadPresent` | `RT64: VI present with empty color target (fb=0x…)` (rate-limited) |
| `rt64_framebuffer_renderer.cpp` | `RT64: scene: %u draw calls, %u skipped (no valid pipeline), first skipped shader hash 0x…` |
| `rt64_raster_shader_cache.cpp` | `RT64: raster shader failed for desc hash 0x… (cycle %u, zCmp %u, zUpd %u, smooth %u)` |
| `rt64_native_target.cpp` — `copyFromRAM` / `copyToNative` | `RT64: skipped FB copy from RAM / to RAM siz=%u fmt=%u %ux%u (no 8/16-bit texel buffers or copies disabled)` |
| `rt64_application.cpp` / `plume_vulkan.cpp` | `RT64: safe mode: MSAA/HDR forced off at startup` · `Driver reports dual-source blending but maxFragmentDualSrcAttachments is 0: using ND variants` · `Requested surface format %d not supported, falling back to first available surface format %d` |

### Nuevas opciones manuales de renderizado (ajustes)

En `src/game/config.cpp` + `include/sssv_config.h` + `src/main/main.cpp` (`apply_mali_render_options`, aplicado en el constructor de `RT64CompatContext` y en `update_config`):

| Opción nueva (español) | Default seguro (Mali-G68) | Cómo se conecta de verdad |
|---|---|---|
| **Modo seguro Mali** (bool) | **Activado** en Android | Env `SSSV_MALI_SAFE_MODE=1` antes de crear el contexto; en `rt64_application.cpp` fuerza MSAA None + HDR Standard al arrancar; en el shader cache fuerza variantes ND; en `config.cpp` fuerza sprite upscaling Original. La parte ND (dual-source) exige **reinicio** de la app; MSAA se aplica en vivo, HDR completo tras reinicio (así lo dice su descripción en pantalla). |
| **Filtrado de texturas** (Suave / Nítido / Escalado de píxeles) | **Escalado de píxeles** (= comportamiento actual, `AntiAliasedPixelScaling`) | `app->userConfig.filtering`; leído en cada present por `PresentQueue::threadPresent` y usado por `VIRenderer::render` — **en vivo, sin reinicio**. |
| **Copias de framebuffer** (Automático / Desactivadas) | **Automático** | `app->shaderLibrary->framebufferCopies` (antes nunca se asignaba en ningún sitio); `NativeTarget::copyFromRAM`/`copyToNative` lo consultan en cada llamada — **en vivo**. Desactivarlas quita efectos/transiciones/HUD copiado pero evita el camino de copias si falla. |
| **VSync** (bool) | **Activado** | `app->swapChain->setVsyncEnabled(...)` (plume: IMMEDIATE si el driver lo soporta y VSync off, si no FIFO garantizado; el swapchain se recrea en el siguiente present si hace falta) — **en vivo**. |

**Opciones pedidas que YA existían (no duplicadas):**

| Opción pedida | Estado previo | Ajuste v0.2 |
|---|---|---|
| Resolución de render | Existía (Original / Original 2x / Auto + Downsampling) | Sin cambio. En este teléfono el preset «Equilibrado» da escala 2 (480p 2x). |
| MSAA sí/no | Existía (None / 2X / 4X, default MSAA2X) | **Default None en Android** (`ui_config_tab_graphics.cpp`, `#if defined(__ANDROID__)`); el modo seguro lo fuerza a None. |
| Upscaling de sprites S2DEX | Existía (2D Sprite Upscaling) | **Default Original en Android** (F3); modo seguro lo fuerza a Original. |
| HDR sí/no | Existía (High Precision Framebuffer: Auto / On / Off, default Off) | Modo seguro lo fuerza a Standard/Off al arrancar. |
| Límite de FPS | Existía (Framerate: Original / Display / Manual + valor manual 20–240) | Sin cambio. |

**Ninguna opción de la lista se dejó solo como UI:** las cuatro nuevas están conectadas al renderizador como se detalla arriba; lo que no se pudo conectar en este ciclo no se puso en el build (ver §5).

---

## 3. Adaptación a Android / Vulkan (auditoría del camino de render)

Se auditó el camino Android en `plume_vulkan.cpp` (creación de dispositivo, capacidades, swapchain) y `rt64_application.cpp` / `rt64_render_target.cpp`. **Asunciones de PC encontradas y cómo se adaptaron:**

| Asunción de PC encontrada | Adaptación v0.2 |
|---|---|
| `capabilities.dualSourceBlending` se copiaba **directo del feature `dualSrcBlend` del driver**, sin comprobar el límite | Forzado a `false` si `maxFragmentDualSrcAttachments == 0` (`plume_vulkan.cpp`); además el modo seguro fuerza ND aunque el driver reporte true (3 sitios centralizados en el helper `useDualSourceBlending`). |
| **Swapchain sin fallback de formato:** si el formato pedido no estaba entre los de la superficie, el constructor hacía `return` temprano y no había swapchain (pantalla negra / no arranca) | Fallback al **primer formato de superficie disponible** con warning en log (`plume_vulkan.cpp`); el render de VI/UI es agnóstico al formato. Solo si no hay ningún formato se falla como antes. |
| MSAA 2X por defecto (default de PC) | Default **None en Android**; el modo seguro lo fuerza a None al arrancar (`rt64_application.cpp`). |
| HDR «Auto» podía activarse por `preferHDR` | El modo seguro fuerza `InternalColorFormat::Standard` al arrancar; además `Application::setup` ya reintentaba los shaders sin HDR/MSAA si fallaba la creación (ese retry sigue como segunda red). |
| VSync siempre FIFO, sin forma de cambiarlo desde la app | Nueva opción **VSync** conectada a `VulkanSwapChain::setVsyncEnabled` (antes sin ningún llamador fuera de plume). |
| Sprite upscaling «Upscaled» por defecto (default de PC) | Default **Original en Android**. |
| `framebufferCopies` siempre true y sin opción | Nueva opción **Copias de framebuffer**; con ella el usuario puede desactivar el camino de copias si el driver no soporta texel buffers 8/16-bit. |

**Lo que NO era asunción de PC (verificado, sin cambio):**
- Creación de dispositivo: las features se consultan con `vkGetPhysicalDeviceFeatures2` y se habilita **exactamente el conjunto soportado**; la única extensión requerida es `VK_KHR_SWAPCHAIN`, el resto solo si está soportada (descriptor indexing, scalar block layout, robustness, buffer device address, sampler mirror clamp, etc.). El workaround de prioridad global de cola es solo Adreno (vendor `0x5143`) — Mali no afectado.
- Swapchain: image count limitado a `[minImageCount, maxImageCount]`; composite alpha prefiere opaco; modos de presentación enumerados (IMMEDIATE/MAILBOX registrados); extent 0 protegido en `resize()` (devuelve false, sin recrear swapchain).
- Formato de color: RGBA8 (`R8G8B8A8_UNORM`) forzado en Android; HDR R16G16B16A16 solo si el driver lo soporta (colour-attachment + blend + sampled + filter-linear + storage) y hay >512 MB de heap.
- Formato de profundidad: `D32_FLOAT` hardcodeado (`rt64_render_target.cpp`) — **no necesita fallback**: es formato obligatorio por la especificación Vulkan.
- `storageTexelBuffer8And16Bit` se comprueba por formato (R8/R16_UINT) y se fuerza false sin descriptor indexing.
- Los caminos D3D12/Metal están guardados por compilación fuera de Android; no quedan en el build.

**Límites que el driver Mali-G68 debe reportar (para contrastar con game.log en el teléfono):** `maxFragmentDualSrcAttachments`, descriptor indexing, texel buffers 8/16-bit, tamaños de textura/framebuffer. Si el driver reporta `dualSrcBlend=true` con `maxFragmentDualSrcAttachments=0`, el log dirá `Driver reports dual-source blending but maxFragmentDualSrcAttachments is 0: using ND variants`.

---

## 4. Resultado del build

- **Comando:** `cmake --build work/build/host-android -j2` (incremental, NDK r28c, `TMPDIR` en disco — nunca `/tmp`, 512 MB tmpfs), logs `work/logs/17_cmake_build_v02.log` (primer intento) y `17b_cmake_build_v02.log` (definitivo).
- **Primer intento:** `BUILD_EXIT=2` — un solo error: `use of undeclared identifier 'GBI_RDP'` en `rt64_interpreter.cpp:75`. Arreglo: añadir `#include "gbi/rt64_gbi_rdp.h"`. **Reintento: `BUILD_EXIT=0`, 0 errores** (21 warnings preexistentes del upstream, ninguno en el código nuevo). `[100%] Built target SssvRecomp`.
- **Strip:** NDK `llvm-strip` → `work/build/apk-libs/arm64-v8a/`: `libSssvRecomp.so` 15.866.984 bytes (v0.1: 15.854.664), `libSDL2.so` 1.408.760 (igual que v0.1).
- **Empaquetado:** `android-port/build/package_apk_sssv_v02.sh` (copia de v01 con version-code 2 / 0.2) → `PACKAGE_OK`, log `work/logs/18_package_apk_v02.log`.

### Verificación del APK

| Comprobación | Resultado |
|---|---|
| Archivo | `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.2.apk` |
| Tamaño | **45.801.991 bytes** (v0.1: 45.789.703) |
| SHA-256 | `6a65d533881d464ad780a3af57cc503359aa09108df83486a881a5b55a109121` |
| `aapt2 dump badging` | `package: name='com.cristhiantey.sssvrecompiled' versionCode='2' versionName='0.2'` · `minSdkVersion:'30'` · `targetSdkVersion:'36'` · `native-code: 'arm64-v8a'` · launchable `com.cristhiantey.sssvrecompiled.MainActivity` |
| `apksigner verify --verbose` | **Verified using v3 scheme: true**, 1 signer (debug) |
| `zipalign -c -P 16 4` | **OK** |
| Librerías | Solo `lib/arm64-v8a/libSDL2.so` + `lib/arm64-v8a/libSssvRecomp.so` (2 archivos, nada de armeabi/x86) · `SDL_main` presente |
| ROM dentro del APK | **0** (sin `.z64`/`.n64`/`.v64`) |
| Turnip / PanVK | **0 restos** |
| Marca de agua | `"Cristhian Tey"` presente en `classes.dex` |
| Cadenas nuevas en `libSssvRecomp.so` | Verificadas: `RT64: no GBI match for ucode text … (probe …)`, `[SSSV] RT64 unknown ucode fallback -> S2D`, `RT64: dual-source blending OFF (ND variants)`, `RT64: present VI fb=…`, `RT64: VI present with empty color target`, `RT64: scene: … skipped (no valid pipeline)`, `RT64: raster shader failed for desc hash …`, `RT64: skipped FB copy …`, `Modo seguro Mali`, `Filtrado de texturas`, `Copias de framebuffer`, `SSSV_MALI_SAFE_MODE` |
| No tocado (como se pidió) | Menú RmlUi, controles táctiles, selector ROM por SAF, marca de agua, paquete. Sin dummy magenta en el build de producción. Mapeo de START sin cambios (ver §6). |

---

## 5. Pendiente / no incluido en este ciclo

- **Hashes del ucode en la DB de RT64:** no se añadieron. Los límites texto/datos medidos del ROM no son concluyentes (texto y datos no están adyacentes; los dos blobs S2D no pueden ser ambos pares texto+datos a 0xFC0 de distancia) y un hash adivinado no serviría. La línea *probe* de game.log da los hashes reales medidos en ejecución; con ese log se añaden en v0.3 si hace falta.
- **Reconstrucción del shader cache en caliente** al cambiar el modo seguro sin reiniciar: demasiado invasiva para este ciclo. La parte ND exige reinicio de la app (documentado en la descripción de la opción en pantalla); el resto del modo seguro (MSAA en vivo, HDR al arrancar) sí aplica.
- **Límite de FPS, resolución y HDR como opciones «nuevas»:** ya existían; no se duplicaron.

---

## 6. Qué debe probar el usuario en el teléfono

1. **Instalar v0.2 encima de v0.1** (misma firma debug, mismo paquete) y abrir con el ROM USA 1.0 ya seleccionado.
2. **Entrar al juego con A o tocando «Start Game».** Nota: en el launcher, START es `APPLY_MENU` y no tiene efecto — el juego se inicia con A o tocando «Start Game». No se cambió el comportamiento upstream; si confunde, es un tema de documentación, no un bug de esta v0.2.
3. **Mirar si se ve el juego** (título, intro, gameplay). Si se ve, probar las opciones nuevas en Ajustes → Gráficos: apagar/encender **Modo seguro Mali** (reiniciar la app para que el ND aplique), cambiar **Filtrado de texturas**, **Copias de framebuffer** y **VSync**, y comprobar que cada cambio se nota.
4. **Pasar `SSSVRecompiled/logs/game.log`** (está en el almacenamiento del teléfono, junto al ROM seleccionado). Es imprescindible: sin ese log no se puede confirmar la causa.

### Qué buscar en `game.log`

| Línea | Qué significa |
|---|---|
| `[SSSV] RT64 unknown ucode fallback -> S2D (default)` o `-> S2D for "RSP SW Version: 2.0H, 02-12-97"` | El fallback H1 funcionó: el juego se identifica como S2D. Si dice `-> F3DEX`, el nombre no se reconoció. |
| `RT64: no GBI match for ucode text 0x… data 0x…, using Unknown fallback (probe text[S2D 0xEA0]=0x… text[F3DEX 0x1430]=0x… data[S2D 0xFC0]=0x… data[F3DEX 0x800]=0x…)` | Confirma que ningún hash coincide (esperado) y da los hashes reales para la DB. |
| `RT64: dual-source blending OFF (ND variants) (driver reports 1, safe mode on)` | Modo seguro activo, variantes ND en uso. Si dice `ON`, el modo seguro está apagado. |
| `RT64: present VI fb=0x… visible=1 size=… siz=…` | El hilo del juego está vivo y mandando VIs. Si no hay ninguna línea `present VI`, el juego no llega a presentar. |
| `RT64: VI present with empty color target (fb=0x…)` | **La pantalla negra es VI vacía**: el framebuffer del VI no tiene contenido. Si aparece, esa es la pista principal para v0.3. |
| `RT64: scene: N draw calls, M skipped (no valid pipeline), first skipped shader hash 0x…` | Si `M == N` (todos saltados), el driver rechaza todas las pipelines; si `M` es pequeño, Fix D está salvando el frame. |
| `RT64: raster shader failed for desc hash 0x… (cycle %u, …)` | Qué shaders rechaza el driver, uno por uno. |
| `RT64: skipped FB copy from RAM / to RAM siz=… fmt=…` y `No 8 or 16-bit storage texel buffers: framebuffer copies to and from RDRAM are skipped` | El driver no soporta texel buffers 8/16-bit; probar con **Copias de framebuffer → Desactivadas**. |
| `RT64: safe mode: MSAA forced off at startup` / `RT64: safe mode: HDR forced off at startup` | Modo seguro aplicado al arrancar. |
| `Driver reports dual-source blending but maxFragmentDualSrcAttachments is 0: using ND variants` | El driver mentía sobre dual-source; ya corregido por el límite. |
| `Requested surface format %d not supported, falling back to first available surface format %d` | El formato RGBA8 pedido no lo ofrecía la superficie; se usó el primero disponible. |

### Honestidad

**No se afirma render al 100%.** El build compila, empaqueta y verifica correctamente en disco, y los fixes atacan las dos causas medidas (ucode sin identificar + frame abortado por pipeline inválida), pero solo la prueba en el Edge 40 Neo del usuario —con su `game.log`— puede confirmar que el juego se dibuja completo. Si sigue en negro, el log dirá exactamente en qué punto se queda (VI vacía, draws saltados, shaders fallidos o copias saltadas) y la v0.3 irá directa a ese punto.

---

## 7. Archivos

- APK: `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.2.apk`
- Informe: `~/workspace/sssv-recompilado-apk/INFORME_BUILD_v0.2_FINAL.md` (este archivo)
- Parche: `~/workspace/sssv-recompilado-apk/work/rt64_sssv_mali_v02.patch`
- Logs: `~/workspace/sssv-recompilado-apk/work/logs/17_cmake_build_v02.log`, `17b_cmake_build_v02.log`, `18_package_apk_v02.log`
- Script de empaquetado: `~/workspace/sssv-recompilado-apk/android-port/build/package_apk_sssv_v02.sh`
- Baselines v0.1 (para regenerar el parche): `~/workspace/sssv-recompilado-apk/work/tmp/baseline_v01/`
