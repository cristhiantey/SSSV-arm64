# FPS reales y carga rápida — SSSV arm64 1.0-beta

Agente de FPS reales y carga rápida. Versión **1.0-beta** (versionCode 10,
`SSSV-arm64-1.0-beta.apk`, paquete sin cambios `com.cristhiantey.sssvrecompiled`).
No se empaqueta APK aquí; lo hace el coordinador. No hay ROM en este trabajo.

> **Lectura honesta de los números:** en este entorno no se puede compilar ni
> ejecutar la app, así que **no hay medición antes/después en teléfono** y no
> afirmo que nada sea "más rápido" sin medir. Lo que hay es: (a) el mapa
> completo del cableado, verificado en el código; (b) optimizaciones reales
> que quitan trabajo del camino crítico, con su peso medido en archivos;
> (c) instrumentación `[SSSV][BOOT]` / `[SSSV][FPS]` en el game log para
> medir antes/después en el teléfono con números; (d) medidas proxy en disco
> del host, marcadas como tales, nunca como números del teléfono.

---

## 1. FPS reales: cableado verificado

### 1.1 La cadena completa (opción → RT64 → pantalla)

| Opción en Ajustes/pausa | Dónde se guarda | Quién la lee | Efecto real |
|---|---|---|---|
| 20 / 50 / 60 / 90 / 120 / 144 FPS | `graphics.json`: `rr_option: "Manual"`, `rr_manual_value: N` | `rt64_render_context.cpp:207-208` → `RT64::UserConfiguration.refreshRate / refreshRateTarget` → `rt64_workload_queue.cpp:219-232` → `workloadConfig.targetRate` | RT64 presenta como máximo N veces por segundo. **Limitado a la tasa de la pantalla** (`swapChainRate`): un Manual de 90 en pantalla de 60 Hz presenta a 60. |
| 30 FPS | `graphics.json`: `rr_option: "Original"` | Misma cadena; `Original` → `targetRate = 0` | Sin límite: presenta cada VI que entrega el juego. El hilo VI corre a **60 Hz fijos** (`ultramodern/src/events.cpp`, `vi_thread_func`, `60 * get_speed_multiplier()`); SSSV USA produce un cuadro nuevo cada 2 VI → ~30 FPS propios. Por eso 30 es "como en la consola". |
| Pantalla (opción `Display`, solo interna) | `rr_option: "Display"` | Misma cadena → `targetRate = swapChainRate` | Presenta al ritmo de la pantalla. |
| VSync on/off | `graphics.json`: `sssv_vsync: true/false` (booleano JSON) | `config.cpp: get_vsync_enabled()` → `main.cpp: apply_mali_render_options()` → `app->swapChain->setVsyncEnabled()` | Con VSync: present FIFO (al ritmo de la pantalla, sin tearing). Sin VSync: IMMEDIATE si el driver lo permite (presenta en cuanto puede); si no lo permite, sigue en FIFO. La swapchain se recrea en el siguiente present. **Se aplica en vivo, sin reiniciar.** |
| Velocidad de la pantalla | — | `FrameRates.requestFor()` (Java) | Pide al sistema el modo de pantalla más lento que cubra el FPS elegido, para que el refresco adaptativo no se quede en 60 Hz. No cambia el FPS del juego, solo el techo de la pantalla. |

Función que **no** se usa (verificado): `ultramodern::get_target_framerate()`
(`events.cpp:299`, declarada en `ultramodern.hpp:92`) no tiene ningún llamador
en este árbol. El ritmo real lo pone `workloadConfig.targetRate` (tabla de
arriba), no esa función.

### 1.2 20 / 30 / 50 / 60: qué es cada uno

- **20**: `Manual 20`. Válido (el rango propio de `rr_manual_value` es 20–240,
  `ui_config_tab_graphics.cpp`). Más lento que la consola; lo más ligero.
- **30**: `Original` (ritmo propio del juego, ~30 FPS). **Bug corregido:**
  antes `applyFrameRate` hacía `fps <= 30 → Original`, así que el 20 caía en
  Original (~30, no 20). Ahora solo `fps == 30 → Original`; el 20 es Manual 20.
  El mismo bug estaba en `PauseMenu` (`fps <= 30`); también corregido.
