# TEXTURAS MALI 1.1 — Decisión: causa, defaults y fix recomendado

**Fecha:** 2026-12-05 · **Teléfono objetivo:** Motorola Edge 40 Neo (Dimensity 7030, Mali-G68 MC4, Vulkan del sistema, sin Turnip)
**Base:** 1.0-beta (`TEXTURAS_MALI_1.0-beta.md`, parche `work/rt64_sssv_mali_textures_1.0-beta.patch`) y 1.0/1.0.1 (sin cambios de texturas respecto a 1.0-beta)
**Alcance:** solo investigación y decisión. **No se modificó código.** Todas las rutas son `upstream/lib/rt64/src/...` salvo que se diga `upstream/src/...`.
**Captura de referencia:** `~/workspace/user/files/305723_2_s013.png` (2048×921, v0.4, 2026-12-05 08:13).

## 0. Resumen ejecutivo

- **Causa más probable: muestreo rawTMEM en el pixel shader** (el tile se dibuja leyendo los 4 KB de TMEM crudos como textura 1D `R8_UINT`, en vez de la textura 2D RGBA32 decodificada). Encaja con las tres superficies a la vez — suelo, HUD y sprites pequeños — por dos mecanismos distintos (§2): los suelos son rawTMEM *legítimo* (textura grande con máscara/wrap que no cabe en TMEM) y los sprites pequeños son rawTMEM *espurio* (la estimación inicial por máscara da `0xFFFF` y la re-evaluación por coordenadas reales está capada por un `FIXME`).
- **Segunda hipótesis (tile-copy): queda relegada al HUD como mucho.** Un tile-copy corrupto se vería como un trozo coherente del framebuffer real, no como bytes crudos; y el suelo no es un tile-copy. Además, «Texturas seguras» **no toca** los tile-copies (§1.1), así que el interruptor no puede ni probar ni curar esa hipótesis.
- **Decisión de defaults para la 1.1: «Texturas seguras (Mali)» sigue OFF por defecto.** Tres de sus cuatro palancas ya son el default en Android o son irrelevantes para las rayas, y la única que cambia algo (copias de framebuffer OFF) no toca ninguno de los dos caminos sospechosos y cuesta efectos reales. Encender el paquete por defecto ocultaría el diagnóstico sin curar el suelo. Lo que sí cambia en la 1.1 es código (§3), no el default del interruptor.
- **Fix recomendado para la 1.1 (código, no ajuste):** (A) quitar/relajar el guarda `bigTextureCheck` de `rt64_state.cpp:893-905` para que la re-evaluación por coordenadas reales se aplique a *todos* los tiles rawTMEM, no solo a los «grandes»; (B) en `createGPUTiles`, que un `useTexture()` fallido ligue el slot reservado en blanco en vez del índice 0; (C) completar el log `RT64: tiles:` con el primer tile-copy. Detalle y riesgos en §3.
- **Sin `game.log` del teléfono sigue sin haber confirmación.** El checklist del §4 es lo que decide entre rawTMEM / tile-copy / MISS en una sola sesión.

---

## 1. Qué hace exactamente cada palanca de «Texturas seguras»

El interruptor vive en `upstream/src/game/config.cpp:217-228` (`sssv_safe_textures`, default `false`) y se aplica en vivo en `upstream/src/main/main.cpp:834-840` + `770-788` (sprites). Las cuatro palancas:

