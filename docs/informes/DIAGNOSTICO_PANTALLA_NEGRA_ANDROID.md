# DIAGNÓSTICO — Pantalla negra tras START en SSSV Android v0.1

**Fecha:** 2026-12-05 (São Paulo)
**APK:** `SpaceStationSiliconValley-Mali-v0.1.apk` (`com.cristhiantey.sssvrecompiled`, versionCode 1)
**Teléfono:** Motorola Edge 40 Neo, Dimensity 7030, Mali-G68 MC4, solo Vulkan del sistema
**Reporte del usuario (2026-12-04 23:13):** la app abre, el menú se ve, los controles táctiles se ven
perfectos (stick, A/B, C, L/R/Z, START), pero al pulsar START la pantalla se queda en NEGRO.
**Limitación:** no hay `game.log` del usuario en el entorno. Sin ese log, la hipótesis (a) y la (b)
no se pueden separar con certeza: este informe deja el trazado exacto y las pruebas que las distinguen.

---

## 0. Veredicto en una frase

La pantalla negra **no es un cambio de superficie ni un crash**: launcher y juego comparten la misma
ventana SDL, el mismo contexto RT64 y el mismo swapchain Vulkan desde el arranque, y un crash nativo
cerraría la app en vez de dejarla en negro. Lo más probable es **(b): el juego arrancó (o intentó
arrancar) pero RT64 presenta frames negros** — el juego envía workloads cuyo framebuffer presentado
está vacío, o sus display lists S2DEX no producen nada visible en este Mali. La segunda posibilidad
es **(a): el hilo del juego se atascó antes de producir su primer frame presentable**. Y hay una
corrección previa importante: **en el launcher RmlUi, el botón START no inicia el juego** — ver §1.

---

## 1. Qué pasa exactamente al pulsar START (trazado)

### 1.1 El botón START del overlay no es "aceptar" en el launcher

`TouchControlsView.java` — el botón START es `BUTTON_START = 6` → `nativeSetButton(6, …)` →
`SDL_JoystickSetVirtualButton(..., SDL_CONTROLLER_BUTTON_START, ...)`
(`host/src/android/touch_controls.cpp`).

En el launcher RmlUi, ese botón está mapeado a **APPLY_MENU**, no a ACCEPT_MENU
(`lib/RecompFrontend/recompinput/src/input_mapping.cpp:60`):

| Acción de menú | Mando (defecto) | Tecla SDL |
|---|---|---|
| ACCEPT_MENU (activar la opción enfocada) | **A / SOUTH** | `SDLK_RETURN` |
| APPLY_MENU | Y / NORTH **o START** | `SDLK_f` |
| BACK_MENU | B / WEST | `SDLK_F15` |
| TOGGLE_MENU | BACK (☰) | `SDLK_ESCAPE` |

`cont_button_to_key()` (`recompui/src/base/ui_state.cpp:583`) convierte START en `SDLK_f`, que RmlUi
recibe como una tecla sin efecto en la pantalla del launcher (`MenuAction::Apply` no tiene ningún
manejador en `ui_state.cpp`). **Pulsar START en el launcher RmlUi no hace nada: ni inicia el juego
ni puede poner la pantalla en negro.**

El juego se inicia con **A** (la opción "Start Game" tiene el foco primario,
`ui_launcher.cpp:450-463`: `set_as_primary_focus(true)`) o tocando "Start Game" en pantalla
(el toque atraviesa el overlay porque este está oculto mientras el launcher captura el input, §1.3).

### 1.2 Lo que SÍ inicia el juego (A / toque en "Start Game")

1. `GameOptionsMenu` → `recomp::start_game(game_id, {})` (`ui_launcher.cpp:463`)
   → solo pone `game_status = Running` y notifica (`librecomp/src/recomp.cpp:538`).
2. En el mismo callback: `recompui::hide_all_contexts()` — el launcher RmlUi desaparece.
3. El hilo del juego (`recomp::start`, `recomp.cpp:795`, hilo "Game Start Thread") despierta en
   `wait_for_game_started()` → `recomp::load_stored_rom()` → `init()` (overlays, DMA inicial de 1 MB,
   variables IPL3) → `init_heap()` → `init_saving()` (Eep4k) → `game_entry.entrypoint`
   (`recomp_entrypoint`, entrypoint `0x80125900`). El código recompilado del juego empieza a correr.
