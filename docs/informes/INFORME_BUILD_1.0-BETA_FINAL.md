# INFORME BUILD 1.0-BETA FINAL — SSSV arm64 (sucesora de v0.4)

**Fecha:** 2026-12-05 · **APK USA:** `SSSV-arm64-1.0-beta.apk` · **APK EU:** `SSSV-arm64-EU-1.0-beta.apk`
**Paquete:** `com.cristhiantey.sssvrecompiled` (sin cambiar) · **versionCode 10 / versionName 1.0-beta**
**Nombre visible:** «SSSV arm64» · **Teléfono objetivo:** Motorola Edge 40 Neo (Dimensity 7030, Mali-G68 MC4, Vulkan del sistema, sin Turnip, sin root)
**ROMs del usuario (no van dentro del APK):** USA 1.0 SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b` · EU SHA-1 `23710541bb3394072740b0f0236a7cb1a7d41531`

## 1. Resultado — los dos APK verificados por mí en disco

| Comprobación | USA | EU |
|---|---|---|
| Archivo | `~/workspace/your_files/SSSV-arm64-1.0-beta.apk` | `~/workspace/your_files/SSSV-arm64-EU-1.0-beta.apk` |
| Tamaño | 45.413.915 bytes | 45.430.299 bytes |
| SHA-256 | `4aa7ba9c0cbcf48506270eec39697d3f893555701ef6faecd71930c4e355da9b` | `aa5e74705ac46c4a5cc2940d2d0b9128ae1b0f7fdbb7a2ab25de1d2d3acc9f36` |
| `aapt2 dump badging` | code 10 / 1.0-beta, solo `arm64-v8a`, minSdk 30 / target 36, label «SSSV arm64», MainActivity lanzable | igual, code 10 / 1.0-beta, solo `arm64-v8a`, label «SSSV arm64» |
| `apksigner verify` | v3 scheme true, 1 firmante (debug) | v3 scheme true, 1 firmante (debug) |
| `zipalign -c -P 16 4` | OK | OK |
| ROM dentro | 0 `.z64`/`.n64`/`.v64` | 0 |
| Turnip/PanVK | 0 restos | 0 restos |
| Marca de agua | «Cristhian Tey» en `classes.dex` | «Cristhian Tey» en `classes.dex` |
| `libSssvRecomp.so` | con `sssv_safe_textures`, `[SSSV][FPS]`, `[SSSV][BOOT]`, `sssv.n64.us.1.0` | 15.901.336 bytes, con `sssv.n64.eu.1.0`, sin rastro de `sssv.n64.us.1.0` |

Build principal: `.so` rebuild incremental BUILD_EXIT=0 (`work/logs/27_cmake_build_10beta_textures.log`), strip a `work/build/apk-libs/arm64-v8a/`, empaquetado PACKAGE_OK (`work/logs/28_package_apk_1_0_beta.log`, script `android-port/build/package_apk_sssv_1.0-beta.sh`, code 10). Sin Gradle. Los dos APK comparten paquete: instalar uno sustituye al otro; los guardados no chocan (nombres distintos por `game_id`).

## 2. Qué es «desde cero e independiente» — honestidad

- **Sí se reconstruyó como app propia:** launcher, ajustes morados, controles táctiles con SVG originales, logo nuevo, marca de agua, empaquetado y versionado propios, sin depender de la UI del donante.
- **El motor NO se reescribió desde cero:** el núcleo sigue siendo el juego recompilado con N64Recomp + RT64 + SDL2 (upstream SSSV Recompiled), como en v0.1–v0.4. Reescribirlo en un turno es imposible; decir lo contrario sería mentir.
- Paquete mantenido a propósito: cambiarlo rompería la instalación encima de v0.4 y los guardados.

## 3. Texturas — diagnóstico de la captura v0.4

Captura `~/workspace/user/files/305723_2_s013.png`: el juego ya renderiza (terreno verde, cascada, Eve, HUD), pero hay rayas horizontales largas de color saturado sobre negro en planos de suelo, fondo del HUD y algunos sprites. Análisis a nivel de píxel: no es paleta CI equivocada (daría colores coherentes) ni textura ausente (daría blanco). Es la firma de **bytes crudos de TMEM leídos con formato/stride equivocado** — un búfer 1D interpretado como textura 2D RGBA. Dos caminos posibles en código: tiles rawTMEM (muestreo directo de TMEM; p. ej. suelo 64×64 RGBA16 con `line=128` → 8192 > 4096 bytes TMEM) y tile-copies (copia de framebuffer como textura, que en Mali puede saltarse sin texel buffers 8/16 bits). Descartados por código: paleta, textura ausente, overflow del array compacto 1024, desajuste subida/dibujo en el mismo workload.

**Fix aplicado (no verificado en teléfono):** nueva opción real «Texturas seguras (Mali)» (`sssv_safe_textures`, default apagado) en Ajustes → Gráficos: copias FB desactivadas, three-point off, filtrado cercano, sprites originales, en vivo, sin tocar resolución/MSAA/HDR. Además log rate-limited cuando `useTexture()` falla y resumen por workload en `game.log`: `RT64: tiles: … total, … rawTMEM, … tileCopy; first rawTMEM tile #… fmt/siz/line/tmem` — esa línea decide en el teléfono si el culpable es rawTMEM o tile-copy. Parche `work/rt64_sssv_mali_textures_1.0-beta.patch` (5 archivos, 240 líneas). Informe: `TEXTURAS_MALI_1.0-beta.md`. No se subió resolución para tapar el fallo.

