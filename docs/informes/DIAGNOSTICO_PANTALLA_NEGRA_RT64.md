# DIAGNÓSTICO — Pantalla negra tras START en SSSV Android v0.1 (RT64/Mali-G68)

**Fecha:** 2026-12-05
**APK:** `SpaceStationSiliconValley-Mali-v0.1.apk` (`com.cristhiantey.sssvrecompiled`, versionCode 1)
**Teléfono:** Motorola Edge 40 Neo, Dimensity 7030, Mali-G68 MC4, solo Vulkan del sistema
**Síntoma (usuario, 2026-12-04 23:13):** la app abre, el menú SÍ se ve (RmlUi, controles táctiles perfectos); al pulsar START la pantalla se queda en NEGRO, sin imagen del juego. App viva (no se cierra). **No hay `game.log` del usuario en el entorno** — todo lo de abajo es diagnóstico por código; la confirmación exige el log (§6–§7).

**Alcance:** solo diagnóstico. No se escribió código ni se recompiló nada.

---

## 1. Veredicto en una frase

El negro **no** es un fallo del swapchain ni de la superficie: el menú prueba que Vulkan, swapchain y present funcionan. El negro es lo que `PresentQueue::threadPresent` presenta **por diseño** cuando llega un evento de pantalla (VI) sin textura de color válida: limpia la imagen del swapchain a negro (`clearColor()`) y solo dibuja si `renderParams.texture != nullptr`. Es decir, **el juego (hilo CPU) está enviando actualizaciones de VI, pero el framebuffer que el VI apunta está vacío**: ningún draw del primer display list llegó a un render target, o ningún VI llegó nunca y la última imagen presentada ya era una limpieza en negro. Las dos causas más probables son (H1) el microcódigo S2DEX de SSSV mal identificado —el fallback de `main.cpp` no cubre el camino de hash sin coincidencia— y (H2) todas las pipelines del raster/ubershader inválidas en el driver Mali, con cada draw saltado en silencio.

## 2. Por qué el menú sí se ve y el juego no

| Capa | Menú (launcher) | Juego tras START |
|---|---|---|
| Ventana / Vulkan / swapchain | SDL + `SDL_WINDOW_VULKAN`, mismo `ANativeWindow` | Los mismos; nada se recrea al pulsar START |
| Presentación | `PresentQueue::threadPresent` + `draw_hook` de RmlUi | La misma `threadPresent`, pero `draw_hook` ya no dibuja nada (ningún contexto visible) |
| Shaders que se usan | `InterfaceVS/PS.hlsl` de RmlUi (plume, 2 shaders simples, sin dual-source, sin descriptor arrays) | `RasterVS/PS` + ubershader + `videoInterface*` + compute de copias FB (toda la maquinaria RT64) |
| Display lists / ucode | Ninguna | F3DEX/S2DEX del juego, `TextureCache`, `FramebufferRenderer`, `NativeTarget` |

Evidencia en código:

- El menú se dibuja por hook dentro del present: `lib/RecompFrontend/recompui/src/base/ui_state.cpp:649` (`draw_hook`, solo dibuja `if (recompui::is_any_context_shown())`) y `:903` (`RT64::SetRenderHooks`), invocado desde `lib/rt64/src/hle/rt64_present_queue.cpp:351` (`GetRenderHookDraw()`).
- `threadPresent` (`rt64_present_queue.cpp:95–390`): siempre hace `commandList->setFramebuffer(swapChainFramebuffer); commandList->clearColor();` y solo ejecuta `viRenderer->render(renderParams)` si `renderParams.texture != nullptr` (líneas ~330–360). `renderParams.texture` solo se asigna si `colorTarget != nullptr`, y `colorTarget` es nulo cuando el VI no es visible, cuando no se encuentra framebuffer en la dirección del VI **y** el camino scratch no produce textura, o cuando el framebuffer del VI está vacío (`colorTarget->isEmpty()` → `colorTarget = nullptr`, líneas ~200–215).
- Conclusión estructural: **negro persistente = presents que llegan con VI vacío o sin textura**. Si el hilo del juego estuviera muerto y no llegara ningún `ScreenUpdateAction`, la pantalla se congelaría en el último fotograma del menú, no se pondría negra — salvo que tras ocultar el launcher ya pasara un present con `draw_hook` vacío (limpieza a negro). Ese matiz es lo que separa H1/H2 (juego vivo, draws vacíos) de H3 (juego muerto).

## 3. Hipótesis ordenadas por probabilidad

### H1 — El ucode S2DEX de SSSV no se identifica: los display lists no producen ningún draw (PROBABILIDAD: ALTA)