4. El juego llama a `osViSetMode` / `osViSwapBuffer` y envía tareas gráficas RSP → el hilo GFX
   (`gfx_thread_func`, `ultramodern/src/events.cpp:337`) las procesa con
   `RT64Context::send_dl()` → `app->processDisplayLists(...)` → RT64 presenta.

### 1.3 Los controles táctiles y el menú no pueden verse a la vez

`nativeGetState()` (`touch_controls.cpp`) devuelve `visible = 0` mientras
`recompui::is_context_capturing_input()` sea verdadero. El contexto del launcher se crea con
`captures_input = true` por defecto (`recompui/src/core/ui_context.cpp:45`), así que **mientras el
launcher RmlUi está visible, el overlay está oculto**: solo dibuja la marca de agua
" Cristhian Tey" (`TouchControlsView.onDraw`, `hidden == true`) y los toques pasan a la ventana SDL.

El reporte dice que el menú se veía **y** que los controles se veían perfectos. Esas dos cosas son
incompatibles si el menú era el launcher RmlUi. La lectura coherente con el código es que el usuario
ya estaba **dentro del juego** (pantalla de título del juego, "PRESS START"): ahí ningún contexto
RmlUi captura el input, los controles SÍ se ven, y START es el botón START de la N64, que hace
avanzar del título al menú principal del juego. Es decir, hay dos reconstrucciones posibles del
reporte, y ambas acaban en el mismo punto técnico (§2):

- **Reconstrucción 1 — START = "entrar al juego":** el usuario inició el juego con A/toque desde el
  launcher; el launcher desapareció y **las primeras escenas del juego (disclaimer/título) salieron
  negras**. El "START" del reporte es el gesto de entrar, no el botón exacto.
- **Reconstrucción 2 — START en la pantalla de título del juego:** el título se veía (con controles
  visibles, como reporta el usuario) y al pulsar START la transición título → menú principal del
  juego salió negra.

En ambos casos el fallo está **después de `start_game`**, en el primer dibujo del juego, no en el
launcher. La reconstrucción 2 encaja mejor con el detalle de los controles visibles.

> Nota al margen: `--start` (que `GameActivity.getArguments()` pasa) **no** salta el launcher.
> El glue solo lo usa en `sssv_android_select_rom_if_any()` para decidir si la falta de ROM es fatal.
> El comentario de `GameActivity` ("MainActivity is the launcher: straight into the game") es
> engañoso: el launcher RmlUi aparece siempre. No es la causa del negro, pero conviene corregirlo.

### 1.4 Qué NO cambia al pulsar START

- **No hay cambio de superficie/ventana ni de contexto Vulkan.** El contexto RT64 se crea **una sola
  vez** al arrancar, en el hilo GFX (`gfx_thread_func` → `create_render_context`, antes de que se
  muestre el launcher). Launcher (modelo 3D `launcher_intro.glb` + RmlUi) y juego usan la **misma**
  ventana SDL (`SDL_CreateWindow(..., SDL_WINDOW_VULKAN, ...)` en `create_window()`,
  `upstream/src/main/main.cpp:138`), el **mismo** contexto RT64 y el **mismo** swapchain.
- **No hay recreación del swapchain.** `VulkanSwapChain::updateAndroidSurface()`
  (`plume_vulkan.cpp:2749`) solo recrea la superficie si cambia el puntero `ANativeWindow`
  (fondo/rotación). Pulsar START no lo cambia. `resize()` solo se dispara por cambio de tamaño.
- **No hay cambio de orientación.** `GameActivity` es `sensorLandscape` con `configChanges` completo
  (sin reinicio de actividad al rotar). El launcher ya se veía en landscape.
- **Pausa/fondo no interviene.** `GameActivity.onPause()` solo pausa los sensores del giroscopio;
  SDLActivity gestiona la pausa. START no pasa por ahí.

---

## 2. Por qué la pantalla se queda en NEGRO y no congelada en el menú

El modelo de presentación es la clave (`ultramodern/src/events.cpp`, `rt64_state.cpp`,
`main.cpp:1046` usa `PresentationMode::PresentEarly`):