| Palanca (valor con la opción) | Dónde se aplica | Qué cambia de verdad | ¿Puede causar o curar las rayas? | Coste si queda ON |
|---|---|---|---|---|
| Copias de framebuffer OFF | `main.cpp:886` → `shaderLibrary->framebufferCopies = false` | Solo las copias RDRAM ↔ GPU: `NativeTarget::copyFromRAM` (`rt64_native_target.cpp:71`, log `:77`) y `copyToNative` (`:256`, log `:262`), llamadas desde `Framebuffer::copyRAMToNativeAndChanges` / `copyRenderTargetToNative` (`rt64_framebuffer.cpp:94,134`). Es el camino de efectos que leen el framebuffer *a través de RDRAM* (contenido escrito por CPU, readback). | **No cura rawTMEM ni tile-copy.** Los tile-copies son GPU puros y van por otro interruptor (`copyWithGPU`, default `true`, `rt64_emulator_configuration.cpp:14`; usado en `rt64_state.cpp:348`). Ver §1.1. | Se pierden efectos/transiciones/HUD que dependan de leer el FB por RDRAM. El juego sigue dibujando. |
| Filtrado de tres puntos OFF | `main.cpp:910` → `userConfig.threePointFiltering = false` | `rt64_state.cpp:797`: `linearFiltering = !threePointFiltering` → `RenderFlags.linearFiltering` (`rt64_state.cpp:1025`). En `TextureSampler.hlsli:148,194-208`: con tres puntos ON el shader hace la emulación N64 de 3 muestras (`tri0/tri1`); con OFF hace bilinear normal. En ambos casos muestrea **los mismos 4 texels**; solo cambia la interpolación entre ellos. | **No.** No puede inventar colores de otros texels ni leer bytes crudos. Es un cambio de *suavizado*, no de *origen de datos*. | Ninguno visible salvo imagen más nítida/barata (es el muestreo N64 exacto). |
| Filtrado de presentación Nearest | `main.cpp:860` → `userConfig.filtering = Nearest` | Solo el *present* final: `rt64_vi_renderer.cpp:47-49` elige `videoInterfaceNearest` en vez de Linear/PixelScaling para escalar el frame 240p a pantalla. | **No.** El muestreo de texturas *dentro del juego* (RasterPS) no lee `userConfig.filtering` jamás. Las rayas están dentro del frame, no en su escalado. | Upscaling final más «pixelado» (a 1x/240p es el look auténtico; se pierde el suavizado de PixelScaling). |
| Sprites 2D Original | `main.cpp:770-788` → `userConfig.spriteUpscaling = Original` | `rt64_state.cpp:1037-1039`: `flags.upscale2D` — si los rects (HUD/sprites) escalan sus UV a la resolución de render o se quedan en la rejilla original. | **No.** Cambia la escala de UV de los rects, no qué textura se muestrea ni su decodificación. | Sprites a resolución original (menos nítidos al escalar, que es lo fiel al N64). |

### 1.1 Corrección importante al informe 1.0-beta: el paquete es casi un no-op frente a los defaults de Android

Verificado en `config.cpp`:

- **Tres puntos ya está OFF por defecto en Android.** «Calidad de texturas» tiene default `Original` en Android (`config.cpp:196-207`); `main.cpp:910` solo activa three-point si la calidad es `Smooth`. (El default propio de RT64 es `true` — `rt64_user_configuration.cpp:82` — pero SSSV lo sobrescribe en cada `update_config`.) Forzarlo OFF con «Texturas seguras» no cambia nada en una instalación fresca, salvo que el usuario hubiera puesto «Suave» a mano.
- **Sprites ya son Original por defecto en Android** (`config.cpp:110-128`, default `Original` en `:126`). Forzar Original tampoco cambia nada en fresco.
- **Nearest sí cambia algo** (default de «Filtrado de texturas» es `PixelScaling`, `config.cpp:148-157`), pero solo el present final, irrelevante para las rayas.
- **Copias de framebuffer es la única palanca efectiva del paquete frente a defaults** (default `Automático`, `config.cpp:158-168` + `main.cpp:886`).

Conclusión: en un teléfono con ajustes por defecto, «Texturas seguras» ON ≡ **solo** «copias FB OFF + present Nearest». Y ninguna de las dos toca rawTMEM ni tile-copy. El informe 1.0-beta decía «si las rayas desaparecen con ella, el culpable es una de esas palancas» — eso sigue siendo válido como *test*, pero hay que leerlo al revés: **si las rayas siguen con ella ON (lo esperable), no se habrá descartado nada de lo que el paquete no toca**, y el suelo seguirá rayado porque su camino no está en el paquete.

### 1.2 Matiz Mali: en este driver las copias FB 8/16-bit puede que ya estén saltadas

`plume_vulkan.cpp:4598-4606` pone `storageTexelBuffer8And16Bit = false` (y loguea `No 8 or 16-bit storage texel buffers: ...`) si el driver no anuncia `VK_FORMAT_FEATURE_STORAGE_TEXEL_BUFFER_BIT` para `R8_UINT`/`R16_UINT`, o si no hay descriptor indexing. En ese caso `copyFromRAM`/`copyToNative` ya devuelven 0 por sí solas para `siz != 32b` (`rt64_native_target.cpp:71,256`). Sin el `game.log` no se sabe si el Mali-G68 cae en ese caso; si cae, la palanca de copias es *doblemente* no-op para 8/16-bit y solo afecta a copias 32-bit. El log dirá cuál es el caso (§4).

---

## 2. rawTMEM vs tile-copy: cuál encaja con suelo + HUD + sprites

### 2.1 Cómo funciona cada camino (código)