**Qué dice el código.** SSSV necesita S2DEX: todo el pin RT64 `9166076` es el «fork S2DEX» de Cellenseres (5 commits, `rt64_gbi_s2d.cpp` nuevo, `rt64_gbi_s2dex.cpp` reescrito). La identificación del ucode es por hash XXH3 en `GBIManager::getGBIForUCode` (`lib/rt64/src/gbi/rt64_gbi.cpp:397–520`). Las entradas S2DEX 1.03/1.05/1.06/1.07 están marcadas «Needs confirmation» y **nadie ha verificado que el hash del ROM USA 1.0 coincida con alguna**. Hay tres desenlaces posibles, dos de ellos negros:

1. **Hash sin coincidencia en texto o en datos** → `getGBIForUCode` escribe `Unable to find a matching GBI in the current database. This game is not supported in HLE.` en stderr y **devuelve `nullptr`** (`rt64_gbi.cpp:439–445`). `Interpreter::loadUCodeGBI` (`hle/rt64_interpreter.cpp:28–48`) solo asigna `hleGBI` si el retorno no es nulo; en la primera tarea gráfica `hleGBI` sigue en `nullptr`. `processDisplayLists` (`rt64_interpreter.cpp:157`) hace `assert(hleGBI != nullptr)` — **no-op en este build** (RelWithDebInfo define `-DNDEBUG`; verificado en `work/build/host-android/CMakeCache.txt`: `CMAKE_ASM_FLAGS_RELWITHDEBINFO=-O2 -g -DNDEBUG`) — y luego desreferencia `hleGBI->map[opCode]` (línea 179) → **SIGSEGV en el hilo del juego → el proceso muere**. Eso se vería como *la app se cierra*, no como negro persistente; por eso este sub-caso es menos compatible con el síntoma, pero es un crash latente real que v0.2 debe cerrar (ver §4.1). Además `install_crash_handler()` (`android-port/host/src/android_main.cpp`) lo dejaría registrado en `game.log` si ocurriera.
2. **Hash coincide con una entrada cuya instancia es `GBIUCode::Unknown`** (p. ej. `F3DTEXA_1_23`, `F3D_NON_SDK_UNKNOWN_D`, `rt64_gbi.cpp:54,83`) → `getGBIForUCode` devuelve el `gbiCache[Unknown]` **con solo las funciones RDP** (`GBI_RDP::setup`, `rt64_gbi.cpp:460–466`); el `switch` cae en `default: assert(false)` (también no-op). Todos los opcodes gráficos dan `func == nullptr` → se loguea `DL Parser ran into an unknown opCode (GBI %u)` y **no se dibuja nada, sin crash**. Este sub-caso sí produce negro persistente con app viva.
3. **El fallback de `main.cpp` elige F3DEX cuando el juego usa S2DEX.** `RT64CompatContext::send_dl` (`upstream/src/main/main.cpp:582–586`) llama a `maybe_apply_unknown_ucode_fallback` antes de cada display list. Ese fallback rellena `gbiCache[Unknown]` con F3DEX/S2DEX según el **nombre** leído de RDRAM — y solo funciona cuando el caso (2) ocurre, porque es la única vía por la que `gbiCache[Unknown]` se consume. El nombre se lee en `read_ucode_name` (`main.cpp:446–484`): busca la cadena `"RSP"` solo en los **primeros 0x800 bytes** del segmento de datos. Si el nombre no aparece ahí (o no hay «RSP» legible), el fallback es `UnknownGBIFallback::None` → **defaultea a F3DEX** (`main.cpp:647–650`, comentario «default Unknown ucode path to F3DEX for SSSV»). Si el ucode real es S2DEX, sus comandos (`G_OBJ_RECTANGLE`, `G_BG_1CYC`, `G_OBJ_SPRITE`, …) se interpretan con el mapa F3DEX: opcodes que chocan con funciones F3DEX equivocadas o nulas → draws incorrectos o ausentes. Las primeras pantallas de SSSV (fondo/disclaimer/título) son 2D por S2DEX; si todo el primer display list es S2DEX mal interpretado, el framebuffer del VI queda vacío → negro total.

**Por qué el menú sí se ve:** el menú no ejecuta ningún display list del juego; la identificación de ucode solo ocurre tras START, en el primer `send_dl`.