**Antes de que el juego arranque** (launcher visible), el hilo VI corre a 60 Hz y en cada tick:
1. `set_dummy_vi()` (framebuffer ficticio `0x80700000`, 320×240 16 bits) + `DummyWorkloadAction`
   → `RT64Context::send_dummy_workload()` (un `fillRect` sobre ese framebuffer).
2. `ScreenUpdateAction` → `update_screen()` → `app->updateScreen()`.
3. Al completarse el workload, RT64 presenta (early present) **y el `draw_hook` de RmlUi
   (`ui_state.cpp:649`) dibuja el launcher encima**. Por eso el menú se ve: RT64 ya dibuja en este Mali.

**Después de `start_game`**, el hilo VI **deja de enviar dummy workloads**. A partir de ahí solo hay
present si el juego envía un display list cuyo color image coincida con un VI del historial
(`State::updateScreen`, early present al final del workload; `updateScreen(newVI, false)` con
`PresentEarly` no presenta nada por sí mismo).

Consecuencias directas para el diagnóstico:

- Si el hilo del juego **se atascara antes de enviar su primer display list**, no habría ningún
  present nuevo y la pantalla se quedaría **congelada en el último frame del launcher**, no negra.
  El usuario reporta negro, así que el juego **sí llegó a presentar al menos un frame negro**, o
  presenta frames negros continuamente.
- Un frame presentado es negro cuando el framebuffer del VI está vacío: RDRAM se reserva con `mmap`
  (páginas a cero) y el juego nunca escribió nada visible en el framebuffer que el VI señala, o
  RT64 no dibujó nada en él.
- **Un crash nativo queda descartado como causa del negro persistente:** el crash handler de
  `android_main.cpp` escribe `*** Crash: signal N …` + backtrace en `game.log` y **re-lanza la
  señal** → el proceso `:game` muere → la app se cierra (vuelta a `MainActivity` o al inicio del
  sistema), no se queda en negro. Si la app se cerró sola, es un crash; si sigue abierta en negro,
  no lo es.

---

## 3. Hipótesis

### H1 — PRINCIPAL: el juego arrancó, pero RT64 presenta frames negros (b)

El hilo del juego corre y envía workloads, pero nada visible llega al swapchain. Sub-hipótesis:

**H1a. Microcódigo no reconocido → fallback F3DEX por defecto.**
`RT64CompatContext::send_dl()` (`main.cpp:580`) llama a `maybe_apply_unknown_ucode_fallback()` antes
de cada tarea gráfica. Si el nombre del ucode leído de RDRAM no contiene `F3DEX`, `S2D` ni `S2DEX`,
el fallback es `None`… y el código lo convierte en **F3DEX** (`main.cpp:643-646`, comentario:
"default Unknown ucode path to F3DEX for SSSV"). SSSV usa **S2DEX** (título, menús, cinemáticas,
HUD). Si el nombre del ucode no se lee bien, sus display lists S2DEX se parsean como F3DEX y no
dibujan nada (o basura). El parseo de un GBI desconocido no crashea: simplemente no dibuja.
- *Evidencia en el log:* con `SSSV_TRACE_UCODE=1`, líneas
  `[SSSV][UCODE][TASK_FALLBACK] task_ucode=0x… read_name="…" chosen=F3DEX`.
  `read_name` vacío o sin `S2DEX` + `chosen=F3DEX` confirma H1a.

**H1b. S2DEX reconocido, pero sus dibujos no producen nada visible en Mali.**
El camino S2DEX existe en este pin de RT64 (`rt64_gbi_s2dex.cpp/.h`, instancias `S2DEX 1.03–1.07`
en `rt64_gbi.cpp:136-139`), pero no está probado en el G68. Candidatos concretos dentro de H1b:
- **Sprites 2D (título y menús son Sprite2D):** la opción propia `sssv_2d_sprite_upscaling`
  (defecto **Upscaled**, `src/game/config.cpp:23-61`) usa el camino de sprites de alta resolución
  de RT64; si ese camino falla en Mali, título/menú salen negros mientras el 3D funcionaría.
- **Copias framebuffer ↔ RDRAM saltadas (respaldo M5):** si el driver no tiene texel buffers de
  8/16 bits, RT64 salta las copias y el log dice
  `No 8 or 16-bit storage texel buffers: framebuffer copies to and from RDRAM are skipped`.
  Las escenas que se componen por copia (típico en menús 2D) saldrían negras o incompletas.