**Camino decodificado (normal).** `State::fullSyncFramebufferPairTiles` → `uploadTile` (`rt64_state.cpp:644-653`): si el tile no es tile-copy y no es rawTMEM, `TextureManager::uploadTexture` (`rt64_rdp_tmem.cpp:59-77`) hashea contenido TMEM + ancho/alto/`line`/`siz`/`fmt`/TLUT y encola la subida con `decodeTMEM=true`. El worker de texturas crea una `Texture2D RGBA32` y la decodifica con el compute `TextureDecodeCS` (`rt64_texture_cache.cpp:1125-1136` creación, `:1214-1240` dispatch). El pixel shader muestrea `gTextures[i].Load(...)` (`TextureSampler.hlsli:107`).

**Camino rawTMEM.** Si `TMEMHasher::requiresRawTMEM` dice que el tile puede muestrear más bytes de los que caben en TMEM (`rt64_tmem_hasher.h:200-208`: `bytesToHash = (line<<3)*(height-1) + lastRowBytes > 4096`, o 2048 si RGBA32), `uploadTile` llama a `uploadTMEM` (`rt64_rdp_tmem.cpp:33-58`): el hash es **solo** los 4096 bytes crudos + offset/count — sin fmt/siz/line — y la subida lleva `decodeTMEM=false`, así que la `Texture` queda solo con su `tmem` (una `Texture1D R8_UINT` de 4096 bytes, `rt64_texture_cache.cpp:1085`). En el dibujo, `createGPUTiles` pone `gpuTile.flags.rawTMEM = !textureReplaced && callTile.rawTMEM` (`rt64_framebuffer_renderer.cpp:337`) y el pixel shader decodifica en vivo con `sampleTMEM` (`TextureSampler.hlsli:103` → `TextureDecoder.hlsli:149-210`), que hace direccionado manual por bytes (`pixelAddress = texelInt.y*stride + ((texelInt.x<<shift)>>1)`, `implLoadTMEM` con swap de palabra en fila impar, `:16-25`, y máscara `0xFFF`/`0x7FF`).

**Camino tile-copy.** Si hay una región de framebuffer activa cuya dirección TMEM coincide (`FramebufferManager::checkTileCopyTMEM`, `rt64_framebuffer_manager.cpp:628`, con la condición `lineWidth` + `siz`/`fmt`) y `copyWithGPU` está activo, el tile se marca `tileCopyUsed` (`rt64_state.cpp:348-365`) y **no se sube ninguna textura**: `createGPUTiles` toma la textura del `TileCopy` del `FramebufferManager` (`rt64_framebuffer_renderer.cpp:282-300`, `flags.fromCopy=true`, `rawTMEM=false`) y el shader la muestrea como 2D normal. Es un camino GPU puro: no pasa por `shaderLibrary->framebufferCopies`.

**El descriptor.** Las dos familias de texturas comparten **un solo** `VkDescriptorSet`: `FramebufferRendererDescriptorTextureSet` declara un único binding (`gTMEM = gTextures`, `rt64_descriptor_sets.h:293-306`) y RT64 liga *el mismo set* como set 1 (`gTextures`, 2D) y como set 2 (`gTMEM`, 1D) — `rt64_framebuffer_renderer.cpp:628-629` y `:1321-1322`. Cada índice guarda **una sola** vista: la 2D decodificada si existe, si no la 1D TMEM (`:422-430` camino compacto, `:537-543` camino completo). Por construcción un slot nunca guarda las dos; el shader lee la que corresponde a su flag. El fallo solo puede venir de un desacuerdo flag ↔ vista (ver §2.3).

**Orden dentro de un workload (verificado, no supuesto).** `fullSync` valida los tiles (`rt64_state.cpp:823-915`) → por cada fbPair, `fullSyncFramebufferPairTiles` sube (`:1584`, que llama a `uploadTile`) → `renderAndSynchronize` hace `waitForGPUUploads()` y luego `createGPUTiles` (`:1337-1349`). Subida y dibujo usan el mismo flag `rawTMEM` del mismo workload: el desajuste subida-vs-dibujo que temía el informe 1.0-beta **no puede ocurrir dentro de un workload**. La evicción tampoco deja agujeros silenciosos: `evict` → `textureManager.removeHashes` (`rt64_state.cpp:1614-1616`), así que una textura expulsada se vuelve a subir si se necesita.

### 2.2 Veredicto por superficie