**Fix concreto propuesto.**
- a) En `lib/rt64/src/hle/rt64_interpreter.cpp`, `Interpreter::loadUCodeGBI`: cuando `getGBIForUCode` devuelve `nullptr`, no dejar `hleGBI` en nulo — usar el GBI de fallback que `main.cpp` ya pobló (`gbiManager.gbiCache[uint32_t(GBIUCode::Unknown)]`) y loguear `RT64: no GBI match for ucode text 0x%X data 0x%X, using Unknown fallback`. Esto convierte el crash latente del sub-caso (1) en el comportamiento degradado del sub-caso (2) y hace que el fallback de `main.cpp` cubra **todos** los caminos, no solo el de coincidencia-con-Unknown.
- b) En `upstream/src/main/main.cpp`, `get_unknown_gbi_fallback` / `read_ucode_name`: ampliar la ventana de búsqueda del nombre de 0x800 a todo el segmento de datos (0x17E0 para S2DEX) y, si el nombre sigue vacío, **no defaultear a ciegas a F3DEX**: loguear `read_name=""` (ya existe el log `[SSSV][UCODE][TASK_FALLBACK]` con `SSSV_TRACE_UCODE=1`) y probar S2DEX primero cuando el juego es SSSV (el juego es conocido: solo hay un ucode gráfico en SSSV; el default correcto para este juego es S2DEX, no F3DEX). Alternativa más robusta: añadir el hash real del ucode del ROM USA 1.0 a la base de datos (`rt64_gbi.cpp`, tabla `GBISegment`) una vez medido en el teléfono con `SSSV_TRACE_UCODE=1` — es el fix definitivo.
- c) Confirmar en runtime con el log (§7): las líneas `[SSSV] RT64 unknown ucode fallback -> ...`, `Unable to find a matching GBI`, `Detected name in data: ...` y `DL Parser ran into an unknown opCode` discriminan los tres sub-casos sin ambigüedad.

### H2 — Todas las pipelines del raster/ubershader son inválidas en Mali-G68: cada draw se salta en silencio (PROBABILIDAD: ALTA)

**Qué dice el código.** El camino de dibujo del juego (`lib/rt64/src/render/rt64_framebuffer_renderer.cpp:1700–1780`, con el parche Mali) es:

```cpp
RasterShader *gpuShader = waitForGPUShader(desc, 2000ms);   // Android
uberPipeline = rasterShaderUber->getPipeline(...);
uberValid = uberPipeline && uberPipeline->isValid();
if ((gpuShader == nullptr) && !uberValid && !p.ubershadersOnly)
    gpuShader = waitForGPUShader(desc, 15000ms);
if (gpuShader && gpuShader->pipeline && gpuShader->pipeline->isValid())
    triangles.pipeline = gpuShader->pipeline.get();
else
    triangles.pipeline = uberValid ? uberPipeline : nullptr;
```

Y al dibujar (`rt64_framebuffer_renderer.cpp:668–676`, añadido por el parche):

```cpp
if ((triangles.pipeline == nullptr) || !triangles.pipeline->isValid()) {
    break;   // salta SOLO este draw (es el break del case Triangles)
}
```

Si **todas** las pipelines son inválidas, **todos** los draws se saltan sin crash y sin más síntoma que los logs. Puntos débiles concretos en Mali-G68:

1. **Dual-source.** `RasterShader::createPipeline` (`rt64_raster_shader.cpp:323–360`) usa `SRC1_ALPHA/INV_SRC1_ALPHA` si `capabilities.dualSourceBlending` es true, y el shader `RasterPS.hlsl` emite la segunda salida `[[vk::index(1)]]`. `capabilities.dualSourceBlending` viene de `deviceFeatures.features.dualSrcBlend` (`lib/rt64/src/contrib/plume/plume_vulkan.cpp:4561`). El camino ND (sin dual-source) solo se activa si el driver reporta `dualSrcBlend=false`. Evidencia externa (FauxVkDB, driver Mali-G68): el driver stock reporta `dualSrcBlend: unsupported` y `maxFragmentDualSrcAttachments: 0`; drivers más nuevos lo reportan como «untested» con 8 attachments. **Si el driver del Edge 40 Neo reporta `dualSrcBlend=true` pero luego `vkCreateGraphicsPipelines` rechaza las pipelines dual-source** (p. ej. combinadas con el formato HDR `R16G16B16A16` del render target, o con MSAA), no hay ningún reintento: el ubershader y los shaders por draw fallan igual, y el juego sale negro. El parche ND no protege contra «el driver miente». El log `Vulkan features: ... dualSourceBlend=%u.` (plume, solo Android) dice qué camino se eligió; `RT64: failed to create ubershader pipeline %u ...` dice si el ubershader falló.
2. **El ubershader se crea en hilos en el setup y `getPipeline()` no espera.** `RasterShaderUber::threadCreatePipelines` (`rt64_raster_shader.cpp:600–630`) crea las 8 pipelines en hilos; `getPipeline()` devuelve el puntero tal cual (puede ser nulo mientras se crean). El parche ya mitiga esto con `waitForGPUShader(..., 15000ms)` cuando el uber no es válido, pero si la creación **falla** (no solo tarda), el log es la única señal. Nótese además que el reintento de shaders del setup (`rt64_application.cpp:355–380`, añadido por el parche) solo cubre la **ShaderLibrary** (lanza `ShaderCreationError`); el ubershader **no** tiene reintento — si sus 8 pipelines fallan, el juego queda sin red de seguridad.
3. **Compilación en hilos sin propagación de error.** `RasterShaderCache::CompilationThread::loop` (`rt64_raster_shader_cache.cpp:40–78`) construye `RasterShader` y lo guarda en `GPUShaders` sin comprobar validez ni loguear; el constructor (`rt64_raster_shader.cpp:101–…`, `pipeline = createPipeline(creation)`) no lanza si la pipeline sale nula/inválida. Un fallo de `vkCreateShaderModule` en plume solo deja `fprintf(stderr, "vkCreateShaderModule failed ...")` (`plume_vulkan.cpp:1435–1450`). Resultado: el primer draw espera 2 s, luego 15 s, y acaba saltado; cada frame repite el intento. Un negro **persistente** (no «negro 15 s y luego imagen») apunta a fallo de creación, no a compilación lenta.
4. **MSAA.** El default de `UserConfiguration` es `Antialiasing::None` (`common/rt64_user_configuration.cpp:72`), así que el primer arranque no debería usar MSAA; pero si el usuario (o un `update_config`) activa MSAA, las variantes `*MSND`/`*MS` son otras pipelines que también pueden fallar en Mali. El reintento sin MSAA del setup existe, pero solo ante `ShaderCreationError` de la ShaderLibrary.

