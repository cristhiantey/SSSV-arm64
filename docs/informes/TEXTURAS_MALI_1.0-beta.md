# TEXTURAS MALI 1.0-beta — Space Station Silicon Valley: Recompiled (Android, Mali-G68)

**Fecha:** 2026-12-05 · **Teléfono objetivo:** Motorola Edge 40 Neo (Dimensity 7030, Mali-G68 MC4, solo Vulkan del sistema, sin Turnip, sin root)
**Base:** v0.4 (`INFORME_BUILD_v0.4_FINAL.md`) · **Entrega:** **1.0-beta** (versionCode 10 / versionName `1.0-beta`; APK `SSSV-arm64-1.0-beta.apk`, nombre visible «SSSV arm64», paquete `com.cristhiantey.sssvrecompiled` sin cambiar)
**Parche:** `work/rt64_sssv_mali_textures_1.0-beta.patch` (5 archivos, 240 líneas; `patch -p1 --dry-run` OK sobre `work/tmp/baseline_10beta_textures/` y al aplicarlo reproduce los archivos actuales byte a byte)
**Alcance de este agente:** solo texturas RT64 + opción de diagnóstico. **No se empaquetó el APK** (lo hace el coordinador con el `.so` ya compilado en `work/build/host-android/libSssvRecomp.so`).

## 1. Qué se ve en la captura v0.4 (medido, no adivinado)

Captura: `~/workspace/user/files/305723_2_s013.png` (2048×921). El juego renderiza (geometría, VI y HUD funcionan); fallan solo ciertas texturas:

| Superficie | Aspecto |
|---|---|
| Plano de suelo centro-derecha y plano abajo-izquierda | Rayas horizontales largas de color saturado (azul, verde, rojo) sobre negro |
| HUD inferior izquierda (fondo del orbe azul / barra verde) | Mitad izquierda: rayas horizontales grises; mitad derecha: bloque denso de píxeles multicolor sobre negro |
| Pequeños sprites/objetos centro (junto a la cascada) | Rectángulos pequeños con el mismo ruido de rayas |
| Bien: hierba, roca marrón, cascada, Eve (amarillo), cielo, objetos lejanos | Texturas correctas |

Análisis de píxeles del plano corrupto (muestra 400×200): valores mayoritariamente bajos (0–150), muchos casi cero `(0,1,0)`, `(0,0,0)`, con píxeles brillantes dispersos `(72,139,130)`, `(76,142,140)`, `(52,90,171)`. **Eso no es una paleta equivocada** (daría colores coherentes pero incorrectos) **ni una textura ausente** (daría negro o el blanco del slot reservado). Es la firma de **bytes crudos leídos con formato/stride equivocado**: un búfer 1D de bytes (contenido TMEM: verdes de hierba, azules de cielo/agua, rojos) interpretado como si fuera una textura 2D RGBA — la coordenada Y se ignora o se lee mal y cada fila de pantalla muestra la misma franja horizontal de bytes crudos.

## 2. Diagnóstico: qué tipo de textura es la corrupta (con lo que el código sí prueba)

En RT64 cada slot del descriptor de texturas guarda **una sola** imagen, que el pixel shader lee de dos maneras:

- `gTextures[slot]` — textura 2D RGBA32 decodificada por el compute shader (`TextureDecodeCS`), o
- `gTMEM[slot]` — textura 1D R8 con los 4 KB de TMEM crudos, decodificada dentro del pixel shader (`sampleTMEM`).

El mismo slot se liga a una u otra según el tile: si el tile es **rawTMEM** (`TMEMHasher::requiresRawTMEM` — el tile puede muestrear más bytes de los que caben en TMEM, típico de **texturas grandes con máscara/wrap que se repiten sobre un plano grande**, p. ej. un suelo de 64×64 RGBA16 con `line=128`: 128·63+128 = 8192 > 4096), la subida es solo-TMEM (`uploadTMEM`, `decodeTMEM=false`) y el shader muestrea `gTMEM`. Si no, se decodifica y el shader muestrea `gTextures`. **Si un tile se dibuja por el camino decodificado pero su slot guarda la TMEM 1D (o al revés), el resultado es exactamente el de la captura**: rayas horizontales de bytes crudos. En Vulkan leer una vista 1D R8 como textura 2D float es comportamiento indefinido; en Mali se manifiesta como estas rayas, mientras otros drivers lo disimulan.