| Superficie en la captura | rawTMEM | tile-copy | Lo que decide |
|---|---|---|---|
| **Suelo** (planos grandes, rayas horizontales saturadas sobre negro) | **Encaja perfecto.** Un suelo que se repite con máscara/wrap es el caso de libro: p. ej. 64×64 RGBA16 con `line=128` → 8192 bytes > 4096 → rawTMEM por `requiresRawTMEM`. La firma de píxeles medida en 1.0-beta (mayoría casi cero con brillos dispersos) es bytes crudos leídos con stride equivocado, y mi re-chequeo independiente la confirma en las filas inferiores: celdas 690-921 con 57-82 % de píxeles casi negros y solo 2-15 % de píxeles brillantes saturados, frente al cielo/cascada que son saturados coherentes. | **No encaja.** El suelo es una textura cargada normal, no una región del framebuffer. Un tile-copy corrupto mostraría un trozo *reconocible* del frame real, no ruido de bytes. | `RT64: tiles:` con `rawTMEM > 0` y primer tile con `line` grande / `siz=2` (16-bit) en esa escena. |
| **HUD inferior-izquierdo** (fondo del orbe/barra: mitad rayas grises, mitad bloque multicolor) | Encaja si el fondo del HUD es una textura grande con máscara (o CI con TLUT y `line` grande). | **Encaja también.** El HUD es la superficie más sospechosa de muestrear un FB renderizado (p. ej. fondo copiado del frame). Es la única superficie donde tile-copy es un rival serio. | Si con el fix A (§3) el HUD se arregla pero el suelo no, o viceversa, se separan. El log `tileCopy` dirá si hay tile-copies en esa escena. |
| **Sprites pequeños** junto a la cascada (rectángulos pequeños con el mismo ruido) | **Encaja por el mecanismo espurio** (§2.3): un sprite pequeño no debería ser rawTMEM, pero la estimación inicial lo marca como tal y la corrección está capada. | Poco probable: un sprite pequeño no muestrea un FB. | Si el primer tile rawTMEM del log tiene `WxH` pequeño (p. ej. ≤ 32×32) con `line` grande, es el caso espurio. |

**Veredicto: rawTMEM primero, tile-copy segundo y solo para el HUD, MISS tercero.** Las rayas son estables por superficie (siempre el mismo suelo, el mismo HUD), no aleatorias por frame: eso apunta a una propiedad determinista por tile (el flag `rawTMEM`) y no a un fallo transitorio de caché.

### 2.3 El mecanismo espurio de los sprites pequeños (hallazgo principal de esta investigación)

En la validación inicial (`rt64_state.cpp:285-295`) el tamaño muestreado se estima por máscaras/clamps: si el tile no tiene clamp ni máscara, `sampleWidth`/`sampleHeight` quedan en `0xFFFF` (65535), y `requiresRawTMEM` con ese tamaño es casi siempre `true`. La corrección existe — recalcular con el rango real de coordenadas (`minTexcoord`/`maxTexcoord`, `rt64_state.cpp:826-880`) — **pero está capada por un `FIXME` explícito**:

```cpp
// rt64_state.cpp:893-905
if (callTile.rawTMEM) {
    // FIXME: A safety check to only do this on textures that were determined to be big ...
    const bool bigTextureCheck = (callTile.sampleWidth > 0x1000) || (callTile.sampleHeight > 0x1000);
    if (bigTextureCheck) {
        callTile.sampleWidth = maxTexcoord.x;
        callTile.sampleHeight = maxTexcoord.y;
        callTile.rawTMEM = TMEMHasher::requiresRawTMEM(callTile.loadTile, maxTexcoord.x, maxTexcoord.y);
    }
}
```

El guarda `bigTextureCheck` usa el tamaño *estimado* (que para un sprite sin máscara es `0xFFFF` > `0x1000`, así que en ese caso sí entra) — pero hay un segundo camino al fallo: si el seguimiento de coordenadas no registra el rango (p. ej. rects que no actualizan `minTexcoord`/`maxTexcoord`, que quedan en `INT_MAX`/`INT_MIN`), el código toma `min=INT_MIN, max=INT_MAX` (`:836-852`), y `requiresRawTMEM` con ese rango sigue dando `true` con `sampleWidth` truncado a `0xFFFF`. Resultado: **un sprite de 16×16 puede quedar clasificado rawTMEM para siempre**, subirse solo como TMEM 1D y muestrearse con `sampleTMEM` en vez de decodificarse. En un driver que maneje bien la 1D `R8_UINT` eso se seguiría viendo bien (el fallback es correcto, solo más lento); en Mali-G68, donde la lectura 1D cruda es justo el punto frágil, se ve como rayas. Este mecanismo explica los sprites pequeños sin necesitar un segundo bug.