**Por qué el menú sí se ve:** RmlUi usa `InterfaceVS/PS` — dos shaders triviales, sin dual-source, sin arrays de texturas, sin spec constants del raster — creados directamente con `device->createGraphicsPipeline` (`ui_renderer.cpp:206–266`). Que esos dos pasen no dice nada del `RasterPS` con dual-source ni del ubershader.

**Fix concreto propuesto.**
- a) En `lib/rt64/src/render/rt64_raster_shader.cpp`, `RasterShaderUber::setup` (o en `RasterShaderCache::setup`): tras crear el ubershader, comprobar que **al menos la pipeline 0** es válida; si ninguna lo es, **forzar el camino ND aunque `dualSourceBlending` sea true** (re-inicializar `OptimizerCacheSPIRV` con las variantes `*ND` y recrear el uber) y loguear `RT64: dual-source ubershader failed, retrying without dual source blending`. Hoy el ND solo se elige por el flag del driver, nunca por fallo observado.
- b) En `lib/rt64/src/render/rt64_raster_shader_cache.cpp`, `CompilationThread::loop`: si el `RasterShader` resultante tiene `pipeline == nullptr || !isValid()`, loguear `RT64: raster shader failed for desc hash 0x%llX (otherMode ...)` — hoy ese fallo es invisible salvo en el log de `vkCreateGraphicsPipelines` de plume.
- c) En `lib/rt64/src/render/rt64_framebuffer_renderer.cpp:671`: cambiar el `break` silencioso por un contador con log rate-limited (`RT64: skipping draw, no valid pipeline (N draws skipped this workload)`) — hoy un workload entero puede vaciarse sin dejar rastro en `game.log` salvo los logs de creación.
- d) Verificación previa sin teléfono: compilar las variantes `RasterPSDynamicND` y dual-source y validar el SPIR-V con `spirv-val` (el DXC vendorizado ya está en `lib/rt64/src/contrib/dxc`); si el driver del Edge 40 Neo reporta `dualSrcBlend=1`, probar forzar ND con una build de prueba (variable de entorno o `UserConfiguration`) antes de tocar el fallback automático.

### H3 — El hilo del juego no arranca o se atasca antes del primer VI (PROBABILIDAD: MEDIA-BAJA)

**Qué dice el código.** `Application::updateScreen()` (`hle/rt64_application.cpp:537–540`) solo se invoca desde `RT64Context::update_screen()` (`lib/RecompFrontend/recompui/src/renderer/rt64_render_context.cpp:375–378`), que a su vez solo se invoca con un `ScreenUpdateAction` del hilo del juego (`lib/N64ModernRuntime/ultramodern/src/events.cpp:383–387`). Sin `ScreenUpdateAction` no hay evento `Present` y `threadPresent` no corre: la pantalla **se congelaría en el último fotograma del menú**, no se pondría negra. Para que H3 produzca negro, tendría que haber pasado al menos un present después de ocultar el launcher (con `draw_hook` ya vacío y sin textura VI → limpieza a negro) y luego silencio. Es posible pero requiere esa secuencia; además el arranque del juego pasa por `recomp::start()`/`recomp_entrypoint`, el selector SAF del ROM y `aspMain` (audio RSP regenerado) — un fallo ahí suele ser crash visible o mensaje de error del launcher, no negro silencioso. El `install_crash_handler()` de `android_main.cpp` registraría un crash nativo en `game.log`.