Verificado en código (y por eso NO se afirma la causa como hecho):

- El orden dentro de `State::fullSync()` es validación de tiles → subida → `waitForGPUUploads()` → `createGPUTiles()`. En el **mismo workload** el flag `rawTMEM` de la subida y el del dibujo coinciden, así que el desajuste no puede venir de ahí.
- Los hashes de los dos caminos son distintos por construcción (`uploadTMEM`: solo contenido TMEM; `uploadTexture`: contenido + ancho/alto/`line`/`siz`/`fmt`/TLUT), así que un tile decodificado no puede caer sobre una entrada solo-TMEM por colisión de hash.
- `waitForGPUUploads()` corre antes de `createGPUTiles()`, así que un tile no debería muestrear la textura 0 por subida pendiente… **pero ese fallo era silencioso**: si `useTexture()` devuelve `false`, el tile muestrea el índice 0 (una textura arbitraria) sin dejar rastro en el log. Ese agujero queda ahora instrumentado (§3.2).
- El camino compacto de texturas (1024 en Mali, `plume_vulkan.cpp:4303–4320`) se revisó entero: descriptor con `UPDATE_AFTER_BIND | PARTIALLY_BOUND | VARIABLE_DESCRIPTOR_COUNT`, slots reescritos por workload, slot reservado con dummy para overflow, dedup por textura (Fix C) y dummy para slot nulo (Fix A) presentes. No se encontró un bug ahí; el overflow dibujaría en blanco, no rayas.
- La caché descarta por edad solo texturas sin uso reciente (`TextureMap::evict`, edad mínima `WORKLOAD_QUEUE_SIZE*2`); las texturas del suelo/HUD se usan cada frame, así que la evicción no explica su corrupción.
- Copias de framebuffer: en Mali-G68 el camino de copias puede saltarse si el driver no tiene texel buffers 8/16 bits (`rt64_native_target.cpp:71,256`, ya con log en v0.2). Un tile-copy con copia saltada muestrea una textura nunca escrita → también encaja con el HUD. Sin `game.log` no se puede distinguir de rawTMEM.

**Conclusión honesta:** el tipo de textura corrupta más probable es **rawTMEM (muestreo directo de TMEM en el pixel shader) o tile-copy (copia de framebuffer como textura)**; el resto de texturas decodificadas normales se ven bien. La prueba en teléfono con el log de §4 decide entre ambas. No se afirma render al 100%.

## 3. Qué se cambió (lista exacta)

### 3.1 Nueva opción «Texturas seguras (Mali)» — el modo texturas seguro pedido

Un interruptor real en Ajustes → Gráficos que fuerza **solo** las palancas de textura, sin tocar resolución, MSAA ni HDR (eso lo hace «Modo previa»). Default **apagado**. Si las rayas desaparecen con ella, el culpable es una de esas palancas; si siguen, es el camino TMEM/rawTMEM, y el log de §3.2 dirá qué tiles son.

| Palanca forzada | Valor con la opción | Dónde |
|---|---|---|
| Copias de framebuffer | Desactivadas | `main.cpp: apply_mali_render_options()` (`shaderLibrary->framebufferCopies = false`) |
| Filtrado de tres puntos | Off (Original) | `main.cpp` (`userConfig.threePointFiltering = false`) |
| Filtrado de texturas (present) | Cercano (Nearest) | `main.cpp` (`userConfig.filtering = Nearest`) |
| Sprites 2D | Original | `main.cpp: refresh_sprite_upscaling()` |

Archivos:

- `upstream/include/sssv_config.h` — declara `sssv::get_safe_textures_enabled()`.
- `upstream/src/game/config.cpp` — opción `sssv_safe_textures`, bool, default `false`, texto en español explicando la prueba y que no cambia resolución/MSAA/HDR; getter `get_safe_textures_enabled()` (mismo patrón que `get_preview_mode_enabled()`).
- `upstream/src/main/main.cpp` — `apply_mali_render_options()` lee la opción y fuerza las tres palancas (con una línea de log al activarla/desactivarla, `lastSafeTextures`); `refresh_sprite_upscaling()` fuerza sprites Original con ella. Todo en vivo, sin reiniciar (llega por `update_config`, igual que las opciones v0.3).

### 3.2 Diagnóstico en el log (RT64, sin cambiar el render)