Y para los suelos genuinamente grandes, el punto frágil es el mismo: `sampleTMEM` lee `Texture1D<uint>` con `TMEM.Load(int2(addr,0))` (`TextureDecoder.hlsli:24`) bajo *non-uniform indexing* + `UPDATE_AFTER_BIND`/`PARTIALLY_BOUND` (`plume_vulkan.cpp:4288-4306`), con un array compacto de 1024 en Mali (vendor `0x13B5` → `smallTextureArray = 1024`, `plume_vulkan.cpp:4320-4327`; `compactTextures` en `rt64_framebuffer_renderer.cpp:193-...`). El camino compacto está revisado y es correcto en código (slots por workload, dummy en overflow → blanco, no rayas; dedup Fix C), pero es el camino que más depende del driver para las 1D `R8_UINT`. Sin `game.log` no se puede distinguir «Mali lee mal la 1D» de «el tile está mal clasificado»; el fix A ataca lo segundo (lo que sí se puede probar sin teléfono) y el log del §4 distingue lo primero.

### 2.4 El tercer mecanismo: `useTexture()` MISS → índice 0

Si el hash no está en la caché, `TextureMap::use` devuelve `false` con `textureIndex = 0` (`rt64_texture_cache.cpp:291-300`) y el tile muestrea la textura 0 — una textura arbitraria, con el flag `rawTMEM` del tile intacto (`rt64_framebuffer_renderer.cpp:308-337`). Eso produciría exactamente rayas si la textura 0 es de otro tipo (2D leída como 1D o viceversa). Pero: el orden verificado en §2.1 y la pareja evict/removeHashes hacen que un MISS persistente sea improbable — solo quedaría un camino que saque una textura de la caché sin avisar a `hashSet`, y no se encontró ninguno en el camino de render (la única expulsión es `TextureMap::evict`, que sí avisa). El log 1.0-beta (`RT64: texture cache MISS for tile hash...`, `rt64_framebuffer_renderer.cpp:320-326`) lo confirma o lo niega en el teléfono; si no aparece, queda descartado. Nótese además que un MISS golpearía superficies arbitrarias (también hierba/roca, que se ven bien), no siempre las mismas tres.

### 2.5 Qué dice cada número de `RT64: tiles:`

Línea añadida en 1.0-beta (`rt64_state.cpp:918-964`, tras la validación, antes de las subidas):

```
RT64: tiles: %zu total, %u rawTMEM, %u tileCopy; first rawTMEM tile #%d fmt=%u siz=%u line=%u tmem=0x%03X %ux%u.
```

- `total` = `callTileCount` del workload — **ojo: incluye tiles inválidos** (`valid == false`), porque el bucle cuenta solo los válidos para `rawTMEM`/`tileCopy` pero el total es el tamaño del array. Si `total` es mucho mayor que `rawTMEM + tileCopy + normales`, parte son inválidos; no es un error, pero hay que leerlo así.
- `rawTMEM` = tiles válidos con `rawTMEM == true` *después* de la re-evaluación de §2.3. Es el contador clave.
- `tileCopy` = tiles válidos con `tileCopyUsed == true` (muestrean una copia GPU del framebuffer).
- `first rawTMEM tile #N fmt/siz/line/tmem/WxH` = parámetros del primer tile rawTMEM: `fmt` (0=RGBA, 2=CI, 3=IA…), `siz` (0=4b, 1=8b, 2=16b, 3=32b), `line` (ancho de fila TMEM en palabras de 64 bits), `tmem` (offset en TMEM), `WxH` (tamaño muestreado estimado). Regla de lectura: `line<<3 × (H-1) + ... > 4096` ⇒ rawTMEM legítimo por tamaño; `WxH` pequeño con `line` grande ⇒ caso espurio del §2.3.
- Rate-limit: solo los 5 primeros workloads con alguno + uno de cada 600 (`logged < 5 || logged % 600 == 0`). Para ver un workload concreto (la escena de la cascada) bastan los primeros 5; si la escena llega después, el heartbeat cada 600 lo sigue mostrando.
- Limitación conocida: si `rawTMEM == 0` y `tileCopy > 0`, la línea no detalla ningún tile-copy (no hay «first tileCopy»). Ver fix C en §3.

---

## 3. Decisión para la 1.1

### 3.1 Defaults: «Texturas seguras» sigue OFF; ningún cambio de defaults en sus palancas