- **50**: `Manual 50`. **La opción correcta para el ROM europeo PAL (50 Hz)**.
  60 es la correcta para el ROM americano NTSC (60 Hz). Ojo, ver §1.4.
- **60**: `Manual 60` (por defecto en `writeDefaults`, ROM USA).

### 1.3 VSync: dónde está y cómo se verifica que es de verdad

- Ya existía en el juego (`sssv_vsync`, `config.cpp:59,162-163,302`, valor por
  defecto `true`, texto "Se aplica en cuanto cambias la opción, sin
  reiniciar"), pero **no estaba en Ajustes de Android ni en la pausa**: solo en
  el menú gráfico del propio juego. Ahora sí:
  - **Ajustes > Gráficos > VSync** (interruptor; `writeDefaults` lo deja en
    `true` si aún no está guardado).
  - **Pausa > Ajustes rápidos > VSync** (interruptor, en vivo).
- La pausa lo escribe con `nativeSetOption("graphics", "sssv_vsync", BOOL, …)`
  con **kind = 2 (bool)**. Importante: con kind 0 (enum) le pondría un entero
  a una opción booleana y el juego lo rechazaría (`touch_controls.cpp`:
  kind 0 = enum `uint32_t`, 1 = número `double`, resto = bool). Por eso se
  añadió la constante `BOOL = 2` en `PauseMenu`.
- La aplicación en vivo funciona así: `nativeSetOption` → `apply_pending_options`
  → `set_option_value` + `apply_option_value` + `save_config` → callback de
  guardado `apply_graphics_config` → `set_graphics_config` → `UpdateConfigAction`
  → `RT64CompatContext::update_config` → `apply_mali_render_options()` →
  `setVsyncEnabled()`. El log lo confirma: `[SSSV][MALI] vsync on (FIFO)` /
  `vsync off (IMMEDIATE if supported, else FIFO)` en `game.log`.
- Interacción 50 FPS + VSync: con VSync en pantalla de 60 Hz, un objetivo de
  50 cae sobre la rejilla de 60 Hz (judder: alterna 16,7/33,3 ms); sin VSync
  presenta exactamente cada 20 ms (suave, puede verse tearing). Por eso la
  descripción del 50 en Ajustes recomienda VSync apagado en pantallas de 60 Hz.
  La verificación es el contador FPS (§1.5) + el log `[SSSV][FPS]`.

### 1.4 Limitación conocida: PAL 50 es ritmo de presents, no de lógica

El hilo VI está fijado a 60 Hz en `ultramodern` (`events.cpp:193`), así que
la lógica del juego sigue a 60 Hz aunque los presents se limiten a 50/s
(RT64 descarta 1 de cada 6 cuadros). El verdadero ritmo PAL (VI a 50 Hz)
exigiría tocar `vi_thread_func` y cambiaría la velocidad del juego: fuera de
alcance, arriesgado, queda como trabajo futuro con su propia prueba. El 50
sigue siendo la opción correcta de presents para EU, y así se documenta en
la descripción de Ajustes.

### 1.5 Contador de FPS reales (pantalla y log)

- **En pantalla (opcional):** Ajustes > Gráficos > "Mostrar FPS en pantalla"
  (`general.json: android_show_fps: "On"/"Off"`, por defecto off). Al abrir el
  juego aparece arriba a la izquierda (`60 FPS`, `— FPS` si aún no hay
  presents), actualizado cada 500 ms. Se aplica al abrir el juego (no en vivo
  desde la pausa: el overlay se crea en `GameActivity.onCreate`).
- **Qué mide:** presents reales de RT64, no la tasa de la pantalla. En
  `update_gfx()` (corre cada ~1 ms en el hilo principal) se cuenta cuántas
  veces avanza `RT64::Application::presentQueue->presentProfiler.index()` en
  una ventana de 1 s. Un puesto del índice = un present. Se eligió el índice
  y no `presentProfiler.average()` porque sus 120 puestos empiezan en cero y
  la media queda diluida hasta llenarse (los primeros segundos marcaría
  cientos de FPS falsos). La lectura es desde otro hilo que el que escribe,
  igual que hace el depurador ImGui de RT64 con el mismo profiler.
- **En el log:** cada 5 s, `[SSSV][FPS] 59.8 FPS (target RT64 60, vsync on)` en
  `SSSVRecompiled/logs/game.log`. El `target RT64` es el `targetRate` que
  RT64 calculó (0 = Original, sin límite). El primer present queda marcado
  como `[SSSV][BOOT] first present t+…ms`.
- **Cómo verificar en el teléfono:** activar el contador, poner 60 FPS +
  VSync on y jugar 10 s en una zona con movimiento: debe marcar 59–60
  estables. Cambiar a 30 en pausa: debe marcar ~30. Cambiar a 50 + VSync off
  en pantalla de 60 Hz: debe marcar ~50. Si marca la tasa de la pantalla
  aunque el juego vaya a trompicones, el contador estaría mal (no debería:
  cuenta presents, no vsyncs de Choreographer).

---

## 2. Carga más rápida

### 2.1 Etapas del arranque (en orden, con su coste)

Medido en archivos (no en teléfono; ver §2.4 para los números proxy):

| Etapa | Qué hace | Peso / coste |
|---|---|---|
| `MainActivity.prepareFolder` | Copia `staged-assets/` (37 archivos, **29.859.972 bytes**) a `SSSVRecompiled/assets/` | Ya saltaba entera si la marca `.version` coincidía; pero en cada **actualización** copiaba los ~30 MB aunque no hubieran cambiado, WAV de 21 MB incluido |
| Validación ROM | Lee el ROM guardado entero y le calcula XXH3 | Se hacía **3 veces por arranque**: (1) pre-chequeo Android `check_all_stored_roms()`, (2) dentro de `recomp::start()` (línea 808), (3) al cargarlo el juego (`load_stored_rom`, que además lo deja en RAM) |
| Decodificación música launcher | `launcher_music.wav`: **21.700.884 bytes, PCM s16le 44.100 Hz estéreo, 123,0 s** → ~10,8 M de muestras int16→float + resample a 48 kHz (~11,8 M de cuadros, ~47 MB en RAM) | Se hacía **en el hilo principal, en el primer cuadro del launcher**: el menú no aparecía hasta terminar |
| Modelo intro launcher | `launcher_intro.glb` (2.892 bytes) + `buffer_launcher_intro.bin` (**4.948.788 bytes**) | Carga en `configure_title_intro_model()` al iniciar el launcher; ahora medida |
| RT64 setup + shader cache | `create_render_context` → `Application::setup` + ubershaders (`waitForPipelineCreation` bloquea) | Sin caché persistente (ver §2.3). Es la etapa que más tarda en frío; ahora medida aparte |
| SDL audio / resto `main()` | `SDL_InitSubSystem(AUDIO)`, `reset_audio`, registro de fuentes, config | Menor; ahora con marcas |

### 2.2 Optimizaciones aplicadas (todas reales, ninguna toca guardados ni validación)

1. **Música del launcher en hilo aparte** (`launcher_music.cpp`).
   `init()` ya no decodifica nada: lanza `load_thread` que decodifica en
   paralelo con el resto del arranque (config, RT64, shaders). `update()` ya
   no bloquea el primer cuadro esperando el WAV; la música entra cuando la
   decodificación termina (unos cientos de ms después del menú, en vez de
   retrasar el menú). `shutdown()` espera al hilo si sigue corriendo. Sin
   cambio de calidad ni de archivo: el mismo WAV, el mismo PCM.
2. **Validación de ROM con caché** (`sssv_android_frontend.cpp`).
   Marcador `SSSVRecompiled/.rom_validated` con `"<tamaño> <mtime-ms>"` del
   ROM guardado, escrito tras cada validación correcta (también al importar
   un ROM nuevo con `select_rom`). Si el archivo no cambió, se salta la
   primera de las tres lecturas+hash (la del pre-chequeo Android). Cualquier
   cambio —otro ROM, mismo tamaño pero otra fecha, marcador borrado— vuelve a
   validar entera con el hash XXH3 completo. **La validación no se debilita:**
   sigue siendo el hash completo; solo se evita repetirlo sobre un archivo
   idéntico. Al elegir otro ROM en `MainActivity.importRom` el marcador se
   borra. Quedan 2 lecturas por arranque (dentro de `recomp::start()` y al
   cargar el juego); quitar la segunda exigiría tocar `librecomp` (ver §4).
3. **Copia de assets con salto por tamaño** (`MainActivity.copyAssets`).
   Al actualizar, un archivo destino que ya existe con el mismo tamaño que el
   asset (`AssetFileDescriptor.getLength()`) se salta. Sin descriptor
   (comprimido) se copia como antes. La marca `.version` sigue siendo la que
   decide si hay que copiar; esto solo evita reescribir lo que no cambió
   dentro de una actualización (típico: el WAV de 21 MB y las fuentes).
4. **Intro: medida, no tocada.** La intro (modelo 3D + música) no bloquea el
   arranque salvo la decodificación del WAV (ya movida a hilo) y la carga del
   `.bin` de 4,9 MB. No se acorta ni se salta la intro: es el fondo del
   launcher, no una pantalla de carga. Su carga queda medida con marca de
   tiempo por si en el teléfono resulta ser el cuello de botella.

### 2.3 Lo que NO se hizo: caché persistente de shaders/pipelines

Verificado: **no existe**. `RT64::RasterShaderCache` es solo en memoria y
`plume` no crea ningún `VkPipelineCache` (sin `vkCreatePipelineCache` en
`plume_vulkan.cpp`). Los ubershaders se compilan en cada arranque en frío
(`Application::setup`, `waitForPipelineCreation()` bloquea; hilos:
~mitad de núcleos para raster, `threadsAvailable - 2` para ubershaders).
Añadir una caché persistente exigiría tocar `plume` (crear el
`VkPipelineCache`, guardarlo en `$HOME/.rt64` o en la carpeta del juego,
cargarlo al arrancar, invalidarlo con el driver/versión): trabajo de riesgo
medio, fuera de este encargo. Queda como siguiente paso, con la medida ya
puesta (`[SSSV][BOOT] create_render_context …ms`) para decidir si vale la pena.

### 2.4 Números (qué se midió y qué falta)

**Medido en el host (proxy, NO del teléfono):**

| Medida | Valor |
|---|---|
| `staged-assets/` total | 37 archivos, 29.859.972 bytes |
| Copia completa de `staged-assets/` en disco del host | 0,142 s |
| `sha256sum` de 26,6 MB (WAV + `.bin`) | 0,331 s (primera pasada); 0,112 s el WAV solo en caché |
| `launcher_music.wav` | 21.700.884 bytes, 123,0 s, 44.100 Hz estéreo → ~11,8 M floats (~47 MB) al decodificar |

El hash del ROM es XXH3, ~10–20× más rápido que SHA-256, así que hashear
~12 MB son ~1–2 ms: lo que cuesta la validación es **leer el archivo de la
flash**, no el hash. Saltar una de tres lecturas ahorra una lectura completa
del ROM por arranque en caliente. La copia de assets en el teléfono es más
lenta que en el host (flash del Edge 40 Neo vs SSD del host), así que el
ahorro real al actualizar se mide en el teléfono, no aquí.

**Medición en el teléfono (pendiente, con instrumentación ya puesta):**
cada arranque escribe en `SSSVRecompiled/logs/game.log`:

```
[BOOT] MainActivity prepareFolder 123ms (assets: 3 copied, 34 skipped)
[BOOT] GameActivity onCreate (elapsedRealtime 123456789ms)
[SSSV][BOOT] main() t+0ms
[SSSV][BOOT] audio listo t+15ms
[SSSV][BOOT] launcher music init t+40ms (decode en hilo aparte)
[SSSV][BOOT] launcher music decoded in 210ms (21700884 bytes wav -> 11800000 float samples)
[CellenseresSDK] launcher_animation: configure_title_intro_model result=success (35ms)
[SSSV][BOOT] ROM validated in 48ms            (o: ROM validation skipped (unchanged since last check))
[SSSV][BOOT] ROM validada t+300ms
[SSSV][BOOT] recomp::start() t+310ms (launcher + RT64 setup + shader cache)
[SSSV][BOOT] create_render_context (RT64 setup + shader cache) 1850ms
[SSSV][BOOT] first present t+2400ms
[SSSV][FPS] 59.8 FPS (target RT64 60, vsync on)
```

(los `…ms` de arriba son formato de ejemplo, no medidas). Para el
antes/después: comparar `first present` y `create_render_context` entre la
v0.4 y la 1.0-beta en el mismo teléfono, y `ROM validated` vs `ROM validation
skipped` entre el primer arranque y el segundo. La v0.4 no tenía estas
marcas, así que su "antes" es el `first present` medido a mano (cronómetro
desde tocar Jugar hasta que aparece el menú) o, mejor, la 1.0-beta con el
marcador `.rom_validated` borrado (fuerza la validación completa) frente a
con el marcador puesto.

---

## 3. Archivos cambiados (con líneas)

Sin tocar: texturas RT64, EU, UI morada/SVG (otro agente), guardados,
validación de ROM (hash completo intacto).

| Archivo | Cambio | Líneas |
|---|---|---|
| `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/FrameRates.java` | Opciones 20 y 50 añadidas a `choices()`; doc del cableado | doc 8–25, `choices()` 44–60 (20:46, 50:48) |
| `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/SettingsActivity.java` | `applyFrameRate`: solo 30 → Original (antes `<= 30`); `frameRateDescription` 20/50 PAL/60 NTSC; `writeDefaults` pone `sssv_vsync: true`; interruptores VSync y "Mostrar FPS en pantalla" en Gráficos | `writeDefaults` 101–130 (vsync 110–113), `applyFrameRate` 186–195, `frameRateDescription` 406–421, VSync 278–287, FPS 288–293, `frameRateRow` 363 |
| `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/PauseMenu.java` | `frameRateButtons`: solo 30 → Original (antes `<= 30`); `vsyncRow()` nuevo con kind `BOOL = 2`; añadido a Ajustes rápidos | `BOOL` 32, `frameRateButtons` 193–237 (30:214), `vsyncRow` 247–267, añadido 109 |
| `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/GameActivity.java` | Overlay FPS (TextView arriba a la izquierda, `nativeGetFps()` cada 500 ms, arranca/para en onResume/onPause); líneas `[BOOT]` + `bootReport()` en el game log | `nativeGetFps` 37, onCreate 43–58 (BOOT 46–51), overlay 87–112, `showFps` 113–121, onPause 244–253, onResume 255–265 |
| `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/MainActivity.java` | `copyAssets` salta archivos con mismo tamaño; `prepareFolder` cronometrado; `writeBootReport`/`bootReport` (`logs/boot.txt`); al importar otro ROM se borra `.rom_validated` | contadores 69–71, `prepareFolder` 223–271, `writeBootReport` 274–290, `bootReport` 292–299, `copyAssets` 300–335 (salto 313–328), `importRom` 387–… (borrado 414–416) |
| `android-port/app/build.gradle.kts` | Referencia: versionCode 10, versionName `1.0-beta`, salida `SSSV-arm64-…apk` (ya estaba puesto por otro agente; solo ajusté el comentario de cabecera al script 1.0-beta) | cabecera 1–7, versión 22–26, salida 78–81 |
| `android-port/host/src/sssv_android_frontend.h` | Declara `sssv_android_present_fps()` | 58–60 |
| `android-port/host/src/sssv_android_frontend.cpp` | Caché de validación ROM (`.rom_validated`, huella tamaño+mtime) + tiempos `[SSSV][BOOT]` | helpers 62–110, `select_rom_if_any` 152–191 |
| `android-port/host/src/android/touch_controls.cpp` | JNI `GameActivity.nativeGetFps()` | 208–216 |
| `upstream/src/main/main.cpp` | `version_string` `1.0.0-beta`; reloj `[SSSV][BOOT]` + contador FPS real (índice de `presentProfiler`) + `sssv_android_present_fps()`; marcas en `main()` y `create_render_context` | versión 94, globales 96–118, `update_gfx` 209–261, `main()` 1215–… (marcas 1228, 1282, 1314, 1466, 1469), `create_render_context` 1368–1383 |
| `upstream/src/main/launcher_animation.cpp` | Tiempo de carga del modelo de la intro | 179–188 |
| `upstream/lib/CellenseresSDK/src/launcher_music.cpp` | Decodificación del WAV en `load_thread` desde `init()`; `update()` ya no bloquea; `shutdown()` espera al hilo; tiempo de decode en el log | `State.load_thread` 27–35, `load_wav` 231–275 (tiempo 268–272), `load_wav_async` 277–289, `init` 301–323, `update` 330–… (sin carga 347–353), `shutdown` 410–431 |

**Coordinación — `SettingsActivity.java` compartido:** el agente de UI
morada/SVG edita el mismo archivo a la vez (su marca en la línea 41 y su
marca de agua en la 347). Mis cambios están en 101–130, 186–195, 278–293,
363, 406–421, sin solaparse con los suyos; verificado después de sus
ediciones que mis fragmentos siguen intactos. Si el coordinador fusiona,
que conserve ambos bloques.

**Versionado para el coordinador:** el nombre visible ya era `SSSV arm64`
(`AndroidManifest.xml`, `android:label`, sin tocar). El `build.gradle.kts`
es solo referencia (Gradle no funciona aquí); el script real de empaquetado
debe ser copia de `build/package_apk_sssv_v04.sh` con
`OUT=~/workspace/your_files/SSSV-arm64-1.0-beta.apk`,
`--version-code 10 --version-name 1.0-beta`, nombre
`package_apk_sssv_1.0-beta.sh`. `version_string` nativo ya está en
`1.0.0-beta` (`main.cpp:94`). El usuario sube la release a GitHub él mismo
(tag/carpeta `SSSV-arm64`, release `v1.0-beta`); ningún agente sube nada.

---

## 4. Qué queda por probar (teléfono, coordinador)

1. **Compilar y arrancar.** Es el primer arranque con estos cambios: mirar
   `game.log` y copiar las líneas `[SSSV][BOOT]` y `[SSSV][FPS]` (son la
   medición antes/después; sin ellas no hay números).
2. **FPS 60:** Ajustes 60 + VSync on → contador 59–60 estables en juego;
   log `[SSSV][FPS] ~60 (target RT64 60, vsync on)`.
3. **FPS 30:** en pausa, 30 → contador ~30; al volver a 60, ~60. Sin
   reiniciar (el cambio es en vivo).
4. **FPS 50 + VSync off:** contador ~50 en pantalla de 60 Hz; con VSync on
   debe verse judder y el contador oscilando (el log lo confirma).
5. **FPS 20:** contador ~20 (antes este botón ponía Original ~30: verificar
   que ahora sí baja a 20).
6. **VSync en pausa:** apagarlo con el juego corriendo → log
   `[SSSV][MALI] vsync off (IMMEDIATE…)`; encenderlo → `vsync on (FIFO)`.
   Si el driver no admite IMMEDIATE, el log dirá que sigue en FIFO: es
   comportamiento esperado, no un fallo.
7. **Contador apagado por defecto:** sin activar "Mostrar FPS", no debe
   aparecer nada en pantalla.
8. **Arranque en caliente:** segundo arranque seguido → en el log debe salir
   `ROM validation skipped (unchanged since last check)` y `assets up to
   date, no copy`; `first present` debe ser menor que en el primer arranque.
   Borrar `SSSVRecompiled/.rom_validated` → debe volver `ROM validated in …ms`.
9. **Cambiar de ROM:** elegir otro ROM en el inicio → el marcador se borra y
   la validación completa vuelve a correr (sin error, sin quedarse pillado).
10. **Música del launcher:** el menú debe aparecer sin esperar al WAV y la
    música debe entrar sola unos instantes después. Si el menú tarda lo mismo
    que antes, mirar `launcher music decoded in …ms` en el log.
11. **Guardados intactos:** entrar en una partida guardada de v0.4 y
    comprobar que sigue ahí (nada de lo tocado escribe en saves; la carpeta
    del juego y el paquete no cambian).
12. **Medida pendiente para decidir el siguiente paso:** el valor de
    `create_render_context (RT64 setup + shader cache) …ms` en frío. Si pasa
    de ~2 s en el teléfono, el siguiente trabajo es la caché persistente de
    pipelines (§2.3); si es menor, no vale la pena.

## 5. Lo que NO se tocó (a propósito)

- Texturas RT64, camino compacto Mali, EU: otro agente.
- UI morada/SVG: otro agente (salvo las dos filas nuevas en Ajustes/pausa,
  con los constructores existentes y sin cambiar colores ni drawables).
- La lógica del juego (hilo VI a 60 Hz, §1.4) y la velocidad de la lógica.
- La intro: no se acorta ni se salta.
- Los guardados, `mods.json`, `graphics.json` salvo las claves nuevas
  (`sssv_vsync`, `android_show_fps`, `rr_option`/`rr_manual_value` con los
  valores ya válidos del juego).