**Por qué el menú sí se ve:** el menú no depende del hilo del juego.

**Fix concreto propuesto.** No hay fix de render aquí: es instrumentación (§7). Si el log muestra que no hay líneas `[SSSV]`, ni `Unable to find a matching GBI`, ni `failed to create pipeline`, ni actividad de VI tras START, el problema está antes de RT64 (arranque del juego/ROM) y el diagnóstico cambia de archivo: `upstream/src/main/main.cpp` (`recomp_entrypoint`, selección de ROM), `android-port/host/src/sssv_android_frontend.cpp` (`select_rom_if_any`).

### H4 — Copias framebuffer ↔ RDRAM saltadas (M5): el VI apunta a un framebuffer que solo existe en RDRAM (PROBABILIDAD: MEDIA-BAJA)

**Qué dice el código.** Si el driver no tiene texel buffers 8/16 bits, plume pone `capabilities.storageTexelBuffer8And16Bit = false` (`plume_vulkan.cpp:4575–4590`, con log `No 8 or 16-bit storage texel buffers: framebuffer copies to and from RDRAM are skipped.`) y el parche salta `copyFromRAM`/`copyToNative` (`rt64_native_target.cpp:63–75, 234–245, 358–362`). Consecuencia: lo que la CPU escribe en RDRAM nunca sube a la GPU, y lo que la GPU dibuja nunca baja a RDRAM. El present **normal** (viFb encontrado) usa el render target GPU directamente, así que M5 por sí solo no deja la pantalla negra; solo deja efectos ausentes (transiciones, HUD copiado). M5 solo explicaría negro total si el primer fotograma de SSSV se dibuja **por CPU en RDRAM** (p. ej. logo/disclaimer por memcpy, o un `FillRect` por CPU) y el VI lo presentara por el camino scratch (`threadPresent`, rama `viFb == nullptr`, `rt64_present_queue.cpp:210–250`), que lee `present.storage.data()` (RDRAM). En ese caso el scratch subiría RDRAM sin cambios de la GPU… en realidad el scratch **sí** subiría el contenido CPU de RDRAM (viene de `present.storage`, no de una copia GPU→RAM), así que ni siquiera ese caso queda negro por M5. **M5 queda como contribuyente, no como causa única del negro total.**

**Por qué el menú sí se ve:** el menú no usa copias FB↔RDRAM.

**Fix concreto propuesto.** Ninguno urgente para el negro; si el log confirma `No 8 or 16-bit storage texel buffers`, documentarlo como causa de efectos ausentes (no de negro) y, en v0.2, añadir un log por workload cuando se salta una copia con `siz != 32b` (`RT64: skipped FB copy siz=%u fmt=%u, %ux%u`) para poder correlacionarlo con pantallas concretas.

### H5 — Compact textures overflow en el primer workload (PROBABILIDAD: BAJA como causa única)

**Qué dice el código.** Con vendor `0x13B5`, plume fija `maxBoundlessDescriptors = 1024` (`plume_vulkan.cpp:4303–4317`, log `Texture arrays for this GPU: 1024.`), y el parche activa `compactTextures` con límite 1024 (`rt64_framebuffer_renderer.cpp:152–160`, log `RT64: textures numbered per frame, up to 1024.`). Si un workload supera el límite, el exceso se dibuja **en blanco** (slot reservado con `dummyColorTarget`), no en negro, y el log dice `RT64: compact textures overflowed in this workload: ...`. Un overflow no puede vaciar un framebuffer: la geometría seguiría dibujándose (con texturas blancas) y los `FillRect`/clears seguirían viéndose. El primer workload (título) además usa pocas texturas. **Descartado como causa única del negro total**; queda como explicación solo para «zonas blancas» posteriores, como ya se vio en Conker.

**Fix concreto propuesto.** Ninguno para el negro. Si el log muestra overflow en el primer workload, revisar `compactIndex()`/`getTextureIndex()` (dedup por textura ya aplicado, Fix C) y el tamaño real del workload.

### H6 — S2DEX en sí dibuja mal (sprites/fondos ausentes) pero el 3D sí sale (PROBABILIDAD: BAJA como causa única)