| Opción | Default en 1.1 | Justificación |
|---|---|---|
| `sssv_safe_textures` («Texturas seguras (Mali)», `config.cpp:219-228`) | **OFF (sin cambio)** | §1: 3 de 4 palancas son no-op o irrelevantes frente a defaults; la única efectiva (copias FB) no toca rawTMEM ni tile-copy y cuesta efectos reales. Encenderlo por defecto (a) no curaría el suelo, (b) quitaría efectos visibles, (c) destruiría el valor diagnóstico del interruptor (ya no habría A/B). El interruptor se conserva como herramienta de diagnóstico, con su texto actual. |
| Copias de framebuffer | **Automático (sin cambio)** | En Mali-G68 el propio RT64 ya salta las copias 8/16-bit si el driver no las soporta (`rt64_native_target.cpp:71`); forzar OFF solo quitaría además las 32-bit. Si el log muestra `skipped FB copy` abundante, el driver ya está en ese caso y la opción es irrelevante. |
| Calidad de texturas (three-point) | **Original / OFF (sin cambio, ya es el default Android)** | `config.cpp:196-207`. Sin evidencia de que el filtrado cause rayas (§1). |
| Sprites 2D | **Original (sin cambio, ya es el default Android)** | `config.cpp:110-128`. |
| Filtrado de presentación | **Escalado de píxeles (sin cambio)** | Solo afecta al present final; Nearest queda como fallback manual. |
| «Modo seguro Mali» / «Modo previa» | Sin cambio (siguen como están) | No son parte de este problema; «Modo previa» ya incluye estas palancas + 1x para pantallas negras. |

**Coste de la decisión:** ninguno en rendimiento ni calidad — es *no* cambiar defaults que ya son los más seguros. El riesgo de decidir mal aquí sería encender el paquete y declarar las rayas «cubiertas» cuando el suelo seguiría igual; por eso se decide OFF con fix de código.

### 3.2 Fix recomendado (código, en orden)

**A. Clasificación rawTMEM por coordenadas reales para todos los tiles — el fix principal.**
Archivo: `upstream/lib/rt64/src/hle/rt64_state.cpp:893-905`. Quitar o relajar el guarda `bigTextureCheck` para que la re-evaluación con `maxTexcoord` se aplique a *todos* los tiles marcados rawTMEM, con la guarda de seguridad obvia: solo se limpia `rawTMEM` cuando el rango trackeado es finito (si `minTexcoord > maxTexcoord`, el rango falló y el tile se queda rawTMEM, como hoy). En la práctica: un tile cuyo rango real cabe en TMEM pasa al camino decodificado (que es el correcto y el que ya funciona bien en hierba/roca/cascada); un tile cuyo rango real sigue excediendo TMEM (suelos grandes de verdad) sigue rawTMEM, sin cambios. Es una corrección de clasificación, no un hack Mali, y es *upstreamable* (responde directamente al `FIXME` del código). Riesgo bajo: el único cambio de comportamiento es que tiles mal clasificados pasen a decodificarse — y la decodificación es el camino probado del resto del juego. No toca shaders, ni descriptores, ni el camino compacto.
*Efecto esperado:* sprites pequeños y HUD (si su rango real cabe) se arreglan; el suelo grande seguirá rawTMEM y dirá si el problema es la 1D en Mali o solo la clasificación.

**B. Un MISS de caché debe dibujar en blanco, no la textura 0 — fix defensivo compañero.**
Archivo: `upstream/lib/rt64/src/render/rt64_framebuffer_renderer.cpp:308-337` (`createGPUTiles`, rama normal). Cuando `useTexture()` devuelve `false`, hoy `textureIndex` queda en 0 y el tile muestrea una textura arbitraria (con el flag rawTMEM del tile, que puede no coincidir con lo que hay en el slot 0). Cambiarlo para que ese tile use el slot reservado en blanco (`dummyColorTarget`, el mismo que ya usa el camino compacto en overflow, `:409-437`) — o, como mínimo, forzar `gpuTile.flags.rawTMEM = false` y `textureIndex` al dummy. Coste: una superficie que antes mostraba basura pasaría a mostrarse en blanco (visiblemente «falta», no «corrupta»), y el log MISS de 1.0-beta seguiría delatando el caso. Riesgo bajo; no cambia ningún tile que hoy funcione.

**C. Completar el diagnóstico `RT64: tiles:` (log, sin cambiar render).**
Archivo: `upstream/lib/rt64/src/hle/rt64_state.cpp:918-964`. (i) Contar `total` solo sobre tiles válidos, o añadir el conteo de válidos, para que la línea no se malinterprete. (ii) Cuando `tileCopy > 0` y `rawTMEM == 0`, detallar el primer tile-copy (`fmt/siz/line/tmem/WxH` y su `tileCopyWidth/Height`) igual que hoy se detalla el primer rawTMEM — hoy esa rama imprime solo los contadores y el HUD quedaría sin diagnosticar si es tile-copy.