## 4. FPS reales y carga — cableado, sin medir en teléfono

- **FPS 20 / 30 / 50 / 60 (+ tasas de pantalla):** 50 = Manual 50 (EU PAL), 60 = Manual 60 (USA NTSC), 30 = Original (`targetRate=0`). Cadena verificada: `graphics.json` → `rt64_render_context.cpp` → `UserConfiguration.refreshRate` → `workload_queue.cpp` (`targetRate`). Bug corregido: `applyFrameRate` hacía `fps <= 30 → Original`, así que 20 caía en Original (~30); ahora solo 30 → Original.
- **VSync real:** interruptor en Ajustes → Gráficos y en pausa (BOOL=2 en `nativeSetOption`), FIFO/IMMEDIATE con recreación de swapchain, por defecto on.
- **Contador FPS real:** cuenta presents de RT64 (ventana 1 s), overlay opcional arriba a la izquierda + log `[SSSV][FPS] …` cada 5 s en `game.log`. Limitación: el hilo VI está fijado a 60 Hz, así que PAL 50 es ritmo de presents, no de lógica; VI a 50 Hz queda para después.
- **Carga:** música del launcher (WAV 21,7 MB) ahora se decodifica en hilo aparte en paralelo; validación ROM con caché (`.rom_validated`: antes 3 hasheos XXH3 por arranque, ahora se salta si tamaño+mtime coinciden; cualquier cambio revalida); copia de assets sin reescribir ~30 MB si el destino tiene el mismo tamaño. Caché persistente de shaders NO hecha: RT64 solo en memoria, sin `VkPipelineCache` en plume.
- **Números honestos:** no hay medición antes/después en teléfono y no se afirma «más rápido» sin medir. Instrumentación `[SSSV][BOOT]` en `game.log` para medirlo allí. Informe: `FPS_Y_CARGA_1.0-beta.md` (12 archivos tocados, checklist de 12 puntos).

## 5. ROM EU — corregido por completo en disco, sin probar en teléfono

N64Recomp EU exit 0, 1.821 funciones. Completado en este ciclo:
- **Datasyms EU 11.010/11.010, 0 sin mapear** (`n64recomp-eu/sssv.eu.datasyms.toml`); críticos de parches 129/129 con 0 de baja confianza; 36 de baja confianza restantes, ninguna crítica. Corrección: base EU de ovl1-bss es `0x80304360 (+0x1500)`, no +0x1000.
- **`sssv.eu.yaml` validado con splat 0.50.1:** `splat split` exit 0, cobertura 100% del ROM.
- **Patches EU:** N64Recomp exit 0, 576 funciones; 3 literales adaptados; segment1 sin cambios.
- **Hooks 2/2 confirmados:** `dma_read` EU `0x80129290`, colisión EU `0x802B75EC` (trophy hitbox `0x803AD423`).
- **GameEntry EU:** rom_hash `0x9113E8C8669617A4`, internal_name `Silicon Valley`, game_id `sssv.n64.eu.1.0`, Eep4k, tasa manual por defecto **50 Hz (PAL)**.
- Build nativo CMake NDK r28c (~16 min) + APK EU separado (unificado chocaría: mismo entrypoint, distinto rom_hash).
- Informe: `work/rea-eu-100/INFORME_EU_1_0_BETA.md`. Pendientes menores: 11 pairings overlay1 sin renombrar (no necesarios), 108 funciones de baja confianza heredadas de syms v2.