**Qué dice el código.** `rt64_gbi_s2dex.cpp` (811 líneas, reescrito en el pin) implementa `bg1Cyc`, `bgCopy`, `objLoadTxtr`, `objLoadTxSprite`, `objLoadTxRect`, `drawObjRectLike`/`setObjSpriteTile` con logs `RT64_LOG_PRINTF` de entrada/salida. Es código nuevo (marzo 2026, sin prueba en teléfono) y puede tener errores de coordenadas/flags, pero un error ahí produciría fondos/sprites ausentes o deformes **con el 3D visible detrás**, no negro total — salvo que la primera pantalla de SSSV sea 100 % S2DEX (fondo + logo, sin geometría 3D). No hay evidencia en el entorno de qué muestra la primera pantalla; si el log muestra draws S2DEX ejecutándose (`bg1Cyc::start/end`, `objLoadTxSprite::start/end`) y aun así negro, H6 sube y H1/H2 bajan.

**Fix concreto propuesto.** Si se confirma: revisar `bg1Cyc`/`bgCopy` (escalado `imageX/imageY`, `frameX/frameY`, formato de textura del fondo) y `objLoadTxtr` (carga de texturas de sprite en TMEM) contra el comportamiento de referencia; añadir un log por comando S2DEX con su dirección de imagen y tamaño. No tocar sin el log.

### H7 — Swapchain / superficie Android tras START (PROBABILIDAD: MUY BAJA)

El menú usa el mismo swapchain RGBA (`rt64_application.cpp:325–340`, `RenderFormat::R8G8B8A8_UNORM` en Android) y el mismo `ANativeWindow` (proveedor registrado en `create_window`, `main.cpp:160`). `updateAndroidSurface`/`isAndroidDeviceLost` (plume.patch) solo actúan al volver del fondo, no al pulsar START. Si la superficie se perdiera, `swapChainValid` se pondría false y no habría presents (pantalla congelada, no negra). Descartado salvo que el log muestre `device lost` o errores de `acquireTexture`/`present`.

## 4. Hallazgos de código que v0.2 debe corregir aunque no sean la causa

1. **Camino de hash sin coincidencia = crash latente, no degradado** (§3 H1, sub-caso 1). `loadUCodeGBI` no usa `gbiCache[Unknown]` cuando `getGBIForUCode` devuelve `nullptr`. El fallback de `main.cpp` solo cubre coincidencias-con-Unknown. Fix en `hle/rt64_interpreter.cpp` (ver H1.a).
2. **El fallback defaultea a F3DEX para un juego que es S2DEX.** `main.cpp:647–650`. Si el nombre no se lee, el default correcto para SSSV es S2DEX. Fix en `upstream/src/main/main.cpp` (ver H1.b).
3. **Fallo de pipelines invisible.** El `break` de `rt64_framebuffer_renderer.cpp:671` y el `CompilationThread::loop` sin log hacen que un workload entero pueda vaciarse sin rastro. Fix en H2.b/H2.c.
4. **El ubershader no tiene reintento ND.** El reintento de `rt64_application.cpp` cubre la ShaderLibrary, no el ubershader. Fix en H2.a.
5. **`read_ucode_name` solo escanea 0x800 bytes.** El segmento de datos S2DEX mide 0x17E0; la cadena de versión puede estar más allá. Fix en H1.b.

## 5. Qué NO es (descartado por código)