**No recomendado para la 1.1:**
- Forzar decodificación por CPU de los tiles *genuinamente* rawTMEM (suelos grandes) decodificando solo la ventana muestreada: es el paso siguiente (1.2), no este. Exige recalcular `sampleWidth/Height` a la ventana real y ajustar `tcScale`/`ulScale` para que el shader no muestree fuera de la ventana decodificada; sin probarlo en teléfono es fácil romper el suelo de otra manera. Hacerlo solo si, tras A+B+C, el log muestra `rawTMEM > 0` con rangos grandes *y* el suelo sigue rayado.
- Tocar `TextureDecodeCS`, el camino compacto o plume: la inspección no encontró bug ahí y el overflow ya dibuja en blanco, no rayas.
- Subir el array compacto de 1024 ni desactivar `compactTextures` en Mali: el límite viene del driver (`plume_vulkan.cpp:4303-4327`) y el desbordamiento ya está cubierto con dummy.

### 3.3 Qué cambia en la experiencia si A funciona

- Sprites pequeños y HUD (si eran espurios): se ven bien, sin coste (decodificar es el camino normal; el coste de CPU/GPU es el mismo que el de cualquier textura normal).
- Suelo grande: sin cambios con A solo — seguirá rawTMEM. Si el suelo se sigue viendo mal con A y el log confirma rawTMEM genuino, el problema es la lectura 1D `R8_UINT` en este driver y el fix es el de 1.2 (decodificar la ventana) o un workaround en el binding de la 1D.
- Rendimiento: A no añade trabajo por frame (la clasificación ya se hace; solo se aplica a más tiles). B y C no tienen coste medible.

---

## 4. Qué debe comprobar el usuario en el teléfono (1.1, misma escena que la captura de las 08:13)

**Escena:** el mismo sitio de la captura v0.4 — cascada, Eve visible, HUD inferior-izquierdo visible. Misma zona, misma hora de juego si puede ser. No cambiar de zona entre pruebas: las rayas son por tile, y cada zona tiene tiles distintos.

**Orden de pruebas (una variable cada vez, captura en cada paso):**

1. **Baseline — «Texturas seguras» OFF (como viene por defecto).** Jugar 10-20 s en la escena. Captura 1. Pasar `game.log` completo (`SSSVRecompiled/logs/game.log`).
2. **«Texturas seguras» ON** (Ajustes → Gráficos, en vivo, sin reiniciar). Esperar 5 s en la misma escena. Captura 2. ¿Qué cambió, superficie por superficie? (suelo / HUD / sprites, por separado).
3. **Si algo cambió con ON:** apagarla y aislar la palanca — primero solo «Copias de framebuffer: Desactivadas» (captura 3a), luego solo «Calidad de texturas: Original» (captura 3b). Si nada cambió con ON, saltar este paso.
4. **«Modo previa» ON** (control): si con previa se ve bien y con «Texturas seguras» no, la diferencia es resolución/MSAA/HDR, no las texturas.

**Qué buscar en `game.log` (buscar literalmente):**

| Línea | Qué significa | Lectura |
|---|---|---|
| `RT64: tiles: ... total, ... rawTMEM, ... tileCopy; first rawTMEM tile #... fmt=.. siz=.. line=.. tmem=0x... WxH` | El tipo de tile de la escena | `rawTMEM > 0` + `line` grande (p. ej. ≥ 64) + `WxH` grande ⇒ suelo rawTMEM legítimo. `WxH` pequeño (≤ 32) con `line` grande ⇒ caso espurio del §2.3 (el fix A lo cura). `tileCopy > 0` ⇒ hay HUD/sprites por copia de framebuffer. |
| `RT64: texture cache MISS for tile hash 0x...` | Un tile muestreó la textura 0 | Si aparece, anotar su `fmt/siz/line/WxH/rawTMEM`: es el tercer mecanismo (§2.4). Si no aparece en toda la sesión, MISS queda descartado. |
| `RT64: skipped FB copy from RAM siz=.. fmt=..` / `... to RAM ...` | Copias FB saltadas por falta de texel buffers 8/16-bit | Si aparece mucho, el driver ya salta esas copias y la palanca de copias es irrelevante (§1.2). |
| `No 8 or 16-bit storage texel buffers: ...` (al arrancar) | Lo mismo, a nivel de driver | Confirma el caso anterior desde el arranque. |
| `Texture arrays for this GPU: 1024.` / `... textures up to ...` (al arrancar) | Camino compacto activo en Mali | Debe decir 1024 (vendor `0x13B5`); si dice 8192, el camino compacto no está activo y cambia el análisis. |
| `RT64: compact textures overflowed in this workload: ...` | Más texturas que slots en un workload | Overflow ⇒ blanco, no rayas. Si aparece, anotarlo pero no es la causa de las rayas. |
| `[SSSV][MALI] texturas seguras ACTIVADAS / desactivadas` | Que el interruptor realmente se aplicó | Sin esta línea, la prueba 2 no es válida (la opción no llegó al render). |

