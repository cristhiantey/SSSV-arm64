# INFORME BUILD 1.0.1 FINAL — SSSV arm64 (Android, Mali)

**Fecha:** 2026-12-05 (São Paulo) · **Sucesora de 1.0 FINAL (code 11, que NO arrancaba)** · **Paquete:** `com.cristhiantey.sssvrecompiled` (sin cambiar, instala encima de 1.0 sin perder guardados) · **Teléfono objetivo:** Motorola Edge 40 Neo (Dimensity 7030, Mali-G68 MC4, Vulkan del sistema, sin Turnip, sin root)
**ROMs del usuario:** USA 1.0 (SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b`) y Europa (SHA-1 `23710541bb3394072740b0f0236a7cb1a7d41531`) — **no van dentro de los APK**.

## 1. Resultado

| | USA | EU |
|---|---|---|
| Archivo | `~/workspace/your_files/SSSV-arm64-1.0.1.apk` | `~/workspace/your_files/SSSV-arm64-EU-1.0.1.apk` |
| Tamaño | **45.434.395 bytes** | **45.446.683 bytes** |
| SHA-256 | `660a45274210fcfa3820c1529da841597f8c845d7b43809d55820f10e6b4eab1` | `cdbb700e85e63ecd89ac25caac3dfe9cdb99919f5d388e7de0e3aeaf40702969` |
| versionCode / versionName | 12 / **1.0.1** | 12 / **1.0.1** |
| `aapt2 dump badging` | Solo arm64-v8a, MainActivity lanzable, minSdk 30 / targetSdk 36, label «SSSV arm64» | Igual |
| `apksigner verify` | v3 true, 1 firmante | v3 true, 1 firmante |
| `zipalign -c -P 16 4` | OK | OK |
| ROM dentro / Turnip | 0 / 0 | 0 / 0 |
| Marca de agua | «Cristhian Tey» en classes.dex (×2) | Igual |
| Contaminación cruzada | dex: 0 `rom-eu.z64`, 0 `sssv.n64.eu`; .so: 0 rastros de EU | dex: 0 `rom-us.z64`, 0 `sssv.n64.us`; .so: 0 rastros de USA |

Los dos APK comparten paquete: instalar uno sustituye al otro; los guardados no chocan (nombres distintos por `game_id`). Los APK 1.0 siguen en `~/workspace/your_files/` sin tocar, por si hace falta volver atrás.

## 2. Causa raíz — por qué 1.0 no arrancaba (y 1.0-beta sí)

Dos causas, convergentes entre los 3 investigadores, ambas verificadas en código antes de tocar nada. (Los números de línea de §2 son los de 1.0; en §3 son los de 1.0.1, que se desplazaron por los propios fixes.)

### 2.1 Principal: SIGSEGV en el hilo VI (explica que fallen las 2 regiones con ROM válido)

Cadena verificada:

1. `main.cpp:1491` (1.0) llamaba `recomp::start_game()` **antes** de `recomp::start()`. `start_game()` (`librecomp/src/recomp.cpp:538-544`) pone `game_status=Running` y `notify_all()`; desde ahí `ultramodern::is_game_started()` es `true` (`recomp.cpp:547`).
2. `recomp::start()` arranca el hilo del juego → `preinit()` → `init_events()` (`ultrainit.cpp:24-30`) lanza el hilo VI al final (`events.cpp:613`, `vi.thread = std::thread{vi_thread_func}`).
3. El primer tick VI es inmediato (`events.cpp:193`, `total_vis=0`). En `vi_thread_func` (`events.cpp:217-225`), si `!is_game_started()` se llama `set_dummy_vi()`, pero con auto-start ya es `true`, así que **no corre**.
4. `events.cpp:233` llama `update_vi()` (`events.cpp:73-80`), que hace `next_mode = next_state->mode` (`nullptr`: `events_context` estático inicializado a cero, `events.cpp:138`) y lee `next_mode->comRegs / fldRegs` → **SIGSEGV cerca de 0**.
5. El único otro sitio que pone `mode` es `osViSetMode()` (`events.cpp:462-469`), solo llamado por el juego tras `load_stored_rom()` (~8 MB + hash) → `init()` → entrypoint: no llega al primer tick.
6. En beta, `start_game()` se llamaba desde el launcher **segundos después**, con el modo dummy ya fijado por ticks anteriores. Por eso beta arrancaba y 1.0 no.

### 2.2 Secundaria: ROM inválido → muerte silenciosa (explica el caso ROM cruzado/corrupto)

- `MainActivity.hasRom()` solo comprobaba existencia del archivo; `GameActivity` pasa siempre `--start` y `--rom rom.z64` si existe.
- `sssv_android_select_rom_if_any()` (`android-port/host/src/sssv_android_frontend.cpp:156-199`): el marcador `.rom_validated` era solo `"<tamaño> <mtime-ms>"`, no hash; con `--start` y ROM inválido, `main.cpp:1472-1474` hacía `return EXIT_FAILURE` antes de `recomp::start()` → splash esperando `nativeHasPresented()` para siempre.
- Si el marcador mentía y pasaba, `recomp::start()` → `check_all_stored_roms()` **borra** el guardado si el hash no coincide (`recomp.cpp:198-205`), y el hilo del juego en `wait_for_game_started()` (`recomp.cpp:702-716`) hacía `load_stored_rom()` → `false` → solo mostraba `message_box` (SDL, bloqueante en Android) y **continuaba** a `init()`/entrypoint con ROM vacío → `do_rom_read()` (`pi.cpp:64-72`) lee un vector vacío, asserts compilados fuera (NDEBUG) → SIGSEGV.
- En beta el launcher calculaba `is_rom_valid()` y el botón era "Load ROM" si era inválido (`ui_launcher.cpp:380, 450-467`); `start_game` era inalcanzable con ROM malo.
- Trampa de cruce: `rom.z64` era compartido y región-agnóstico; `prepareFolder()` solo lo borraba si el guardado de esa región existía, era más nuevo y tenía **la misma longitud** (`MainActivity.java:274-279` en 1.0). Instalar EU sobre USA (mismo paquete) con `rom.z64` USA remanente → `IncorrectRom` (error 3) → `EXIT_FAILURE`.

## 3. Qué se cambió (archivo:línea; EU = misma línea salvo que se diga)

### 3.1 Hilo VI a prueba de nullptr — `upstream/lib/N64ModernRuntime/ultramodern/src/events.cpp` (compartido USA/EU: `eu-tree/lib` es enlace a `upstream/lib`, verificado)

Dos defensas, como pedía la tarea:

- **Inicialización** (`events.cpp:623-636`, en `init_events()`, antes de lanzar el hilo VI): los dos `ViState` nacen con `mode = &dummy_mode`, `control = dummy_mode.comRegs.ctrl` y `framebuffer = 0x80700000` (igual que `set_dummy_vi()`, `events.cpp:452-461`). El primer tick ya es seguro aunque el juego aún no haya llamado a `osViSetMode()`.
- **Guarda por tick** (`events.cpp:216-230`, en `vi_thread_func()`): la condición pasa a `if (!is_game_started() || get_next_state()->mode == nullptr)`; el trabajo dummy (`DummyWorkloadAction`) solo se encola sin juego, como antes.
- **No se añadió guarda dentro de `update_vi()`** (tercera defensa propuesta): `dummy_mode` se define en `events.cpp:423`, después de `update_vi()` (línea 73); haría falta mover su definición. Con la inicialización antes del hilo + la guarda por tick, **todos** los caminos a `update_vi()` tienen `mode != nullptr` (`update_vi()` solo se llama desde `vi_thread_func:236` y el único otro escritor de `mode` es `osViSetMode()`). Dos defensas cubren el fallo; documentado, no omitido por descuido.

### 3.2 Auto-start diferido — `upstream/src/main/main.cpp` y `work/rea-eu-100/eu-tree/src/main/main.cpp` (idénticos salvo hash/`game_id`/`internal_name`)

- **Eliminado** el `recomp::start_game()` previo a `recomp::start()` (`main.cpp:1513-1520` ahora solo explica por qué no se llama ahí).
- **Nuevo disparo en `update_gfx()`** (`main.cpp:224-255`, corre cada ~1 ms en el hilo principal **dentro** de `recomp::start()`): una sola vez, y solo con el contexto RT64 creado (`sssv_rt64_app != nullptr`), si `sssv_android_start_directly()` (`--start`) y `recomp::is_rom_valid(game_id)`:
  `recompui::update_game_mod_id(mod_game_id)` → si `recomp::mods::game_mode_count(mod_game_id, false) == 0` → `recomp::start_game(game_id, {})` + `recompui::hide_all_contexts()` + log `[SSSV][BOOT] auto-start: launcher saltado…`. Es el orden exacto del clic "Start Game" (`ui_launcher.cpp:457-465`).
- Por qué el punto es correcto: `recomp::start()` (`recomp.cpp:837-914`) ya hizo, en este orden, `check_all_stored_roms()` (`:837`, así `is_rom_valid()` es verdad), `create_gfx()` (`:853`, ventana, renderer, `init_hook` → `create_menus()`) y `recomp::mods::initialize_mods()` + `scan_mods()` (`:865-866`, así `game_mode_count()` es exacto). Idéntico a beta, sin launcher visible. Si hay modos de juego, no se auto-arranca y queda el launcher (`[SSSV][BOOT] auto-start NO: hay modos de juego…`). Si la ROM no es válida, tampoco (`[SSSV][BOOT] auto-start NO: ROM no válida…`).
- `version_string`: `"1.0.0"` → `"1.0.1"` (`main.cpp:94`, ambos árboles).
- `extern std::vector<recomp::GameEntry> supported_games;` (`main.cpp:111-113`, ambos árboles): `update_gfx()` está antes de la definición de `supported_games` (línea 1037); sin esto el build fallaba con `use of undeclared identifier 'supported_games'` (3 errores; fue el único error de compilación de 1.0.1 y se corrigió así).

### 3.3 `wait_for_game_started()` ya no continúa con ROM vacío — `upstream/lib/N64ModernRuntime/librecomp/src/recomp.cpp:709-740` (compartido USA/EU)

- Si `load_stored_rom()` falla: se escribe el motivo en `SSSVRecompiled/logs/last_boot_error.txt` (`get_config_path()/logs/`, se crea el directorio), log `[SSSV][BOOT] ROM guardada no válida, volviendo al launcher (sin init)`, y —siguiendo el patrón del error de mods que ya existía debajo (`recomp.cpp:775`)— `game_status.store(GameStatus::None); return false;`. El hilo del juego vuelve a esperar en `wait_for_game_started()`: **vuelve al launcher, nunca a `init()`/entrypoint con ROM vacío**.
- En Android **no** se muestra el `message_box` de SDL (bloqueante); en escritorio sí se conserva.
- Si la ROM carga bien, se borra un `last_boot_error.txt` anterior, si lo había (`recomp.cpp:735-739`).
- `recomp.cpp` ya incluía `<fstream>`; no hizo falta tocar includes.

### 3.4 Marcador de ROM por región y versión — `android-port/host/src/sssv_android_frontend.cpp` y `work/rea-eu-100/eu-host/src/sssv_android_frontend.cpp` (el `.h` EU es enlace al USA)

- `sssv_android_set_app_version(version_string)` (nueva, `frontend.h` + `frontend.cpp:65-67`; la llama `main()` tras `sssv_android_setup_data_dir`, `main.cpp:1264-1266`): el marcador pasa a ser `.rom_validated_us_1.0.1` / `.rom_validated_eu_1.0.1` (`frontend.cpp:83`). **El primer arranque de cada versión no encuentra su marcador y hashea la ROM entera**; un marcador de 1.0 no sirve en 1.0.1. Sin versión, no hay marcador (siempre se hashea).
- Matiz documentado en código: el marcador solo salta la comprobación redundante de `select_rom_if_any()`; `recomp::start()` vuelve a hashear siempre (`check_all_stored_roms()`, `recomp.cpp:808`), y el auto-start diferido mira `is_rom_valid()` **después** de `start()`. Un marcador mentiroso ya no puede colar una ROM mala.
- Con `--start` y ROM rechazada (por `--rom` o por guardado inválido), log `[SSSV][BOOT] auto-start RECHAZADO: ROM no válida` antes de `return false` (`frontend.cpp:191, 229`).

### 3.5 ROM por región + aviso de región cruzada — `MainActivity.java` (USA y EU; solo difieren región/hash/nombres)

- `ROM_FILE = "rom-us.z64"` / `"rom-eu.z64"` (`MainActivity.java:71`); `hasRom()`, `importRom()` y `GameActivity.getArguments()` usan `ROM_FILE` (el parcial es `ROM_FILE + ".part"`).
- `prepareFolder()`: la copia por región se borra **siempre** que el guardado exista (se quitó la condición de igual longitud). El `rom.z64` heredado de 1.0 se migra a `ROM_FILE` solo si su nombre interno de cabecera (offset `0x20`, `romInternalName()`, `MainActivity.java:456`) es de **esta** región y aún no hay guardado ni copia; si es de la **otra** región, no se toca y `updateRomStatus()` avisa en español: «La ROM guardada es de la versión Europa/USA y esta app necesita la ROM USA/Europa. Toca «Elegir ROM» y elige la correcta.» (`MainActivity.java:474`).
- `importRom()`: borra `STORED_ROM`, **todos** los `.rom_validated*` (`deleteRomValidatedMarkers()`, `MainActivity.java:580`) y el `rom.z64` heredado; al elegir ROM nueva, el contador de fallos se pone a cero.

### 3.6 Contador persistente de fallos de arranque — `MainActivity.java` (USA y EU)

- `SharedPreferences "sssv_boot"`: `last_start_ms` + `last_start_counted` (se anotan en cada `startGame()`, `MainActivity.java:808`) y `auto_start_failures`.
- `noteLastStartOutcome()` (`MainActivity.java:247`, llamada en `onResume` antes de `maybeAutoStart()`): al volver al menú, si el juego llegó a presentar (`logs/boot_ok.txt` con fecha posterior al intento, escrito por `GameActivity` al quitar la splash) o se salió por el menú de pausa (`showMenu`), el contador se pone a cero; si se volvió sin presentar, cuenta un fallo; intentos de hace >10 min se descartan sin contar.
- `maybeAutoStart()` (`MainActivity.java:219`): con **2 fallos seguidos no se reintenta solo** — menú con «El juego no arrancó dos veces seguidas. No se reintentará solo. Revisa que la ROM sea la USA/EU… o toca «Elegir ROM» para cambiarla.»; con 1 fallo, aviso y espera a JUGAR. JUGAR manual sigue disponible siempre. Esto sustituye al campo `lastAutoStartMs` (se perdía al recrearse `MainActivity`).

### 3.7 Splash con timeout real — `GameActivity.java` (USA y EU, idénticas)

- A los **~25 s sin primer fotograma**, la splash se convierte en vista de error (`showSplashError()`, `GameActivity.java:271`): motivo de `logs/last_boot_error.txt` si existe (`readBootError()`, `:295`), si no «El juego no arrancó. Revisa que la ROM sea la correcta.»; botones **«Volver al inicio»** (ya existía) y **«Reintentar»** (`btn_primary`, reinicia vía `restartWith(RESTART_ONLY)`). El aviso «Sigue cargando…» de los 15 s se conserva y no pisa el error. Nunca más splash infinita (con proceso vivo).
- `hideSplash()` (`GameActivity.java:244`) escribe `logs/boot_ok.txt`: es la señal que usa `MainActivity` para saber que el arranque **no** falló.
- `getArguments()` pasa `MainActivity.ROM_FILE` en vez de `rom.z64`.

### 3.8 Versión visible

- `SettingsActivity.java` (USA y EU): pie «Cristhian Tey · SSSV arm64 · **1.0.1**».
- `version_string` nativa `"1.0.1"` (§3.2); la versión del APK la pone `aapt2 link` en el empaquetado (code 12 / 1.0.1).

### 3.9 Lo que NO se tocó

Texturas, FPS, iconos táctiles v2, lógica de guardado/restauración, Mods, ni el render. Solo arranque/validación/fallback.

## 4. Build

| Paso | Resultado | Log |
|---|---|---|
| Build nativo USA (`work/build_native_usa_1.0.1.sh all`, NDK r28c, `-j2`, TMPDIR en disco) | BUILD_NATIVE_USA_1_0_1_OK; .so 15.889.056 bytes (strip) | `work/logs/cmake_build_usa_1_0_1.log` |
| Empaquetado USA (`android-port/build/package_apk_sssv_1.0.1.sh`, code 12 / 1.0.1) | PACKAGE_OK | `work/logs/package_usa_1.0.1.log` |
| Build nativo EU (`work/rea-eu-100/build_native_eu.sh all`, -j2) | BUILD_NATIVE_EU_OK; .so 15.905.104 bytes (strip) | `work/rea-eu-100/logs/cmake_build_eu.log` |
| Empaquetado EU (`work/rea-eu-100/package_apk_sssv_eu_1.0.1.sh`, code 12 / 1.0.1) | PACKAGE_OK | `work/logs/package_eu_1.0.1.log` |

Incidencias de build: el primer build USA falló solo en `main.cpp` (3 errores `supported_games` no declarado en `update_gfx()`); se corrigió con el `extern` de §3.2 y el segundo build pasó limpio. Los únicos warnings son preexistentes de terceros (sse2neon, rabbitizer); **0 warnings en los archivos tocados**. El fix de `events.cpp`/`recomp.cpp` es compartido vía enlace `eu-tree/lib -> upstream/lib` (verificado: el build EU recompiló desde ese enlace y su `.so` lleva las cadenas del fix y 0 rastros de USA).

Verificación de cadenas en los `.so` empaquetados (extraídos del APK): USA `auto-start: launcher saltado`, `auto-start NO`, `auto-start RECHAZADO`, `volviendo al launcher`, `last_boot_error.txt`, `sssv.n64.us.1.0`, `.rom_validated_us_`, `1.0.1`; EU lo mismo con `sssv.n64.eu.1.0` y `.rom_validated_eu_`, 0 rastros de USA. En `classes.dex` de ambos: `auto_start_failures`, `boot_ok.txt`, `Reintentar`, `dos veces seguidas`, `1.0.1`, y `rom-us.z64` (USA) / `rom-eu.z64` (EU) con 0 de la otra región.

## 5. Qué debe probar el usuario en el teléfono

Hacer USA y EU **por separado** (instalar uno sustituye al otro; los guardados no chocan). Antes de cada prueba, pasar `SSSVRecompiled/logs/game.log` (y `logs/last_boot_error.txt` si existe).

1. **Arranque directo con ROM guardada válida (USA y EU):** abrir la app con la ROM ya guardada: splash morada y luego el juego, **sin** launcher de PC. Buscar en `game.log`: `[SSSV][BOOT] auto-start: launcher saltado, entrando directo al juego t+…ms` y `[SSSV][BOOT] first present t+…ms`. **Y que NO haya SIGSEGV en el hilo VI** (antes el fallo era ahí, en los primeros ms).
2. **Sin ROM:** borrar/renombrar la ROM guardada (`sssv.n64.us.1.0.z64` / `sssv.n64.eu.1.0.z64` y `rom-us.z64` / `rom-eu.z64`): debe salir solo el selector de ROM; elegirla → entra directo. En `game.log`, la primera vez de 1.0.1 debe verse la validación completa (el marcador de 1.0 ya no sirve).
3. **ROM de la otra región:** con la app USA instalada, dejar un `rom.z64` USA viejo (o elegir la ROM EU en el selector): la app USA debe **rechazarla visiblemente** — en el menú, «La ROM guardada es de la versión Europa y esta app necesita la ROM USA…», y en `game.log` `[SSSV][BOOT] auto-start RECHAZADO: ROM no válida`. Lo mismo al revés con EU. **Nunca** debe quedarse en splash infinita ni cerrarse sin mensaje.
4. **Fallo 2 veces seguidas:** con una ROM inválida (p. ej. otro juego con cabecera N64), intentar entrar 2 veces: la segunda vez el menú debe decir «El juego no arrancó dos veces seguidas. No se reintentará solo…» y **no** reintentar solo; JUGAR manual sigue disponible y «Elegir ROM» también. Al elegir una ROM válida, el contador se resetea.
5. **Splash con error:** si el juego tarda >25 s sin presentar (p. ej. ROM corrupta que el nativo rechaza en `start()`), la splash debe mostrar el error en español con «Reintentar» y «Volver al inicio», no quedarse en «Cargando el juego…».
6. **Salir y volver:** pausa ☰ → «Salir al inicio»: quedarse en el menú sin re-entrar solo; tocar JUGAR vuelve al juego. Cambiar ROM desde ahí.
7. **Lo de siempre (sin regresiones):** iconos táctiles v2, ajustes rápidos en pausa, copias de partida, 50 FPS en EU / 60 FPS en USA, menús en español en EU.

## 6. Líneas del game.log que confirman el arranque

```
[SSSV][BOOT] main() t+…ms
[SSSV][BOOT] ROM validada t+…ms            (o "ROM validated in …ms")
[SSSV][BOOT] recomp::start() t+…ms (launcher + RT64 setup + shader cache)
[SSSV][BOOT] auto-start: launcher saltado, entrando directo al juego t+…ms
[SSSV][BOOT] first present t+…ms
```

Y **ausencia** de SIGSEGV en el hilo VI (en 1.0 el proceso moría antes de `first present`). Si el auto-start no dispara, debe verse en su lugar `[SSSV][BOOT] auto-start NO: ROM no válida…` o `[SSSV][BOOT] auto-start RECHAZADO: ROM no válida`, y el launcher queda visible (comportamiento beta, no un cuelgue).

## 7. Para GitHub 1.0.1

Carpeta `~/workspace/sssv-recompilado-apk/github-1.0.1/` (antes `github-1.0/`): README + PARA_GITHUB.md actualizados a v1.0.1 (tag `v1.0.1`, nombres/SHA/tamaños/code 12 de ambos APK, instalación y estado honesto). Los 2 APK van como **assets de la release, no commiteados**. Nada subido por el agente: lo sube el usuario desde su cuenta cristhiantey (la conexión vinculada no puede crear releases ni adjuntar binarios). La 1.0.1 es code 12; la siguiente versión, code 13 o superior.

## 8. Honestidad

Render al 100% y EU en teléfono **SIN confirmar** hasta que el usuario pruebe ambos APK en su Edge 40 Neo y pase el `game.log` — como en la 1.0, solo cambia que el arranque y los fallbacks sí están verificados en código y compilación. **No se pudo reproducir el fallo sin `game.log` del teléfono**: la corrección es la más segura según el código (dos defensas VI + auto-start diferido con el orden exacto de beta + fallback visible en cada camino de fallo). Si el juego no arranca, lo que falta es exactamente esto: `SSSVRecompiled/logs/game.log` completo tras el intento, y `logs/last_boot_error.txt` si existe — con eso se ve en qué línea se quedó (`auto-start NO/RECHAZADO`, `volviendo al launcher`, o un cuelgue nuevo).