- `upstream/lib/rt64/src/render/rt64_framebuffer_renderer.cpp` (`createGPUTiles`, camino de textura normal): si `useTexture()` **falla** (hash no en caché → el tile muestrea la textura 0), log rate-limited (primeros 5 + cada 600): `RT64: texture cache MISS for tile hash 0x… (fmt=%u siz=%u line=%u %ux%u rawTMEM=%u): sampling cache index 0 instead.` Antes era silencioso. Solo log, sin cambiar qué se muestrea.
- `upstream/lib/rt64/src/hle/rt64_state.cpp` (`State::fullSync`, tras la validación de tiles): resumen por workload, rate-limited (primeros 5 workloads con alguno + cada 600): `RT64: tiles: %zu total, %u rawTMEM, %u tileCopy; first rawTMEM tile #%d fmt=%u siz=%u line=%u tmem=0x%03X %ux%u.` Es la línea que identifica el tipo de textura corrupta en el teléfono.
- Estilo de log igual al existente en v0.2 (`static std::atomic<uint32_t>` + `fprintf(stderr, …)`); `#include <cinttypes>` añadido en `rt64_framebuffer_renderer.cpp` para `PRIx64`.

### 3.3 Qué NO se tocó

- Sin subir resolución (sigue 240p/1x con modo seguro), sin tocar UI, FPS, controles táctiles, orientación, selector ROM, marca de agua, ni nada de EU.
- Sin cambios en el decode compute (`TextureDecodeCS`), en el camino compacto ni en plume: la inspección no encontró un bug ahí y no se cambia código que funciona sin evidencia.
- Sin ROM en nada. Sin subir nada a GitHub (lo hace el usuario desde `cristhiantey`).

## 4. Qué se probó y qué falló / se descartó (sin teléfono)

| Hipótesis | Resultado |
|---|---|
| Paleta CI4/CI8 (TLUT) equivocada | **Descartada como causa principal:** daría colores coherentes pero incorrectos; los píxeles medidos son bytes crudos con stride erróneo, no una paleta. |
| Textura ausente / slot sin escribir | **Descartada:** el slot reservado dibuja en blanco (dummy) y el resto del juego se ve; la corrupción es ruido con estructura, no blanco/negro. |
| Overflow del array compacto (1024) | **Descartado:** el exceso va al slot reservado (blanco) y el log lo diría (`RT64: compact textures overflowed…`). |
| Desajuste `rawTMEM` subida vs dibujo en el mismo workload | **Descartado por código:** `fullSync` valida → sube → espera → crea tiles; los hashes de ambos caminos son distintos por construcción. |
| Fallo silencioso de `useTexture` (muestreo de textura 0) | **No descartado:** era silencioso; ahora tiene log (§3.2). El `game.log` lo confirma o lo niega. |
| Tile-copy con copia FB saltada en Mali (sin texel buffers 8/16 bits) | **No descartado:** el log v0.2 (`RT64: skipped FB copy from RAM…`) ya existe; la opción nueva lo prueba apagando copias. |
| rawTMEM muestreado por el camino decodificado (o viceversa) | **Sospecha principal, sin probar:** el patrón de rayas encaja exactamente; el resumen de tiles del log (§3.2) dirá si los tiles corruptos son rawTMEM. |
| Reproducción en host (Linux + Lavapipe) | **No intentado:** sin GPU, el driver de software no reproduciría un fallo específico de Mali; el coste no compensa frente al log del teléfono. |

## 5. Verificación en disco (sin teléfono)