- **Pipelines/shaders:** `RT64: failed to create pipeline…` / `failed to create ubershader
  pipeline…` en el log. El camino ND sin dual-source está compilado, pero si el driver miente
  sobre `dualSourceBlending`, el blend sale roto.
- *Evidencia en el log:* `chosen=S2DEX` en las líneas UCODE **y** a pesar de ello negro, más
  alguna de las líneas de arriba.

**H1c. El juego dibuja, pero el VI apunta a otro framebuffer.**
El juego nunca llama a `osViSwapBuffer` con el framebuffer que dibujó, o el modo VI no es visible
(`newVI.visible()` falso). RT64 presentaría entonces un framebuffer vacío (negro) aunque los
display lists se procesen bien. Menos probable que H1a/H1b, pero indistinguible sin log.

### H2 — El hilo del juego se atascó o murió silenciosamente antes del primer frame (a)

Posibles puntos de atasco: `load_stored_rom()` (si el ROM almacenado no abre, sale un diálogo
`SDL_ShowSimpleMessageBox` "Error opening stored ROM!" — **visible, no negro** — así que un fallo
aquí no explica el reporte salvo que el diálogo no se muestre); `init()` (overlays/DMA); la
entrada del juego esperando un evento que nunca llega (p. ej., VI/AI); o un bucle infinito en el
código recompilado.
- *Cómo distinguirla de H1:* si la pantalla quedara **congelada en el menú** sería H2 casi seguro;
  como el reporte es **negro**, H2 solo encaja si el juego presentó un frame negro (p. ej., un
  workload que solo limpia) y luego se atascó. En el log, H2 se ve como: el log se corta justo
  después de `start_game` / `[Recomp] Starting` sin líneas `[SSSV][UCODE]…` y sin display lists,
  o sin avance del audio.
- *Discriminador en el teléfono:* **¿suena el juego?** Si hay música/efectos del juego, el hilo
  del juego está vivo (apoya H1). Si hay silencio total y ningún botón responde, apoya H2.

### H3 — La superficie Android quedó negra / dispositivo Vulkan perdido (c)

Descartada como causa principal (§1.4): nada en la transición START recrea la superficie, y el
launcher ya presentaba bien por esa misma superficie. Solo encajaría si el primer frame del juego
disparara un `VK_ERROR_DEVICE_LOST` (p. ej., un trabajo de GPU que tarda demasiado en el G68).
- *Evidencia en el log:* `The Vulkan device was lost (…)` (lo escribe `reportDeviceLost`,
  `plume_vulkan.cpp:2289`) y `plume::isAndroidDeviceLost() == true` → el overlay mostraría el
  diálogo **"Error de la GPU"** (`GameActivity.onDeviceLost()`). Si el usuario ve ese diálogo,
  es H3 y no H1. Si no lo ve, no es H3.

### H4 — El usuario solo pulsó START en el launcher (problema de UX, no de render)

Si lo único que hizo fue pulsar START en el launcher RmlUi, el comportamiento esperado por el
código es **que no pase nada** (el menú sigue visible, §1.1), no una pantalla negra. Si el reporte
literal es "START en el launcher → negro", falta un paso en la descripción (A, toque, o el juego
ya estaba en el título). En cualquier caso hay un defecto de UX real: nada en el launcher dice
que START no inicia el juego, y el botón START del overlay es un callejón sin salida ahí.

---

## 4. Cómo distinguirlas en el teléfono (qué pedir al usuario)

Sin `game.log` no se puede cerrar el diagnóstico. El log está en
**`SSSVRecompiled/logs/game.log`** (se envía desde la pantalla de inicio → "Informe").
Antes de pedirlo, estas 5 preguntas separan las hipótesis sin tocar código:

| # | Pregunta / prueba | Si SÍ | Si NO |
|---|---|---|---|
| 1 | ¿La app **sigue abierta en negro** o se cerró / volvió al inicio? | Sigue: H1 o H2 | Se cerró: crash (buscar `*** Crash: signal` en el log) |
| 2 | ¿Se oye **música o sonido del juego** en negro? | Hilo del juego vivo → H1 | Silencio → H2 |
| 3 | ¿Se ven los **controles táctiles sobre el negro**? ¿Responde ☰ (pausa) o A? | Controles visibles = `start_game` ocurrió, contextos ocultos → H1 | Solo marca "Cristhian Tey" abajo = el launcher sigue capturando el input → el juego no arrancó (H4/H2) |
| 4 | ¿Aparece el diálogo **"Error de la GPU"**? | H3 (dispositivo perdido) | No es H3 |
| 5 | Al pulsar **A** (no START) sobre "Start Game" en el launcher, ¿entra al juego? | El inicio funciona; el negro es del primer frame del juego (H1) | Ni con A entra: el problema es anterior (H2/H4) |

**Líneas que buscar en `game.log`** (en orden de aparición esperada):

| Línea | Qué significa |
|---|---|
| `[android] data dir: … (rom: …, start: 1)` | El glue recibió `--data/--rom/--start` |
| `[android] ROM stored: …` | El ROM pasó `select_rom` (hash correcto) |
| `[CellenseresSDK] main: create_render_context ready cast_rt64=yes … device=set` | El contexto RT64 se creó bien |
| `[Recomp] Starting` | El hilo del juego arrancó |
| `Error opening stored ROM!` | `load_stored_rom` falló (debería venir con diálogo visible) |
| `[SSSV][UCODE][TASK_FALLBACK] … read_name="…" chosen=F3DEX/S2DEX` (solo con `SSSV_TRACE_UCODE=1`) | **La línea decisiva**: qué microcódigo cree RT64 que usa el juego |
| `RT64: failed to create pipeline…` / `failed to create ubershader pipeline…` | Shaders/pipelines rechazados por el driver Mali |
| `RT64: compact textures overflowed in this workload…` | Fix A/C: texturas de más (zonas en blanco, no negro total) |
| `No 8 or 16-bit storage texel buffers…` | Copias FB↔RDRAM saltadas (H1b) |
| `The Vulkan device was lost (…)` | H3 |
| `*** Crash: signal N (…) at address …, thread "…"` + backtrace | Crash nativo (la app debería haberse cerrado) |
| El log **se corta** tras `[Recomp] Starting` sin líneas UCODE | H2 (atasco antes del primer display list) |

**Pruebas rápidas (sin recompilar), en este orden:**
1. Entrar al juego con **A** o tocando "Start Game" (no con START) y describir qué se ve.
2. En el launcher → Graphics → **2D Sprite Upscaling: Original** (en vez de Upscaled) y reintentar.
   Si el título/menú aparece, es H1b (camino de sprites).
3. Preset **Fluido** (480p, sin MSAA) y reintentar (descarta presión de GPU/shaders).
4. Repetir con `SSSV_TRACE_UCODE=1` y enviar el `game.log` completo.

---

## 5. Fixes concretos propuestos

| # | Fix | Para qué hipótesis | Notas |
|---|---|---|---|
| F1 | **Pedir el `game.log` (+ `SSSV_TRACE_UCODE=1`) antes de tocar código.** Es el único dato que separa H1a de H1b de H2. | Todas | El log ya existe y se envía desde la app; no requiere build. |
| F2 | Si `chosen=F3DEX` con `read_name` vacío o sin S2DEX: revisar `get_unknown_gbi_fallback()` / `read_ucode_name()` (`main.cpp:484-513`). SSSV usa S2DEX; el default a F3DEX ("default Unknown ucode path to F3DEX for SSSV", `main.cpp:643`) es una decisión heredada de `lib_modified` que puede estar mal para este juego. Probar fallback S2DEX cuando el nombre no se reconoce, o al menos loguear un warning visible. | H1a | No cambiar a ciegas: confirmar primero con el log qué ucode envía el juego. |
| F3 | Si el negro es solo título/menú (sprites 2D): poner `sssv_2d_sprite_upscaling` en **Original** por defecto en Android (`config.cpp:51-61`, `main.cpp:612-622`), o al menos documentarlo como primer ajuste. | H1b | Prueba F2 de §4 sin recompilar. |
| F4 | Si hay `failed to create pipeline` / device lost en el primer frame del juego: forzar el reintento sin HDR/MSAA antes del primer present del juego (el reintento existe en el parche Mali pero no está probado), y/o bajar a Fluido por defecto en G68 (ya es el default: 480p 2x sin MSAA). | H1b / H3 | Verificar en el log si el fallo es de pipeline o de dispositivo perdido. |
| F5 | Si el log muestra atasco (H2): añadir trazas tras `start_game` (entrypoint alcanzado, primer `send_dl`, primer VI del juego) y revisar `load_stored_rom`/`init` en el hilo del juego. | H2 | Hoy el log no dice dónde se quedó el hilo del juego. |
| F6 | **UX del launcher:** START no inicia el juego. Opciones: (a) texto en el launcher ("Pulsa A para jugar"); (b) mapear START a Accept solo en el launcher (toca `recompinput`/RecompFrontend, no trivial); (c) como mínimo, no dejar el botón START visible sin función mientras el menú está visible (hoy el overlay está oculto ahí, así que el usuario lo pulsa "de memoria"). | H4 | No es la causa del negro, pero es el origen del reporte. |
| F7 | Corregir el comentario engañoso de `GameActivity.getArguments()` ("straight into the game"): `--start` no salta el launcher. | — | Cosmético, evita futuros malentendidos. |

