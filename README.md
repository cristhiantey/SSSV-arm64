# SSSV arm64 — Space Station Silicon Valley: Recompiled for Android

> **Version v1.3 — pre-release.**
> **Created by [@cristhiantey](https://github.com/cristhiantey) with the help of artificial intelligence.**
> **The reverse engineering / decompilation was done by @cristhiantey with the help of artificial intelligence.**
>
> **⚠️ The Europe version does NOT work currently.** The USA version works; the Europe ROM stays loading and returns to the menu. This is being fixed.
>
> **The APK does NOT include a ROM or game assets.** On first launch, the app asks you to select your own legitimate ROM copy and validates it by hash. Without that ROM, the game does not start.

Unofficial port for Android arm64 (Mali-G68 / Motorola Edge 40 Neo), based on
**SSSV Recompiled** (N64Recomp + RT64 + SDL2). App propia e independiente:
launcher, ajustes morados, controles táctiles con iconos SVG originales y marca
de agua «Cristhian Tey».

> **Creado por @cristhiantey con la ayuda de la inteligencia artificial. La ingeniería inversa / descompilación la hizo @cristhiantey con la ayuda de la inteligencia artificial.**
>
> **La versión de Europa NO funciona actualmente.** La versión de Estados Unidos sí funciona; con la ROM europea la app se queda cargando y vuelve al menú. Se está corrigiendo.
>
> **El APK NO lleva ROM ni assets del juego.** Al arrancar, la app pide
> seleccionar tu copia legítima del ROM y lo valida por hash. Sin ese ROM,
> el juego no arranca.

## Código fuente

Este repositorio contiene el código propio del port: la app Android
(`android-port/`: Java, JNI/host, recursos, iconos SVG), los scripts de
compilación (`work/`), los parches de RT64 para Mali, los informes de cada
versión y los informes de la descompilación EU (`work/rea-eu-100/*.md`).

El motor completo (upstream) **no** se copia archivo por archivo en este
repositorio: es el proyecto original de la comunidad y se obtiene de sus
repos (misma versión usada para la 1.3):

- SSSV Recompiled (PC): https://github.com/Cellenseres/SSSV_Recomp
- N64Recomp: https://github.com/N64Recomp/N64Recomp
- RT64: https://github.com/rt64/rt64

El código fuente completo de la 1.3, con el upstream incluido (344 MB,
40.979 archivos), se publica como asset de la release v1.3:
`SSSV-arm64-1.1-fuente-completa.zip` (SHA-256
`1ae21a2cf74d908d80525dc7913aa47ba667936342ef042f1de6cd19452224b5`).
La descompilación / reconstrucción del código EU fue realizada por
@cristhiantey; el ZIP completo incluye esa descompilación.

## Capturas

![Gameplay USA — Eve en el bosque](docs/capturas/gameplay_usa_01.png)
![Gameplay USA — Eve en el bosque](docs/capturas/gameplay_usa_02.png)
![Gameplay USA — captura del usuario](docs/capturas/gameplay_usuario_01.png)

Video de gameplay (USA, v1.2): [🎮 Ver el video de gameplay](https://github.com/cristhiantey/SSSV-arm64/releases/download/v1.3/gameplay_usa.mp4) (también en la release v1.3 como `gameplay_usa.mp4`).

## Descargas (release v1.3)

- `SSSV-arm64-1.3.apk` — **UN SOLO APK con USA + Europa** (la app detecta la
  región por hash de tu ROM: USA NTSC 60 FPS en inglés, Europa PAL 50 FPS
  en 7 idiomas incl. español)
  - SHA-256: `ac2b55ff527c7e4ee7e354545777a579acc57ad635f5183b927083a9c9e6d251`
  - 49178139 bytes, versionCode 16, paquete `com.cristhiantey.sssvrecompiled`


Un solo APK, mismo paquete que la 1.2: se instala encima y los guardados se conservan. Los guardados no chocan entre regiones
(nombres distintos por `game_id`: `sssv.n64.us.1.0.bin` y `sssv.n64.eu.1.0.bin`).

## ROMs aceptadas (copia legítima del usuario, no incluida)

| Versión | SHA-1 del ROM | Hash interno |
|---|---|---|
| USA 1.0 | `e5e09205aa743a9e5043a42df72adc379c746b0b` | — |
| Europa (En/Fr/De/Es/It/Nl/Pt) | `23710541bb3394072740b0f0236a7cb1a7d41531` | `0x9113E8C8669617A4` |

## Instalar

1. Instala el APK encima de la 1.2 si la tenías (mismo paquete, los
   guardados se conservan).
2. Copia tu ROM legítimo al teléfono.
3. Abre «SSSV arm64», elige el ROM cuando te lo pida y espera la validación.
4. Con el ROM ya validado, el juego **entra directo** (sin launcher): verás
   una pantalla de carga morada con el estado en español (ROM encontrada →
   ROM verificada ✓ → motor → juego) hasta el primer fotograma. Para volver
   al menú (cambiar ROM, Mods, Ajustes, Informe), sal del juego con pausa ☰.
   Puedes cambiar de región (USA ↔ Europa) sin reinstalar: elige la otra ROM
   en el menú.

Requisitos: Android 10+ (minSdk 30), arm64-v8a, Vulkan 1.1 del sistema.
Sin Turnip, sin drivers descargados, sin root.

## Controles táctiles

Stick analógico, A, B, 4 botones C, Z, L, R, START y pausa. Iconos SVG
originales de este juego (cohete, planeta, cometa…), rediseñados en v2 para
verse perfectamente a tamaño real (formas más grandes, trazo grueso), con
animación al pulsar (escala + brillo fucsia). Multitouch, editor de layout
(lápiz ✎: mover y redimensionar, se guarda en `touch_layout.json`), deadzone 5%.

## Ajustes (morados, en español)

Gráficos (resolución, MSAA, distancia de dibujado, calidad de texturas,
«Texturas seguras (Mali)», «Reevaluar texturas (Fix A)» (default ON),
«Modo previa»), **«Modo de render (Vulkan)»: Calidad / Seguro (Mali)**
(por defecto Seguro en Android; los dos modos son Vulkan, RT64 no tiene
backend OpenGL), **FPS reales 30 / 50 / 60** (50 para EU PAL, 60 para USA
NTSC; 50/60 son Suavizado de movimiento: interpolación RT64, no flujo
óptico ni IA) + VSync on/off + contador FPS opcional, sonido, controles
táctiles (visibilidad, opacidad, vibración). El giro por teléfono quedó
fuera en la 1.3: nunca tuvo consumidor en el motor.

## Estado honesto — 1.3

- Novedades frente a la 1.2:
  - **EU:** al importar una ROM, la app ya valida el SHA-1 del dump 1.0
    verificado (antes solo cabecera) y rechaza con el motivo en pantalla;
    el nativo registra XXH3/código/tamaño del ROM rechazado en
    `logs/last_boot_error.txt`; `osTvType` es PAL (2) en EU y NTSC (1) en
    USA; la splash registra las marcas `[SSSV][BOOT]`; con las dos ROM
    guardadas, el menú muestra un selector USA/Europa con la región
    activa. Si la ROM Europa del teléfono no es el dump 1.0 verificado,
    la 1.3 lo dice en pantalla en vez de volver al menú en silencio.
  - **Pre-carga de shaders con barra real:** antes de entrar al juego, la
    app pre-compila los shaders del primer nivel (barra «Compilando
    shaders X/Y…» en la splash, con botón «Cancelar pre-carga» y tope de
    30 s por fase; ningún fallo de caché impide arrancar). La primera vez
    es modo descubrimiento (sin censo aún: la barra es indeterminada y
    cuenta shaders listos); desde la segunda, el censo grabado durante el
    juego da una barra determinate real. Los shaders se guardan además en
    la caché de pipelines del driver (`SSSVRecompiled/.rt64/`). Límite
    honesto: ningún diseño puede pre-compilar el 100% de shaders
    (combinatorio); niveles y efectos posteriores se compilan al llegar.
    La franja corrupta persistente abajo a la derecha (fila del HUD) NO
    es calentamiento y la pre-carga no la arregla: la 1.3 solo la
    instrumenta (`RT64: tile distinto:` en `game.log`) para identificar
    el tile culpable.
  - **Ajustes que ahora sí se aplican:** en la pausa, volumen/opacidad/
    vibración ya no se revierten solos (F1); en modo Seguro la UI ya no
    marca «Calidad» mientras el render va a 1x (F2: presets desactivados
    con nota); el contador FPS ya no se apaga solo al guardar (F3: la
    clave `android_show_fps` ya es opción nativa); el modo de render se
    cambia desde la pausa y ofrece reiniciar el juego (F5); la pausa
    solo ofrece FPS hasta la tasa de pantalla medida (F6); 20 FPS
    eliminado (no tenía limitador); los cambios se guardan al tocarlos
    (F7); el log `[SSSV][FPS]` muestra FPS, target, VI, pantalla,
    interpolación y cuadros interpolados saltados (F8).
- Todo lo de la 1.2 se conserva: motor regenerado idéntico, ROM no válida
  que entra al launcher, renderer con fallo capturado, modos Calidad /
  Seguro (Mali) en Vulkan, arranque directo, estados en español.
- USA y EU siguen sin probarse en teléfono en esta versión: el render al
  100% no se afirma hasta probar la 1.3 en el teléfono y pasar el `game.log`.

## Estado honesto — 1.2

- Novedades frente a la 1.1.1: el motor se regeneró con N64Recomp y salió
  **byte a byte idéntico** al de la 1.1.1 (USA 1812 funciones, EU 1821;
  `patches.bin` 91.792 B con md5 idéntico en ambas regiones), así que no hay
  regresión del motor. Una ROM no válida **ya no cierra la app**: entra al
  launcher para elegir otra ROM. Si el renderer de Vulkan falla al crear el
  contexto, el hilo de gráficos ya no mata el proceso: el fallo se captura
  y llega al menú en español. Nuevo ajuste **«Modo de render (Vulkan)»** con
  dos modos, los dos en Vulkan: **Calidad** (lo que el driver dice soportar:
  mezcla dual-source, MSAA 2X, HDR Auto) y **Seguro (Mali)** (por defecto en
  Android: sin mezcla dual-source, resolución 1x, sin MSAA ni HDR, filtrado
  cercano, sin copias de framebuffer, sprites originales). Si el juego se ve
  negro o con rayas, prueba primero Seguro (Mali); si ya lo usas y sigue
  fallando, pasa el `game.log`.
- Todo lo de la 1.1.1 se conserva: un solo APK USA + Europa, iconos táctiles
  v2, arranque directo sin launcher de PC, estados en español, pantalla de
  error con lista y fixes B1–B7.
- USA y EU siguen sin probarse en teléfono en esta versión: el render al
  100% no se afirma hasta probar la 1.2 en el teléfono y pasar el `game.log`.

## Estado honesto — 1.1.1

- Novedades frente a la 1.1: la splash solo se quita con un present del
  juego (antes con cualquier present dummy/launcher); el launcher de
  fallback usa la región activa (antes siempre USA); el fallo de renderer
  ya no mata el proceso con SIGABRT (se captura y el motivo en español
  llega al menú); el error de la splash llega a los 60 s (antes 25 s) y
  «Reintentar» no mata un arranque que sigue avanzando ni cuenta como
  fallo; el error viejo ya no se muestra como si fuera de este arranque;
  `endGameProcess()` no lanza si el proceso `:game` anterior sigue vivo;
  guarda dentro de `update_vi()`; interruptor temporal «Reevaluar
  texturas (Fix A)» (default ON, separado de «Texturas seguras» que
  sigue OFF) para el A/B en teléfono; el chequeo de versión ya no bloquea
  el arranque; limpieza: sin marcador `.rom_validated_*`, sin rama muerta
  `NotYet`, y la `.corrupta` anterior se conserva en `.corrupta.prev`.
- Novedades frente a la 1.0.1: **un solo APK con USA + Europa** (el código
  generado EU va renombrado con prefijo `eu_`; el runtime compartido
  `*_recomp` se compila una sola vez). Flujo de arranque propio con estados
  visibles en español en la splash y canal único de error
  `logs/last_boot_error.txt` (nunca splash infinita ni vuelta al menú en
  silencio; ROM corrupta → se retira a `.corrupta`, no se borra). Fix de
  texturas Mali (Fix A/B/C en RT64) para las rayas multicolor de ciertos
  suelos/HUD/sprites.

- Novedades frente a la 1.0: corrige que la 1.0 no arrancaba (el auto-start
  antes de `recomp::start()` hacía SIGSEGV en el hilo VI; ahora el
  auto-start es diferido, con modo VI dummy y fallback visible si la ROM
  no es válida). Arranque directo al juego (sin launcher), pantalla de
  carga morada con error y «Reintentar» a los 60 s, iconos táctiles v2
  rediseñados (más grandes, trazo grueso, se leen a tamaño real).
- USA: el juego ya renderiza en el teléfono (captura v0.4: terreno, cascada,
  Eve). El fix de texturas Mali (A/B/C) apunta a las rayas multicolor de
  ciertos suelos/HUD/sprites; la opción «Texturas seguras (Mali)» y el log
  `RT64: tiles:` sirven para aislarlas. No se afirma render al 100% hasta
  probar la 1.1.1 en teléfono.
- EU: el APK unificado está verificado en disco, **pero la región EU no está
  probada en teléfono** (ni el cambio USA ↔ EU sin reinstalar). Menús en
  español, guardado y 50 FPS reales se confirman cuando se pruebe con el ROM
  Europa y se pase el `game.log`.
- Si algo falla, pasa `SSSVRecompiled/logs/game.log` tras 10 s en el título.

## Qué NO subir nunca a GitHub

ROMs (`.z64` / `.n64` / `.v64`), assets extraídos del ROM, keystores
(`debug.keystore`), salidas de build ni logs con rutas personales.
Ver `.gitignore`.

## Licencia / créditos

El juego original es de DMA Design / Rockstar. Este port usa el trabajo
de la comunidad SSSV Recompiled (N64Recomp, RT64, SDL2). No se distribuye
ningún asset del juego.