**No se afirma que EU funciona:** compila y el APK está verificado en disco, pero render, menús en español, guardado y FPS solo se confirman cuando el usuario cargue su ROM Europa y pase el `game.log`.

## 6. Botones táctiles animados, logo y ajustes morados

- **SVG originales** (nada de Nintendo ni del donante): A = cohete, B = planeta con anillo, Z = cometa en zigzag, L/R = alas orbitales, C = chevrones de nave, START = play en anillo, menú = 3 barras de acoplamiento, stick = planeta con órbitas N/E/S/O. 13 SVG en `android-port/svg-sources/`, 13 VectorDrawable en `res/drawable/ic_sssv_*.xml`, trazado Canvas en `drawIcon()` de `TouchControlsView.java`. Al pulsar crece ~10% con halo fucsia, al soltar vuelve (~90 ms); stick +5% al moverse. Letra pequeña conservada bajo el icono. ✎ y 💾 ya no son emoji.
- Conservado: multitouch por pointerId, editor de layout y guardado en `touch_layout.json`, botón A grande + pista en menús (v0.4). **Deadzone 5% ahora aplicada de verdad** en `moveStick()` (en v0.4 estaba documentada pero sin aplicar).
- **Logo nuevo** basado en el anterior: cabeza geométrica amarilla de Eve con gafas moradas, antenas, anillo orbital, estrellas, texto «SSSV» + «arm64». Máster `svg-sources/sssv_logo_1_0_beta.svg`, generador `generate_logo_1_0_beta.py`. Todas las densidades + adaptativo. Revisado visualmente.
- **Ajustes morados:** fondo `#150826`/`#1E0B33`, principal `#8B5CF6`, fucsia `#E879F9`, tarjetas `#2A1650`, cero naranja. Tarjetas con fade + subida escalonada (70 ms), rebote al elegir preset/FPS, switches/sliders morados, pie «Cristhian Tey · SSSV arm64 · 1.0-beta». Todas las opciones de antes con la misma lógica. Verificación UI: `javac` 17 OK, `aapt2 compile` OK (32 recursos). Resumen: `android-port/UI_1_0_BETA.md`.
- **Marca de agua «Cristhian Tey»:** discreta en menú/título, solo con controles ocultos, abajo centrada, 12sp, ~35% — nunca sobre HUD ni gameplay. Verificada en `classes.dex` de los dos APK.

## 7. Para GitHub 1.0-beta

Carpeta `~/workspace/sssv-recompilado-apk/github-1.0-beta/`: `README.md` (español, ROMs aceptadas con hashes, instalación, controles, ajustes, estado honesto), `.gitignore` (ROMs, keystores, APKs en el árbol, logs, carpetas de usuario), `PARA_GITHUB.md` (qué sube el usuario, qué no debe subir nunca, tag `v1.0-beta`, carpeta `SSSV-arm64`).
**No se subió nada:** la sube el usuario desde su cuenta cristhiantey; la conexión vinculada no puede crear releases ni adjuntar binarios. Los 2 APK van como assets de la release, no commiteados. Regla de versionado: la 1.0 final será versionCode 11 o superior, nunca reutilizar el 10.

## 8. Qué probar el usuario en el Edge 40 Neo

1. Instalar `SSSV-arm64-1.0-beta.apk` encima de v0.4 (guardados se conservan). Probar que el icono es «SSSV arm64» (Eve amarilla + anillo).
2. Entrar con el botón A grande o tocando «Start Game». En el mismo sitio de la captura v0.4, mirar si las rayas multicolor siguen; pasar `game.log` y buscar `RT64: tiles:`.
3. Activar «Texturas seguras (Mali)» y ver qué rayas desaparecen (suelo/HUD/sprites por separado).
4. FPS: activar «Mostrar FPS en pantalla», probar 60 / 30 / 50 / 20 y VSync on/off desde pausa; leer `[SSSV][FPS]` y `[SSSV][BOOT]` en el log.
5. Botones: cada icono crece y brilla en fucsia al pulsar; stick con deadzone 5% (empujones mínimos no mueven a Eve); editor ✎ (mover/redimensionar, persiste).
6. Ajustes morados: cada ajuste se guarda; marca de agua visible en menús y ausente en gameplay.
7. **EU (APK separado, sustituye al USA al instalarlo):** cargar el ROM Europa legítimo, comprobar menús en español, 50 FPS, guardado; pasar `game.log`.