---

## 6. Archivos y funciones citados

- `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/GameActivity.java`
  (args `--data/--rom/--start`, `SSSV_RES_SCALE`, `onDeviceLost`, proceso `:game`).
- `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/TouchControlsView.java`
  (`BUTTON_START = 6`, `nativeGetState`, marca de agua solo con controles ocultos).
- `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/GameLog.java`
  (`SSSVRecompiled/logs/game.log`, `SSSV_LOG_FILE`).
- `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/GpuInfo.java`
  (Mali-G68 → no potente → Equilibrado 480p 2x).
- `android-port/app/src/main/AndroidManifest.xml`
  (`sensorLandscape`, `configChanges` completo, proceso `:game`).
- `android-port/host/src/sssv_android_frontend.cpp`
  (`--data/--rom/--start`, `select_rom`, proveedor de `ANativeWindow`).
- `android-port/host/src/android_main.cpp` (crash handler con backtrace, `SSSV_LOG_FILE`).
- `android-port/host/src/android/touch_controls.cpp`
  (`nativeGetState`, joystick virtual SDL, `isAndroidDeviceLost`).
- `upstream/src/main/main.cpp`
  (`create_window` con `SDL_WINDOW_VULKAN`, `recomp::start(...)`,
  `RT64CompatContext::send_dl` + `maybe_apply_unknown_ucode_fallback`,
  `get_unknown_gbi_fallback`, `PresentEarly`).
- `upstream/src/game/config.cpp` (`sssv_2d_sprite_upscaling`, defecto Upscaled).
- `upstream/lib/N64ModernRuntime/librecomp/src/recomp.cpp`
  (`recomp::start_game`, `wait_for_game_started`, `recomp::start`).
- `upstream/lib/N64ModernRuntime/ultramodern/src/events.cpp`
  (`gfx_thread_func`, `vi_thread_func`, `set_dummy_vi`, `DummyWorkloadAction`).
- `upstream/lib/RecompFrontend/recompui/src/base/ui_launcher.cpp`
  (opción "Start Game", foco primario, `hide_all_contexts`).
- `upstream/lib/RecompFrontend/recompui/src/base/ui_state.cpp`
  (`cont_button_to_key`, `draw_hook`, `is_context_capturing_input`, `message_box`).
- `upstream/lib/RecompFrontend/recompui/src/renderer/rt64_render_context.cpp`
  (`send_dummy_workload`, `update_screen`, `SSSV_RES_SCALE`).
- `upstream/lib/RecompFrontend/recompinput/src/input_mapping.cpp`
  (bindings por defecto: ACCEPT=A, APPLY=Y/START).
- `upstream/lib/rt64/src/contrib/plume/plume_vulkan.cpp`
  (`updateAndroidSurface`, `isAndroidDeviceLost`, `reportDeviceLost`).
- `upstream/lib/rt64/src/hle/rt64_state.cpp` (`State::updateScreen`, early present).
- `upstream/lib/rt64/src/gbi/rt64_gbi.cpp` (instancias S2DEX 1.03–1.07).