- **ROM incorrecto / ROM ausente:** el APK no lleva ROM y el selector SAF exige el USA 1.0 (SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b`, verificado en `VERIFICACION_SUBMODULOS_S2DEX.md` §6). Si el ROM no se hubiera elegido o el hash no coincidiera, el launcher mostraría error / no habría START. El usuario llegó a START y el menú funciona.
- **Turnip / driver externo:** 0 restos en el APK (informe §1); el símbolo débil `conker_android_open_vulkan` resuelve a nulo → solo driver del sistema.
- **Fallo de setup de shaders (HDR/MSAA):** el reintento de `rt64_application.cpp:355–380` convierte un fallo de ShaderLibrary en reintento sin HDR/MSAA, y si aun así falla llama a `end()` → la app se cerraría, no quedaría en negro. El menú visible además prueba que el setup terminó.
- **Fallo de `SDL_main` / arranque:** el menú no existiría.

## 6. Instrumentación que falta para confirmar la causa en el teléfono

Hoy `game.log` (`SSSVRecompiled/logs/game.log`, vía `SSSV_LOG_FILE` + `sssv_android_redirect_output()`, `android-port/host/src/android_main.cpp:137–175`) **ya** debería contener estas líneas útiles si v0.1 las emite — pedir el log ANTES de tocar código:

| Línea (ya existe en v0.1) | Qué confirma / descarta |
|---|---|
| `Vulkan features: API=... dualSourceBlend=%u.` (plume, Android) | Camino dual-source vs ND (H2.1) |
| `Texture arrays for this GPU: 1024.` / `Descriptor indexing` vs `No descriptor indexing` | Compact textures activo (H5) |
| `No dual source blending: ...` | ND activo |
| `No 8 or 16-bit storage texel buffers: ...` | M5 activo (H4) |
| `RT64: textures numbered per frame, up to 1024.` | Fix A/C activo |
| `RT64: failed to create ubershader pipeline %u ...` | H2 (uber inválido) |
| `RT64: failed to create pipeline '...'` | H2 (ShaderLibrary) |
| `RT64: shader initialization failed: ...` + `retrying shaders with standard color and no MSAA.` | Reintento de setup |
| `vkCreateGraphicsPipelines failed with error code 0x%X.` | H2 (driver rechaza pipelines) |
| `[SSSV] RT64 unknown ucode fallback -> ... for "..."` | H1 (qué fallback se eligió y con qué nombre) |
| `Unable to find a matching GBI in the current database.` | H1 sub-caso 1 (hash sin coincidencia) |
| `Detected name in data: ...` + `Detected text size is 0x%X` | H1 (qué nombre vio RT64) |
| `DL Parser ran into an unknown opCode (GBI %u): ...` | H1 sub-caso 2 / H1.3 (comandos sin función) |
| `HASH: 0x...ULL SIZE: 0x%X` | Hash del ucode medido (para añadirlo a la DB) |
| `RT64: compact textures overflowed in this workload: ...` | H5 |
| `RT64: more than %u textures in a frame; the rest are drawn blank.` | H5 |
| Crash report al final (vía `install_crash_handler()`) | H1 sub-caso 1 (SIGSEGV) o H3 |

**Líneas que v0.2 debe añadir** (son el instrumento de confirmación; sin ellas el log de v0.1 puede quedar mudo ante H2/H3):

1. `RT64: present VI fb=0x%08X visible=%u size=%ux%u siz=%u colorTarget=%s` — una línea por `Present` en `State::updateScreen` (`hle/rt64_state.cpp:1811`, tras construir el `Present`): distingue H3 (no hay líneas → el juego no envía VI) de H1/H2 (hay líneas con VI válido → el juego corre pero dibuja vacío).
2. `RT64: workload %u: %u draw calls, %u triangles, %u skipped (no valid pipeline)` — contador por workload en `FramebufferRenderer` (`rt64_framebuffer_renderer.cpp`, junto al `break` de la línea 671): confirma H2 si `skipped == draw calls`.
3. `RT64: raster shader failed for desc hash 0x%llX` — en `CompilationThread::loop` (`rt64_raster_shader_cache.cpp:60–72`) cuando el shader resultante no tiene pipeline válida: hoy ese fallo no deja rastro propio.
4. `RT64: no GBI match for ucode text 0x%08X data 0x%08X, using Unknown fallback` — en `Interpreter::loadUCodeGBI` (`hle/rt64_interpreter.cpp:35–42`) cuando `getGBIForUCode` devuelve `nullptr` (junto al fix H1.a).
5. `RT64: VI present with empty color target (fb=0x%08X)` — en `PresentQueue::threadPresent` (`hle/rt64_present_queue.cpp`, rama `colorTarget == nullptr`): confirma que el negro es «VI vacío» y no «sin presents».
6. `RT64: skipped FB copy siz=%u fmt=%u %ux%u (no 8/16-bit texel buffers)` — en `NativeTarget::copyFromRAM/copyToNative` (`rt64_native_target.cpp:63–75`): correlaciona M5 con pantallas concretas (H4).

Además: pedir el log con **`SSSV_TRACE_UCODE=1`** activado (ya existe el soporte: `[SSSV][UCODE][TASK_FALLBACK] task_ucode=... task_ucode_data=... read_name="..." chosen=...`), porque sin él el fallback elegido no queda registrado.

## 7. Árbol de decisión con el `game.log` del teléfono

1. **¿Hay crash report al final del log?** → H1 sub-caso 1 (hash sin coincidencia → SIGSEGV). Fix H1.a + añadir el hash a la DB.
2. **¿Hay `Unable to find a matching GBI` sin crash?** → H1 sub-caso 1 enmascarado (hleGBI reutilizado de una tarea anterior) o hash parcial. Mismo fix.
3. **¿Hay `[SSSV] RT64 unknown ucode fallback -> F3DEX` con `read_name=""` o con nombre S2DEX?** → H1.3: el fallback eligió mal. Fix H1.b (default S2DEX para SSSV / ampliar la ventana de lectura).
4. **¿Hay `DL Parser ran into an unknown opCode` en masa?** → H1 sub-caso 2 (GBI solo-RDP). Fix: hash a la DB + fallback.
5. **¿Hay `failed to create ubershader pipeline` / `vkCreateGraphicsPipelines failed` / `failed to create pipeline`?** → H2. Fix H2.a/H2.d (forzar ND ante fallo observado).
6. **¿Hay `dualSourceBlend=1` + H2?** → H2.1: el driver reporta dual-source pero no lo construye. Fix H2.a.
7. **¿No hay líneas de VI/present tras START (con la instrumentación de §6.1/§6.5)?** → H3: el hilo del juego no llega a enviar VI. Investigar arranque (`recomp_entrypoint`, ROM, audio) antes que RT64.
8. **¿Hay `compact textures overflowed`?** → H5, contribuyente, no causa del negro.
9. **¿Hay `No 8 or 16-bit storage texel buffers` + negro solo en pantallas 2D?** → H4 como contribuyente.

## 8. Fuentes verificadas en disco (esta pasada)

- `~/workspace/sssv-recompilado-apk/INFORME_BUILD_v0.1_FINAL.md` (§5–§6: fallos Mali pendientes, sin prueba en teléfono).
- `~/workspace/sssv-recompilado-apk/work/rt64_sssv_mali.patch` (ND, Fix A/C, M5, reintento de shaders; leído entero, 2 pasadas).
- `~/workspace/sssv-recompilado-apk/VERIFICACION_SUBMODULOS_S2DEX.md` (§3 delta S2DEX, §4.1/§4.3 Fix A/C y ND, §6 ROM USA 1.0).
- `~/workspace/sssv-recompilado-apk/work/logs/` (14 configure: `Build type: RelWithDebInfo`; 15e build: OK; sin `game.log` de teléfono).
- `upstream/lib/rt64/src/hle/rt64_present_queue.cpp:95–390` (mecanismo del negro), `hle/rt64_state.cpp:1811` (`updateScreen`), `hle/rt64_application.cpp:314–380` (setup/swapchain/reintento), `hle/rt64_interpreter.cpp:28–48,157–179` (ucode null), `gbi/rt64_gbi.cpp:397–520` (hash DB, Unknown), `render/rt64_framebuffer_renderer.cpp:152–160,668–676,1700–1780` (compact, skip de draw, uber), `render/rt64_raster_shader.cpp:323–360,600–650` (dual-source, uber), `render/rt64_raster_shader_cache.cpp:40–78` (hilos sin log), `render/rt64_native_target.cpp:63–75,234–245` (M5), `contrib/plume/plume_vulkan.cpp:1199,1318,1435,4296–4317,4561–4590` (descriptor indexing, 1024 Mali, dualSrcBlend, texel buffers).
- `upstream/lib/rt64/src/gbi/rt64_gbi_s2dex.cpp` (811 líneas), `rt64_gbi_s2d.cpp` (584 líneas).
- `upstream/src/main/main.cpp:446–484,582–660,991–992` (fallback ucode, `send_dl`, `launcher_is_visible`), `lib/RecompFrontend/recompui/src/base/ui_state.cpp:649,902–903` (draw_hook), `lib/RecompFrontend/recompui/src/renderer/rt64_render_context.cpp:364–378` (`send_dl`, `update_screen`), `lib/N64ModernRuntime/ultramodern/src/events.cpp:383–396` (ScreenUpdateAction), `android-port/host/src/android_main.cpp:137–175` (redirect a `game.log`, crash handler).
- `work/build/host-android/CMakeCache.txt` (`CMAKE_BUILD_TYPE=RelWithDebInfo`, `CMAKE_ASM_FLAGS_RELWITHDEBINFO=-O2 -g -DNDEBUG` → asserts no-op).
- Web (FauxVkDB, driver Mali-G68): el driver stock reporta `dualSrcBlend: unsupported`, `maxFragmentDualSrcAttachments: 0`; drivers más nuevos lo reportan «untested»/8. El camino ND depende de lo que reporte el driver del Edge 40 Neo, que solo se sabrá por el log (`Vulkan features: ... dualSourceBlend=%u.`).

---

## 9. Resumen para el coordinador

1. **Lo más probable:** H1 (ucode S2DEX mal identificado; el fallback de `main.cpp` no cubre el hash sin coincidencia y defaultea a F3DEX) o H2 (pipelines raster/uber inválidas en Mali, draws saltados en silencio). Ambas producen exactamente «menú bien, juego negro, app viva».
2. **Primer paso, antes de recompilar nada:** pedir al usuario el `game.log` (`SSSVRecompiled/logs/game.log`, con `SSSV_TRACE_UCODE=1`) tras reproducir el negro. El §7 dice qué línea decide cada hipótesis.
3. **Si se recompila sin esperar el log:** aplicar H1.a (fallback a `gbiCache[Unknown]` cuando `getGBIForUCode` es nulo — cierra un crash latente), H1.b (default S2DEX para SSSV) y H2.a/H2.c (reintento ND ante uber inválido + contador de draws saltados), más la instrumentación §6.1–§6.6. Son cambios pequeños, sin riesgo para el menú, y cada uno deja su propia línea en el log para la siguiente iteración.