- **Build incremental: `BUILD_EXIT=0`, 0 errores.** Log: `work/logs/27_cmake_build_10beta_textures.log` (`cmake --build work/build/host-android -j2`, supervisado, `TMPDIR=work/tmp`). Se recompilaron `rt64_state.cpp`, `rt64_framebuffer_renderer.cpp`, `config.cpp` y `main.cpp`; solo el warning preexistente de `sse2neon.h` y el preexistente de `rt64_state.cpp:1988` (log de present de v0.2). Ningún warning nuevo en los archivos tocados.
- **`.so` rebuilt** (`work/build/host-android/libSssvRecomp.so`, sin strip; el coordinador lo stripa al empaquetar como en v0.4): cadenas verificadas — `Texturas seguras (Mali)`, `sssv_safe_textures`, `[SSSV][MALI] texturas seguras %s: sin copias de framebuffer…`, `RT64: texture cache MISS for tile hash…`, `RT64: tiles: %zu total, %u rawTMEM, %u tileCopy…`.
- **Parche:** `work/rt64_sssv_mali_textures_1.0-beta.patch` (5 archivos, 240 líneas); `patch -p1 --dry-run` OK y aplicado sobre `work/tmp/baseline_10beta_textures/` reproduce los 5 archivos actuales byte a byte.
- **El `.so` nativo SÍ necesita rebuild** (ya hecho en este ciclo): cambiaron `lib/rt64` (2 archivos) y la app (`config.cpp`, `main.cpp`, `sssv_config.h`). El coordinador empaqueta con ese `.so`; no hace falta regenerar parches MIPS (no se tocó `patches/*.c`).

## 6. Qué probar en el teléfono (1.0-beta, cuando el coordinador empaquete el APK)

APK: `SSSV-arm64-1.0-beta.apk` (versionCode 10 / `1.0-beta`, paquete `com.cristhiantey.sssvrecompiled`, instalar encima de v0.4). Ir al mismo sitio de la captura (cascada, Eve, HUD visible) y:

1. **Sin tocar nada:** ¿siguen las rayas en suelo/HUD/sprites? Pasar `game.log` y buscar:
   - `RT64: tiles: … rawTMEM, … tileCopy` — si `rawTMEM > 0`, los tiles corruptos son casi seguro rawTMEM (anotar `fmt/siz/line/tmem` del primer tile).
   - `RT64: texture cache MISS for tile hash…` — si aparece, el culpable es el fallo de caché (muestreo de textura 0).
   - `RT64: skipped FB copy from RAM siz=…` — si aparece, las copias FB se saltan en este driver.
   - `RT64: compact textures overflowed…` — si aparece, es overflow (blanco, no rayas).
2. **Ajustes → Gráficos → «Texturas seguras (Mali)» ON** (en vivo, sin reiniciar): ¿desaparecen las rayas? ¿Cuáles? (suelo / HUD / sprites por separado). Si desaparecen, apagarla y probar por separado «Copias de framebuffer: Desactivadas» y «Calidad de texturas: Original» para aislar la palanca.
3. **Si las rayas siguen con «Texturas seguras» ON:** el problema está en el camino TMEM/rawTMEM; pasar `game.log` con las líneas de §6.1 y una captura del mismo sitio. La 1.0 final irá directa a ese camino (p. ej. forzar decodificación por CPU de esos tiles).
4. Pasar también si «Modo previa» cambia algo en las rayas (ya fuerza las mismas palancas + 1x); si con previa se ven bien y con «Texturas seguras» no, la diferencia es resolución/MSAA/HDR.

## 7. Honestidad

**No se afirma render al 100% ni que las rayas estén corregidas.** Lo entregado compila, enlaza y está verificado en disco (cadenas en el `.so`, parche reproducible); la opción nueva es un interruptor real y el log nuevo identifica el tipo de tile corrupto, pero solo la prueba en el Edge 40 Neo —con su `game.log`— puede confirmar qué camino produce las rayas y si «Texturas seguras» las quita. Si el log muestra `rawTMEM > 0` sin `MISS` ni copias saltadas, la siguiente iteración ataca el muestreo rawTMEM en Mali directamente.

## 8. Archivos

- Informe: `~/workspace/sssv-recompilado-apk/TEXTURAS_MALI_1.0-beta.md` (este archivo)
- Parche: `~/workspace/sssv-recompilado-apk/work/rt64_sssv_mali_textures_1.0-beta.patch`
- Baselines (archivos antes de este cambio): `~/workspace/sssv-recompilado-apk/work/tmp/baseline_10beta_textures/`
- `.so` compilado (sin empaquetar, sin strip): `~/workspace/sssv-recompilado-apk/work/build/host-android/libSssvRecomp.so`
- Log de build: `~/workspace/sssv-recompilado-apk/work/logs/27_cmake_build_10beta_textures.log`
- Archivos tocados (5): `upstream/include/sssv_config.h`, `upstream/src/game/config.cpp`, `upstream/src/main/main.cpp`, `upstream/lib/rt64/src/render/rt64_framebuffer_renderer.cpp`, `upstream/lib/rt64/src/hle/rt64_state.cpp`