**Qué captura mandar:** la captura 1 (baseline) y la 2 (con seguras ON) del *mismo encuadre* que la de las 08:13, más el `game.log` completo de esa sesión (no recortado: las líneas de arranque — texel buffers, texture arrays — importan tanto como las de tiles). Si el log es muy largo, al menos desde el arranque hasta 30 s después de la prueba 2.

**Criterio de éxito de la 1.1:** con el fix A, en baseline (seguras OFF) los sprites pequeños y el HUD se ven bien y el log muestra `rawTMEM` solo en tiles con `WxH` grande y `line` grande (suelo). El suelo grande puede seguir rayado — eso ya sería el trabajo de la 1.2, no un fallo de la 1.1.

---

## 5. Correcciones al informe 1.0-beta (para que la 1.1 no herede supuestos)

1. «Un tile-copy con copia saltada muestrea una textura nunca escrita» — **incorrecto como mecanismo de las rayas.** Las copias que se saltan por falta de texel buffers son las RDRAM↔GPU (`copyFromRAM`/`copyToNative`); los tile-copies son GPU puros y no pasan por ahí. Un tile-copy sin escribir daría una superficie con el contenido viejo del render target (coherente), no bytes crudos. El tile-copy sigue siendo hipótesis válida para el HUD, pero por su propio camino, no por las copias saltadas.
2. «Si las rayas desaparecen con Texturas seguras, el culpable es una de esas palancas» — **incompleto:** en defaults de Android el paquete solo cambia copias FB + present Nearest (§1.1); three-point y sprites ya estaban en su valor «seguro». Si las rayas desaparecen con ON, el culpable es casi seguro *copias FB* (o el present, que no puede ser) — y eso apuntaría al HUD/RDRAM, no al suelo.
3. `RT64: tiles: total` incluye tiles inválidos (§2.5). No invalida el diagnóstico, pero el fix C lo deja limpio.
4. Lo que 1.0-beta acertó y se mantiene: la firma de píxeles es bytes crudos (re-verificado aquí en las filas inferiores), el orden subida→`waitForGPUUploads()`→`createGPUTiles` descarta el desajuste intra-workload, y la evicción no deja MISS silenciosos.

## 6. Archivos y referencias

- Informe 1.0-beta: `~/workspace/sssv-recompilado-apk/TEXTURAS_MALI_1.0-beta.md`
- Parche 1.0-beta: `~/workspace/sssv-recompilado-apk/work/rt64_sssv_mali_textures_1.0-beta.patch`
- Este informe: `~/workspace/sssv-recompilado-apk/work/texturas_mali_1.1.md`
- Captura v0.4: `~/workspace/user/files/305723_2_s013.png`
- Código citado (rutas relativas a `upstream/lib/rt64/src/` salvo `upstream/src/...`):
  `common/rt64_tmem_hasher.h:200-208` · `hle/rt64_state.cpp:285-295,348-365,644-653,797,823-915,918-964,1025,1037-1039,1053-1061,1337-1349,1584,1614-1616` · `hle/rt64_rdp_tmem.cpp:19-77` · `render/rt64_texture_cache.cpp:291-300,331-378,1085,1125-1136,1214-1240` · `render/rt64_framebuffer_renderer.cpp:282-337,391-437,537-543,628-629,1321-1322` · `render/rt64_descriptor_sets.h:293-306` · `render/rt64_native_target.cpp:71-77,256-262` · `hle/rt64_framebuffer.cpp:94,134` · `hle/rt64_framebuffer_manager.cpp:628` · `common/rt64_emulator_configuration.cpp:14` · `render/rt64_shader_library.h:27` · `shaders/TextureSampler.hlsli:103,141-210,250-262` · `shaders/TextureDecoder.hlsli:16-25,149-210` · `contrib/plume/plume_vulkan.cpp:4288-4327,4593-4610` · `src/main/main.cpp:770-788,834-840,856-877,886,906-916` · `src/game/config.cpp:110-128,148-168,196-207,217-228`
