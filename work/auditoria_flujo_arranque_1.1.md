# Auditoría del flujo completo de arranque — SSSV arm64 (1.1)

**Fecha:** 2026-12-05 (São Paulo) · **Árbol auditado:** `~/workspace/sssv-recompilado-apk/` en su estado actual (**1.0.1, code 12**, `version_string = "1.0.1"`, `upstream/src/main/main.cpp:94`) · **APK de referencia en disco:** `~/workspace/your_files/SSSV-arm64-1.0.1.apk` (45.434.395 bytes, SHA-256 `660a4527…`), `SSSV-arm64-1.0.apk` (code 11), `SpaceStationSiliconValley-Mali-v0.4.apk` (code 4).
**Método:** lectura directa del código citado (no memoria). Cada paso lleva `archivo:línea` del árbol 1.0.1. **No se modificó código.**
**Alcance:** USA (`sssv.n64.us.1.0`) como flujo principal; EU (`sssv.n64.eu.1.0`, árbol `work/rea-eu-100/eu-tree/`, `eu-host/`) solo donde difiere.

## 0. Resumen ejecutivo

**El flujo 1.0.1 es correcto en su orden y arranca por el camino del clic "Start Game"**, con dos defensas VI y salida visible a los 25 s. Pero **sigue habiendo caminos de fallo silencioso fuera del camino feliz**, todos antes o después del primer present:

1. **Causa raíz de 1.0 (probada en código + binario):** `recomp::start_game()` se llamaba **antes** de `recomp::start()` (`main.cpp:1491` en 1.0, según `INFORME_BUILD_1.0.1_FINAL.md` §2.1; el árbol 1.0 ya no existe, ver §2.5). Eso ponía `game_status = Running` antes de que existiera el hilo VI; el primer tick VI llamaba `update_vi()` con `next_state->mode == nullptr` (`events_context` estático a cero) → **SIGSEGV cerca de 0 en el hilo VI, antes del primer fotograma**. En v0.4 / 1.0-beta `start_game()` solo se llamaba desde el launcher, segundos después, con el modo dummy ya fijado por ticks anteriores: por eso arrancaban.
2. **Causa secundaria de 1.0:** ROM inválida/cruzada → `main()` hacía `return EXIT_FAILURE` **antes** de `recomp::start()` → el proceso `:game` terminaba y la splash esperaba `nativeHasPresented()` para siempre (splash infinita). 1.0.1 lo mitiga (contador de fallos + error a 25 s) pero **no lo elimina del todo**: ese `EXIT_FAILURE` previo a `recomp::start()` sigue existiendo (`main.cpp:1509-1511`) y en ese camino **no se escribe `last_boot_error.txt`**, así que la vista de error de 25 s no puede mostrar el motivo y la actividad simplemente se cierra (ver F2).
3. **Residual más grave en 1.0.1:** `sssv_has_presented` se pone a `true` con **cualquier** present de RT64 — incluido el workload dummy y el propio launcher — no solo con un fotograma del juego. La splash se quita y se escribe `boot_ok.txt` aunque el juego no haya arrancado; un cuelgue/SIGSEGV posterior ya no cuenta como fallo de arranque (F7).
4. **Otros `message_box` de SDL siguen sin puerta Android** (error de mods, fallo de renderer, fallo de audio, fallo de reserva de memoria): bloquean el hilo que los llama y el usuario no ve nada útil detrás de la splash (F5).
5. **`check_stored_rom()` / `load_stored_rom()` borran el ROM guardado cuando el hash no coincide** sin copia ni aviso en español: el usuario pierde su ROM almacenada y el menú solo dice "Elige tu ROM" (F6).

**Veredicto para 1.1:** no tocar el orden del auto-start diferido (es correcto); cerrar F2, F5 y F7 y el borrado destructivo F6. Detalle en §5.

### Convenciones

- `SSSVRecompiled/` = `/storage/emulated/0/SSSVRecompiled/` (`MainActivity.gameFolder()`, `MainActivity.java:293`).
- Proceso `:game` = `GameActivity` corre en proceso propio (`AndroidManifest.xml`: `android:process=":game"` en `GameActivity`); `MainActivity` corre en el proceso principal. Matar `:game` no mata el menú.
- "Launcher" = menú RmlUi/RecompFrontend construido en `create_menus()`; "juego iniciado" = `ultramodern::is_game_started()` (`game_status != None`).
- Líneas "1.0:…" son reconstrucción (el fuente 1.0 fue sobrescrito por 1.0.1); se marcan como tales y se apoyan en binario (§2.5).

---

## 1. Mapa paso a paso del flujo de arranque (1.0.1)

### Paso 0 — Proceso principal: `MainActivity.onCreate` / `onResume` / `prepareFolder`

| | |
|---|---|
| **Archivo:línea** | `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/MainActivity.java:117-127` (`onCreate`), `:192-210` (`onResume`), `:319-385` (`prepareFolder`), `:450-452` (`hasRom`), `:473-487` (`updateRomStatus`) |
| **Qué hace** | `onCreate` fija horizontal, infla el menú, registra listeners (JUGAR → `startGame()`, ROM, Mods, Ajustes, Informe), lee `EXTRA_SHOW_MENU`, atiende `EXTRA_RESTORE_SLOT`. `onResume`: si falta "All files access" pide permiso y **retorna sin preparar ni auto-arrancar**; si no, `prepareFolder(gameFolder())`, `updateRomStatus()`, `noteLastStartOutcome()`, `maybeAutoStart()`. `prepareFolder`: crea `mods/`, `portable.txt`, escribe defaults; borra la copia por región `rom-us.z64` si ya existe el guardado `sssv.n64.us.1.0.z64`; migra `rom.z64` heredado de 1.0 solo si su nombre interno (offset `0x20`) es de esta región; copia `assets/` solo si cambia la versión (marca `.version`), si no, sale rápido. |
| **Qué puede romperlo** | Sin permiso de archivos: menú bloqueado con diálogo (visible, correcto). `prepareFolder` lanza `IOException` → `onResume` la captura, pone el texto en `romStatus` y **sigue a `maybeAutoStart()` igualmente** (el `try/catch` no retorna): si la carpeta quedó a medias (p. ej. `portable.txt` no creado), el arranque nativo posterior falla por rutas sin que el menú lo sepa. `romInternalName()` (`:456-471`) lee solo 0x34 bytes y devuelve `null` si el archivo es más corto: un `rom.z64` truncado de la otra región no se marca como `legacyOtherRegionRom` y cae en el caso genérico "Elige tu ROM". La migración de `rom.z64` usa `renameTo()` sin comprobar el resultado. |
| **Señal visible / log** | `romStatus`: "ROM lista ✓" o "Elige tu ROM… (USA)"; si la ROM guardada es de la otra región: "La ROM guardada es de la versión Europa y esta app necesita la ROM USA…" (`:473-480`). `logs/boot.txt`: `[BOOT] MainActivity prepareFolder …ms`. |

### Paso 1 — Decisión de auto-entrada: `noteLastStartOutcome` + `maybeAutoStart`

| | |
|---|---|
| **Archivo:línea** | `MainActivity.java:221-245` (`maybeAutoStart`), `:247-277` (`noteLastStartOutcome`), `:802-815` (`startGame` anota el intento) |
| **Qué hace** | `startGame()` escribe en `SharedPreferences "sssv_boot"` `last_start_ms = ahora` y `last_start_counted = false` **antes** de lanzar `GameActivity`. Al volver al menú, `noteLastStartOutcome()` (en `onResume`, antes de `maybeAutoStart`) decide: si existe `logs/boot_ok.txt` con fecha ≥ `last_start_ms` **o** se salió por pausa (`showMenu`) → contador a 0; si el intento tiene >10 min → se descarta sin contar; si no → `auto_start_failures + 1`. `maybeAutoStart()`: no entra si `showMenu`, `busy` o no hay ROM; con ≥2 fallos muestra el texto de "no se reintentará solo" y no entra; con 1 fallo avisa y espera a JUGAR; con 0 entra directo con `startGame()`. |
| **Qué puede romperlo** | El contador es persistente (correcto en 1.0.1; en 1.0 era un campo que se perdía al recrearse la actividad). Pero `boot_ok.txt` se escribe al **primer present cualquiera** (ver paso 15 / F7): un arranque que presentó el launcher o el dummy y luego murió cuenta como **éxito** y resetea el contador. `boot_ok.txt` nunca se borra ni se invalida por versión: un `boot_ok.txt` viejo con `mtime` posterior a `last_start_ms` es casi imposible (el intento es "ahora"), salvo reloj del sistema hacia atrás. Si el usuario mata la app desde Recientes o el sistema mata el proceso principal, `noteLastStartOutcome` no corre hasta el próximo `onResume`, y el intento queda pendiente (se cuenta entonces, con la regla de 10 min). Si `GameActivity` nunca llega a arrancar (fallo de carga de `.so`, paso 4), el intento sí se cuenta como fallo al volver — correcto, pero el mensaje genérico culpa a la ROM (F2/F8). |
| **Señal visible** | 0 fallos: entra directo sin texto. 1 fallo: "El juego no arrancó. Revisa que la ROM sea la USA… y toca JUGAR…". 2 fallos: "El juego no arrancó dos veces seguidas. No se reintentará solo…" + "…o toca «Elegir ROM»…". JUGAR manual sigue disponible siempre. |

### Paso 2 — `startGame()` / `endGameProcess()` / elección de ROM

| | |
|---|---|
| **Archivo:línea** | `MainActivity.java:802-838` (`startGame`, `endGameProcess`), `:524-578` (`importRom`), `:580-591` (`deleteRomValidatedMarkers`), `:450-452` (`hasRom`) |
| **Qué hace** | `startGame()`: si no hay ROM → `pickRom()` (selector `ACTION_OPEN_DOCUMENT`); si no, anota el intento, mata el proceso `:game` anterior (`endGameProcess()`: `killProcess(pid)` + `Thread.sleep(300)` en el hilo UI) y lanza `GameActivity`. `importRom()`: copia el URI elegido a `rom-us.z64.part` y lo renombra a `rom-us.z64`; **solo valida los 4 primeros bytes** (`isN64Header`: `0x80371240 / 0x37804012 / 0x40123780`); borra el guardado `sssv.n64.us.1.0.z64`, todos los `.rom_validated*` y el `rom.z64` heredado; resetea el contador de fallos y entra directo con `startGame()`. |
| **Qué puede romperlo** | `importRom` **no comprueba nombre interno ni hash ni tamaño**: cualquier ROM N64 (otro juego, otra región, truncada a >4 bytes) pasa el filtro Java y solo la rechaza el nativo después (paso 8), tras un intento fallido completo. `endGameProcess()` duerme 300 ms en el hilo UI y no verifica que el proceso haya muerto: si el sistema tarda más, la nueva `GameActivity` puede reutilizar el proceso `:game` aún vivo, donde SDL/`main()` ya corrió una vez ("el juego solo arranca una vez por proceso", comentario en el propio código) → arranque colgado sin mensaje claro. `hasRom()` solo comprueba existencia de archivo, no validez. |
| **Señal visible** | "Copiando la ROM…"; error por Toast ("Ese archivo no es una ROM de N64." / "No se pudo copiar la ROM: …"). Tras importar, entra directo al juego sin confirmación intermedia. |

### Paso 3 — `GameActivity.onCreate`: log, escala, SDL, splash

| | |
|---|---|
| **Archivo:línea** | `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/GameActivity.java:63-148` (`onCreate`), `:486-488` (`getLibraries`), `:510-525` (`getArguments`), `:150-236` (`showSplash`) |
| **Qué hace** | `GameLog.begin(this)` reinicia `SSSVRecompiled/logs/game.log` con cabecera (versión, modelo, SoC, Android, ABI) y fija `SSSV_LOG_FILE` para el nativo; añade `[BOOT] GameActivity onCreate` + `boot.txt` de `MainActivity`. Lee `SSSV_RES_SCALE` desde la resolución de pantalla y `SettingsActivity.resolutionScale()`. `super.onCreate()` (SDLActivity) carga `libSDL2.so` + `libSssvRecomp.so` (`getLibraries()`, `:486`) y arranca el hilo SDL. Añade `TouchControlsView`, fija horizontal (`setOrientationBis`, `:505`), `showSplash()` (pantalla morada "SSSV arm64 / Cargando el juego…" + "‹ Volver al inicio"), pide la tasa de refresco. |
| **Qué puede romperlo** | Si `loadLibrary` falla (`UnsatisfiedLinkError`, ABI incorrecta, `.so` corrupto), `super.onCreate()` lanza y la actividad muere con el diálogo de Android "la app se detuvo": **no hay splash, no hay `last_boot_error.txt`, no hay `game.log` útil** más allá de la cabecera; el contador de MainActivity lo contará como fallo genérico de ROM. `GameLog.begin()` sobrescribe `game.log` en cada intento: el log del intento anterior se pierde (solo queda lo que el usuario haya enviado antes). La splash se añade **después** de `super.onCreate()`: si SDL tarda en crear la ventana, hay un instante de pantalla negra antes de la splash (aceptable). |
| **Señal visible / log** | Splash morada. `game.log`: cabecera + `[BOOT] GameActivity onCreate (elapsedRealtime …ms)` + `[BOOT] MainActivity prepareFolder …`. |

### Paso 4 — Hilo SDL: `SDLMain` → `nativeRunMain` → `SDL_main` (= `main()`)

| | |
|---|---|
| **Archivo:línea** | `upstream/tools/SDL2/android-project/app/src/main/java/org/libsdl/app/SDLActivity.java:1874-1895` (`SDLMain.run`), `:294-296` (`getArguments` base), `upstream/src/main/main.cpp:17-45` (renombrado `main` → `SDL_main`), `android-port/host/src/android_main.cpp:170-186` (nota `SSSV_RT64`) |
| **Qué hace** | SDL crea el hilo `SDLMain`, que llama `nativeRunMain("libSssvRecomp.so", "SDL_main", getArguments())`. `getArguments()` de `GameActivity` (`:510-525`) devuelve `["--data", <SSSVRecompiled>, "--start"]` y, si existe `rom-us.z64`, `["--rom", <ruta>]`. Como `SDL_MAIN_HANDLED` está **indefinido** en Android, `<SDL_main.h>` define `main` como `SDL_main`; `main()` en `upstream/src/main/main.cpp:1258` es el punto de entrada real. Cuando `SDL_main` retorna (cualquier `EXIT_FAILURE` o `EXIT_SUCCESS`), `SDLMain` hace `finish()` de la actividad: **el proceso `:game` no se queda en la splash; la actividad se cierra y se vuelve a `MainActivity`**. |
| **Qué puede romperlo** | Es el punto clave del fallo silencioso F2: un `return EXIT_FAILURE` en `main()` **antes** de `recomp::start()` no deja a la splash esperando (la actividad termina), pero tampoco deja ningún mensaje en pantalla: el usuario ve un flash de splash y vuelve al menú. La splash de 25 s solo existe si el proceso `:game` sigue vivo (bucle `recomp::start()` corriendo). |
| **Señal visible** | Ninguna propia; el retorno se traduce en "vuelta al menú" y lo interpreta `noteLastStartOutcome()` (paso 1). |

### Paso 5 — `main()`: redirección de salida y parseo de argumentos

| | |
|---|---|
| **Archivo:línea** | `upstream/src/main/main.cpp:1258-1266` (`main`, `sssv_android_redirect_output`, `sssv_android_setup_data_dir`, `sssv_android_set_app_version`), `android-port/host/src/android_main.cpp:130-204` (`sssv_android_redirect_output`, crash handler), `android-port/host/src/sssv_android_frontend.cpp:137-176` (`sssv_android_setup_data_dir`) |
| **Qué hace** | `sssv_android_redirect_output()`: `stdout/stderr` → pipe → logcat + `SSSVRecompiled/logs/game.log` (`SSSV_LOG_FILE`); instala handler para `SIGSEGV/SIGBUS/SIGABRT/SIGILL/SIGFPE` que escribe señal + backtrace (64 frames) en el log y re-lanza la señal. `sssv_android_setup_data_dir()`: parsea `--data/--rom/--start`; fija `HOME = <SSSVRecompiled>` (RT64 guarda en `$HOME/.rt64`) y `chdir()` allí; sin `--data`, sigue con rutas por defecto y solo lo registra en stderr. `sssv_android_set_app_version("1.0.1")` ata el marcador de ROM validada a la versión. Marca `[SSSV][BOOT] main() t+…ms`. |
| **Qué puede romperlo** | Si `chdir()` falla, solo hay un `fprintf(stderr, ...)` y el flujo sigue: `portable.txt`, `assets/`, `mods.json`, `recompcontrollerdb.txt` y los guardados se resolverían contra el directorio de trabajo equivocado. El crash handler hace `usleep(150000)` y luego `raise(sig)`: si el fallo es en el hilo VI, el log registra el backtrace pero el proceso muere igual; la splash muere con él (paso 4). Sin `SSSV_LOG_FILE` (si `GameLog.begin()` falló), `log_fd` queda en -1 y el backtrace solo va a logcat, no a `game.log`. |
| **Señal visible / log** | `[SSSV][BOOT] main() t+0ms`; `[android] data dir: … (rom: …, start: 1)`; `*** Crash: signal …` + backtrace en `game.log` si hay crash. |

### Paso 6 — `main()`: audio, registro del juego, config, callbacks

| | |
|---|---|
| **Archivo:línea** | `upstream/src/main/main.cpp:1277-1280` (versión), `:1330-1380` (`reset_audio`, `register_config_path`, `register_game`, `init_config`, callbacks de launcher), `:1387-1460` (lambda `create_render_context`), `:1462-1500` (callbacks gfx/audio/input/threads/error) |
| **Qué hace** | Valida `version_string` con `recomp::Version::from_string` (si falla: `message_box` + `EXIT_FAILURE`). `SDL_InitSubSystem(SDL_INIT_AUDIO)` + `reset_audio(48000)`; carga `recompcontrollerdb.txt`; registra fuentes; `launcher_music::init` (el WAV de 21 MB se decodifica en hilo aparte); `recomp::register_config_path(get_app_folder_path())` (con `portable.txt`, la carpeta de la app es `SSSVRecompiled/`); `recomp::register_game()` por cada `supported_games`; `sssv::init_config()` (lee `graphics.json`/`general.json`, registra las opciones propias incl. Mali); registra `on_launcher_init` y `launcher_animation_update`; define los callbacks (renderer con la lambda `create_render_context`, audio, input, eventos, `error_handling.message_box = recompui::message_box`). |
| **Qué puede romperlo** | `reset_audio()` false → `message_box("No audio device…")` (**SDL, bloqueante, ver F5**) y `return EXIT_FAILURE` antes de validar la ROM: el usuario vuelve al menú con el mensaje genérico de ROM. `register_game()` con `display_name` vacío → `message_box` + `quick_exit` (`recomp.cpp:77-78`). `init_config()` lee JSON corruptos: los getters propios capturan excepciones y devuelven defaults (p. ej. `config.cpp:400-410`), pero un `graphics.json` corrupto puede dejar opciones Mali en valores no deseados sin aviso. La música del launcher se inicializa siempre aunque nunca suene (auto-start): coste de un hilo + WAV, inofensivo. |
| **Señal visible / log** | `[SSSV][BOOT] audio listo t+…ms`, `[SSSV][BOOT] launcher music init t+…ms (decode en hilo aparte)`. |

### Paso 7 — Validación y guardado de la ROM: `sssv_android_select_rom_if_any()`

| | |
|---|---|
| **Archivo:línea** | `android-port/host/src/sssv_android_frontend.cpp:182-235` (`sssv_android_select_rom_if_any`), `:79-135` (marcador `.rom_validated_us_<versión>`), `upstream/lib/N64ModernRuntime/librecomp/src/recomp.cpp:360-410` (`select_rom`), `:164-167` (`check_hash`, XXH3-64), `:63-65` (`stored_filename`), `:211-221` (`is_rom_valid`, `check_all_stored_roms`) |
| **Qué hace** | Con `--rom`: `recomp::select_rom(ruta, "sssv.n64.us.1.0")` lee el archivo entero, normaliza el byte order (`.z64`/`.v64`/`.n64`), comprueba `XXH3_64bits == 0x912A068AADB0D0C5` y, si pasa, lo escribe como `sssv.n64.us.1.0.z64` (nombre = `game_id + ".z64"`) y escribe el marcador. Sin `--rom`: si el marcador coincide (`"<tamaño> <mtime-ms>"` del guardado) se salta la comprobación redundante; si no, `check_all_stored_roms()` lee y hashea el guardado (y **lo borra si el hash no coincide**, `recomp.cpp:198-205`). Si `--start` y la ROM no es válida → log `[SSSV][BOOT] auto-start RECHAZADO: ROM no válida` y `return false`. |
| **Qué puede romperlo** | El marcador es solo tamaño+mtime, **no hash**: un archivo sustituido por otro del mismo tamaño y misma `mtime` (o con `mtime` tocada) salta la comprobación de aquí; queda cubierto después porque `recomp::start()` vuelve a hashear siempre y el auto-start diferido mira `is_rom_valid()` (paso 10). Pero si el marcador miente **y** `main()` retorna `false` por otro motivo, no hay reintento. `select_rom` distingue `IncorrectRom` / `IncorrectVersion` / `NotARom` / `FailedToOpen`, pero `sssv_android_select_rom_if_any()` **descarta el código** y solo registra `error %d` en stderr: el motivo exacto no llega a `last_boot_error.txt` ni a la UI (F2). El ROM USA mide 8.388.608 bytes (`upstream/sssv.us.z64`): se hashea entero hasta 3 veces por arranque (aquí + `check_all_stored_roms` en `recomp::start` + `load_stored_rom` en el hilo del juego); el marcador solo ahorra la primera. |
| **Señal visible / log** | `[SSSV][BOOT] ROM validation skipped (unchanged since last check)` / `[SSSV][BOOT] ROM validated in …ms` / `[SSSV][BOOT] auto-start RECHAZADO: ROM no válida` (solo `game.log`). Ninguna en pantalla en este paso. |

### Paso 8 — `main()`: `EXIT_FAILURE` si no hay ROM válida; si no, `recomp::start()`

| | |
|---|---|
| **Archivo:línea** | `upstream/src/main/main.cpp:1509-1535` (`select_rom_if_any`, comentario 1.0.1, `recomp::start(...)`), `upstream/lib/N64ModernRuntime/librecomp/src/recomp.cpp:824-930` (`recomp::start`) |
| **Qué hace** | Si `select_rom_if_any()` es `false` → `return EXIT_FAILURE` (→ paso 4: `finish()` de `GameActivity`, vuelta al menú). Si es `true` → log `[SSSV][BOOT] ROM validada t+…ms` y `recomp::start(...)`. Dentro de `recomp::start()`, en orden: `check_all_stored_roms()` (`:837`, fija `valid_game_roms` y por tanto `is_rom_valid()`); `set_callbacks`; `create_gfx()` (`:853`); `create_window()` (`:857-858`); `initialize_mods()` + `scan_mods()` (`:865-866`); `mmap` de RDRAM con la zona superior protegida (`:884`, `PROT_NONE` + `mprotect` 8 MB lect./escrit.); registra exports; lanza el hilo del juego (`:904`, `preinit` → `init_events` → bucle `wait_for_game_started`); y el hilo principal entra en el bucle `while (!exited) { sleep(1ms); update_gfx(); }` (`:917-922`). |
| **Qué puede romperlo** | `mmap`/`mprotect` fallido → `message_box("Failed to allocate memory!")` y `return` de `recomp::start()` sin entrar al bucle: `main()` sigue a `shutdown` y retorna `EXIT_SUCCESS` → vuelta al menú sin error visible (F5). `create_gfx()` fallido (`SDL_Init` o ventana nula) → `exit_error()` → `quick_exit` (proceso muerto, crash log). `initialize_mods`/`scan_mods` con un `.nrm` corrupto: `scan_mods` solo registra el error en `printf` y sigue; el fallo real aparece después, en `load_mods` dentro de `wait_for_game_started` (paso 12, `message_box` bloqueante). |
| **Señal visible / log** | `[SSSV][BOOT] recomp::start() t+…ms (launcher + RT64 setup + shader cache)`. |

### Paso 9 — `create_gfx()` + `create_window()`: SDL, orientación, ventana Vulkan

| | |
|---|---|
| **Archivo:línea** | `upstream/src/main/main.cpp:138-180` (`create_gfx`), `:187-230` (`create_window`), `android-port/host/src/sssv_android_frontend.cpp:237-262` (`sssv_android_on_gfx_created`, `sssv_android_register_window_provider`) |
| **Qué hace** | `create_gfx()`: hints SDL, `SDL_Init(SDL_INIT_VIDEO | GAMECONTROLLER | JOYSTICK | HAPTIC)`; en Android llama `sssv_android_on_gfx_created()`: fija `SDL_HINT_ORIENTATIONS = "LandscapeLeft LandscapeRight"` y adjunta el mando virtual táctil si el subsistema joystick está activo. `create_window()`: `SDL_CreateWindow(1280×720, SDL_WINDOW_RESIZABLE | SDL_WINDOW_VULKAN)`; registra el proveedor de `ANativeWindow` para plume (recreación de swapchain al volver de segundo plano). `GameActivity.setOrientationBis()` (`GameActivity.java:505`) refuerza horizontal en cada petición SDL. |
| **Qué puede romperlo** | Sin `SDL_WINDOW_VULKAN`, SDL crea superficie EGL y Vulkan falla con `VK_ERROR_NATIVE_WINDOW_IN_USE_KHR` (comentario en el código). Si el driver Vulkan del sistema no existe o es <1.1, `Application::setup` falla después (paso 11), no aquí: aquí solo se crea la ventana. Si `SDL_Init` falla → `exit_error` → `quick_exit` (muerte del proceso, sin splash de error: la splash muere con la actividad). El hint de orientación se fija en `create_gfx`, antes de `create_window`: si SDL leyera el hint después, la actividad podría girar a vertical un instante (cubierto por `setOrientationBis` + manifiesto `sensorLandscape`). |
| **Señal visible / log** | `SDL Video Driver: …` en `game.log`. |

### Paso 10 — Contexto RT64: `create_render_context` → `RT64Context` → `Application::setup`

| | |
|---|---|
| **Archivo:línea** | `upstream/src/main/main.cpp:1387-1460` (lambda `create_render_context`), `upstream/lib/RecompFrontend/recompui/src/renderer/rt64_render_context.cpp:251-360` (`RT64Context::RT64Context`, `app->setup`), `:534-536` (`create_render_context`), `:395-397` (`update_screen`), `upstream/src/main/main.cpp:109` (`sssv_rt64_app`), `:1429` (asignación) |
| **Qué hace** | La lambda corre en el **hilo Gfx** (desde `init_events`, paso 11). Publica `SSSV_MALI_SAFE_MODE` antes de construir el contexto (sin dual-source, sin MSAA/HDR, resolución 1x si safe mode); crea el contexto interior (`recompui::renderer::create_render_context` → `RT64Context`), que a su vez llama `recompui::set_render_hooks()` (`:253`, instala `init_hook/draw_hook/deinit_hook`), construye `RT64::Application` con `RDRAM`/`DMEM`/`IMEM`/registros VI y llama `app->setup(thread_id)` (creación de dispositivo Vulkan, colas, **caché de shaders / ubershaders en memoria, sin caché persistente en disco**). Si `setup` falla, `app = nullptr` y `setup_result != Success`. Si va bien, `sssv_rt64_app = rt64_context->app.get()` (`main.cpp:1429`) y se devuelve el `RT64CompatContext` (fallback de ucode desconocido → S2D por defecto, opciones Mali en vivo, fallback automático nivel 1/2). |
| **Qué puede romperlo** | Fallo de `setup` (sin Vulkan, sin dispositivo compatible, sin memoria para shaders): `RT64Context` queda inválido (`valid() == false`); `init_events` lo detecta después (paso 11) con `message_box` + `throw` en el hilo del juego → `std::terminate` → SIGABRT (F8). La compilación de shaders en frío es la etapa más lenta del arranque (medida en `[SSSV][BOOT] create_render_context …ms`); durante ella la splash muestra "Cargando el juego…" y a los 15 s "Sigue cargando…". `sssv_rt64_app` es el **guardián del auto-start diferido**: si el cast a `RT64Context` falla o `app` es nulo, el auto-start no dispara nunca y queda el launcher (que a su vez no puede presentar sin contexto válido → splash hasta 25 s). |
| **Señal visible / log** | `[SSSV][BOOT] create_render_context (RT64 setup + shader cache) …ms`; `[CellenseresSDK] main: create_render_context ready cast_rt64=… app=… rhi=… device=…`. |

### Paso 11 — `preinit()` → `init_events()`: hilos Gfx/SP, dummy VI, hilo VI

| | |
|---|---|
| **Archivo:línea** | `upstream/lib/N64ModernRuntime/ultramodern/src/ultrainit.cpp:24-30` (`preinit`), `upstream/lib/N64ModernRuntime/ultramodern/src/events.cpp:583-637` (`init_events`), `:334-424` (`gfx_thread_func`), `:427-461` (`dummy_mode`), `:452-461` (`set_dummy_vi`), `:468-476` (`osViSetMode`), `:72-139` (`ViState::update_vi`), `:182-260` (`vi_thread_func`) |
| **Qué hace** | `preinit()` (hilo del juego): `set_main_thread`, `init_events`, `init_timers`, `init_audio`, `init_thread_cleanup`. `init_events()`: lanza el hilo Gfx (`gfx_thread_func`, que ejecuta `create_render_context` del paso 10) y el hilo de tareas SP; espera a ambos (`gfx_thread_ready`/`task_thread_ready`); si `renderer_setup_result != Success` → `message_box` con el motivo + `throw std::runtime_error("Failed to initialize the renderer")`. **Defensa 1.0.1 (líneas 623-636):** antes de lanzar el hilo VI, los dos `ViState` nacen con `mode = &dummy_mode`, `control = dummy_mode.comRegs.ctrl`, `framebuffer = 0x80700000` (igual que `set_dummy_vi()`). Luego `vi.thread = std::thread{vi_thread_func}` (`:636`). El hilo VI corre a 60 Hz (`total_vis`): cada tick, **defensa 1.0.1 (líneas 221-230):** si `!is_game_started() || get_next_state()->mode == nullptr` → `set_dummy_vi(odd)` (y solo si no hay juego, encola `DummyWorkloadAction` con el framebuffer dummy); encola `ScreenUpdateAction` con los registros VI; llama `update_vi()` (`:236`), que lee `next_mode->comRegs/fldRegs` y conmuta los estados; si el juego arrancó, envía los mensajes VI/AI pendientes. |
| **Qué puede romperlo** | **Este es el paso de la causa raíz 1.0** (§2): sin la inicialización previa ni la guarda por tick, el primer tick con `is_game_started() == true` saltaba `set_dummy_vi()` y `update_vi()` desreferenciaba `mode == nullptr`. En 1.0.1 quedan dos defensas, pero **no hay guarda dentro de `update_vi()` mismo** (`:72-76` desreferencia `next_mode` sin comprobar): cualquier otro escritor futuro de `mode = nullptr`, o una carrera entre `osViSetMode()` (hilo del juego, con mutex) y `update_vi()` (hilo VI, sin mutex sobre `mode`), reabre el SIGSEGV. `osViSetMode()` (`:468-476`) es el único otro escritor de `mode` y solo lo llama el juego tras cargar (paso 13). El `throw` de renderer fallido ocurre en el hilo del juego sin `try/catch` en `recomp::start()` → `std::terminate` (F8). El `DummyWorkloadAction` dibuja un rectángulo de relleno 320×240 en el framebuffer dummy (`rt64_render_context.cpp:386-394`): esos presents cuentan como "primer fotograma" para la splash (F7). |
| **Señal visible / log** | Ninguna directa; el hilo VI no escribe log por tick. Un SIGSEGV aquí deja `*** Crash: signal 11 … thread "VI Thread"` en `game.log` (vía paso 5). |

### Paso 12 — Bucle principal: `update_gfx()` y el auto-start diferido (1.0.1)

| | |
|---|---|
| **Archivo:línea** | `upstream/src/main/main.cpp:222-310` (`update_gfx`), `upstream/lib/N64ModernRuntime/librecomp/src/recomp.cpp:917-922` (bucle `sleep(1ms) + update_gfx`), `upstream/lib/RecompFrontend/recompui/src/base/ui_launcher.cpp:450-467` (clic "Start Game" de referencia), `:297-301` (`on_start_game_mode`), `upstream/lib/RecompFrontend/recompui/src/base/ui_state.cpp:649-660` (`draw_hook`), `:945-949` (`hide_all_contexts`) |
| **Qué hace** | `update_gfx()` corre cada ~1 ms en el hilo principal **dentro** de `recomp::start()`. Bloque Android (1.0.1, `:224-255`): si `--start`, solo una vez (`static bool auto_start_attempted`) y solo con `sssv_rt64_app != nullptr`: `game_id = supported_games[0].game_id`; si `recomp::is_rom_valid(game_id)` y `game_mode_count(mod_game_id, false) == 0` → `recompui::update_game_mod_id(mod_game_id)` → `recomp::start_game(game_id, {})` → `recompui::hide_all_contexts()` + log `[SSSV][BOOT] auto-start: launcher saltado…`. Si hay modos de juego o ROM inválida, registra `[SSSV][BOOT] auto-start NO: …` y **no** arranca: queda el launcher. Es el orden exacto del clic "Start Game" (`ui_launcher.cpp:457-465`: `rom_valid` → `update_game_mod_id` → si hay modos, menú de modos; si no, `start_game` + `hide_all_contexts`). Después, `sssv_android_on_gfx_update()` (opciones de pausa), `recompinput::handle_events()`, música del launcher (solo suena si el launcher está visible), y el contador de FPS/primer present (paso 15). `draw_hook` (`ui_state.cpp:649-660`): si ningún contexto está visible y el juego no arrancó, vuelve a mostrar el launcher. |
| **Qué puede romperlo** | El intento es único por proceso: si en el primer tick con contexto RT64 la ROM aún no es válida (no puede pasar: `check_all_stored_roms()` ya corrió en `recomp::start()` antes del bucle) o hay modos de juego, no hay reintento posterior. Si `game_mode_count > 0` (un mod define un modo de juego), el launcher queda visible **detrás de la splash**: la splash solo se quita con el primer present, que el launcher sí produce, así que el usuario ve el launcher sin ninguna explicación en español de por qué no entró directo (solo la línea de log). `hide_all_contexts()` toma `ui_state_mutex`; `draw_hook` corre en el hilo Gfx con el mismo mutex: una hide concurrente con un draw no se pierde, pero el launcher puede reaparecer en el siguiente `draw_hook` si `is_game_started()` aún no es visible para ese hilo (el `atomic<GameStatus>` sí es visible; la ventana es mínima). `start_game()` solo fija el atómico y notifica (`recomp.cpp:538-544`): el trabajo real ocurre en el hilo del juego (paso 13), no aquí. |
| **Señal visible / log** | `[SSSV][BOOT] auto-start: launcher saltado, entrando directo al juego t+…ms` o `auto-start NO: hay modos de juego…` / `auto-start NO: ROM no válida…`. |

### Paso 13 — Hilo del juego: `wait_for_game_started()` → `load_stored_rom()` → `init()` → `entrypoint`

| | |
|---|---|
| **Archivo:línea** | `upstream/lib/N64ModernRuntime/librecomp/src/recomp.cpp:701-800` (`wait_for_game_started`), `:223-241` (`load_stored_rom`), `:494-531` (`init`), `:538-548` (`start_game`, `is_game_started`), `upstream/lib/N64ModernRuntime/librecomp/src/pi.cpp:64-72` (`do_rom_read`), `upstream/src/game/config.cpp:413-421` (`sssv::on_init`) |
| **Qué hace** | El hilo del juego espera en `game_status.wait(None)`; al pasar a `Running`: `load_stored_rom()` relee `sssv.n64.us.1.0.z64`, re-hashea XXH3 y, si pasa, `set_rom_contents()` (mueve el vector de ~8 MB a `pi.cpp`, global `rom`); si falla (1.0.1, `:708-740`): escribe el motivo en `SSSVRecompiled/logs/last_boot_error.txt`, registra `[SSSV][BOOT] ROM guardada no válida, volviendo al launcher (sin init)`, **no** muestra `message_box` en Android, pone `game_status = None` y `return false` → el hilo vuelve a esperar (launcher visible, sin `init()` ni entrypoint). Si carga bien, borra un `last_boot_error.txt` anterior. Luego `init()`: `init_overlays()`, `load_overlays(0x1000, entrypoint, 1 MB)`, **DMA inicial de 1 MB** `do_rom_read(rdram, entrypoint, 0x10001000, 0x100000)` (`:502`), `read_patch_data`, y las variables IPL3 (`osTvType = 1 NTSC` en `0x80000300`, `osRomBase = 0xB0000000`, `osResetType = 0`, `osMemSize = 8 MB`). Después `on_init_callback` (`sssv::on_init`: restaura los símbolos de parche absolutos `0x8Fxxxxxx` que `init_overlays()` limpió), `load_mods()` (errores → `message_box` + `game_status = None`, `return false`), `init_heap`, `init_saving` (EEPROM 4K), y finalmente `game_entry.entrypoint(rdram, context)` (paso 14). |
| **Qué puede romperlo** | Si `load_stored_rom()` falla **después** de que `check_all_stored_roms()` borrara el guardado (paso 7/8), ya no hay ROM que cargar: el regreso al launcher es correcto pero el usuario ha perdido el archivo (F6). `do_rom_read()` con `rom` vacío (el caso 1.0, antes del fix) hacía `rom.data() + …` sobre vector vacío → SIGSEGV; en 1.0.1 ese camino es inalcanzable por el `return false` previo. `load_mods()` con error muestra `message_box` **también en Android** (`:774`, sin guarda `#if !defined(__ANDROID__)`): diálogo SDL bloqueante en el hilo del juego (F5). `init()` fija `osTvType = 1` (NTSC) incondicionalmente (`:520`): el árbol EU usa el mismo `init()` (lib compartida por enlace `eu-tree/lib -> upstream/lib`); el 50 Hz PAL de EU viene de la configuración de refresco, no de aquí — verificar en teléfono que EU no lea `osTvType` para decidir ritmo (ver §3.4). |
| **Señal visible / log** | `last_boot_error.txt`: "No se pudo cargar la ROM guardada (sssv.n64.us.1.0): hash incorrecto o archivo dañado. Elige de nuevo la ROM correcta en el menú." La splash de 25 s lo muestra (paso 15). |

### Paso 14 — Entrypoint del juego (USA) y primer `osViSetMode`

| | |
|---|---|
| **Archivo:línea** | `upstream/sssv.us.toml:5` (`entrypoint = 0x80125900`), `upstream/RecompiledFuncs/lookup.cpp:3` (`get_entrypoint_address() == 0x80125900`), `upstream/RecompiledFuncs/funcs_0.c:4-50` (`recomp_entrypoint`), `upstream/RecompiledFuncs/funcs_0.c:52-96` (`func_80125950`), `upstream/RecompiledFuncs/funcs_3.c:5744-5800` (`init2`), `upstream/RecompiledFuncs/funcs_3.c:13223` (`osViSetMode` dentro de `osCreateScheduler`, VRAM `0x80138BD4`), `upstream/RecompiledFuncs/funcs_0.c:10343` (`dma_read` + hook), `upstream/sssv.us.toml:17-29` (hooks) |
| **Qué hace** | `recomp_entrypoint` (0x80125900, 0x50 bytes): pone a cero la zona `0x8015F1D0…` en bucle, fija `$sp = 0x8015FDD0` aprox. (`lui $sp, 0x8016; addiu $sp, 0x3D0`) y salta a `func_80125950` (0x80125950). Esta llama `osInitialize`, `clear_framebuffer` (0x80129AD0) e `init2` (0x801355B0), que crea el hilo principal del juego (`osCreateThread` + `osStartThread`). El `osViSetMode` real lo ejecuta después la cadena del juego, en `osCreateScheduler` (`funcs_3.c:13223`, `jal osViSetMode` en VRAM `0x80138BD4`, con `osCreateViManager` justo antes en `0x80138BB4` y `osViBlack(1)` después): **el juego fija su propio modo VI; el runtime solo necesita el dummy hasta ese momento**. `dma_read` (0x80129290): el hook `load_overlays(ctx->r4, ctx->r5, ctx->r6)` corre **antes** del cuerpo original (`sssv.us.toml:17-20`; `funcs_0.c:10343`, primera línea), así que cada DMA del juego —incluida la DMA inicial de 1 MB del paso 13— carga overlays. El hook de colisión (`sssv.us.toml:26-29`, `before_vram = 0x802B75CC`) ejecuta `sssv_patch_trophy_collision_guard` antes de `check_collision_against_animals_6C8C7C` (`funcs_11.c:12043`): escribe `0x15` en `0x803AD3F3` si es distinto; solo corre en gameplay, nunca en boot. |
| **Qué puede romperlo** | El entrypoint **no depende del launcher**: no lee estado de `recompui`, no llama a `start_game`, no espera input. Depende de: RDRAM mapeada (paso 8), ROM cargada (paso 13), overlays (hook `dma_read`), símbolos de parche restaurados (`on_init`, paso 13) y VI dummy (paso 11). Si `load_overlays` falla (overlay corrupto en ROM), el juego salta a código sin cargar → comportamiento indefinido / SIGSEGV sin mensaje. Si el entrypoint EU difiere en VRAM, el `entrypoint_address` es el mismo (`0x80125900` en ambos syms, ver §3) pero el código generado es distinto: un hook con dirección USA en un build EU saltaría al sitio equivocado (por eso los hooks EU llevan sus propias direcciones, §3). |
| **Señal visible / log** | Ninguna propia; el primer efecto visible es el primer task gráfico (paso 15). |

### Paso 15 — Primer fotograma: tasks Gfx, RT64, `presentProfiler`, salida de la splash

| | |
|---|---|
| **Archivo:línea** | `upstream/lib/N64ModernRuntime/ultramodern/src/events.cpp:334-424` (`gfx_thread_func`: `send_dl`, `update_screen`), `upstream/lib/RecompFrontend/recompui/src/renderer/rt64_render_context.cpp:395-397` (`update_screen` → `app->updateScreen()`), `upstream/src/main/main.cpp:222-310` (`update_gfx`: contador FPS y `sssv_has_presented`), `:97-109` (nota del contador), `android-port/host/src/android/touch_controls.cpp:210-224` (JNI `nativeGetFps` / `nativeHasPresented`), `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/GameActivity.java:150-236` (`showSplash` + sondeo), `:238-269` (`hideSplash` + `boot_ok.txt`), `:271-309` (`showSplashError` + `readBootError`) |
| **Qué hace** | El juego envía tasks Gfx (`submit_rsp_task` → cola de acciones → `gfx_thread_func` → `renderer_context->send_dl()` → RT64 procesa display lists; `ScreenUpdateAction` → `update_screen()` → `app->updateScreen()` → present por swapchain). `update_gfx()` (hilo principal, cada 1 ms) lee `sssv_rt64_app->presentQueue->presentProfiler.index()`: cada cambio de índice es un present real; el primer cambio pone `sssv_has_presented = true` y registra `[SSSV][BOOT] first present t+…ms`. `GameActivity` sondea `nativeHasPresented()` cada 250 ms (`touch_controls.cpp:221-224` → `main.cpp:129`): al ver `true`, `hideSplash()` escribe `logs/boot_ok.txt` (marca de éxito para MainActivity) y funde la splash (300 ms). A los 15 s sin presentar, la splash avisa "Sigue cargando…"; a los 25 s, `showSplashError()` la convierte en vista de error con el motivo de `logs/last_boot_error.txt` si existe (si no, "El juego no arrancó. Revisa que la ROM sea la correcta.") + botones "Reintentar" (`restartWith(RESTART_ONLY)`) y "Volver al inicio". |
| **Qué puede romperlo** | **F7 (grave):** el contador de presents no distingue origen: el workload dummy del VI (paso 11), los presents del launcher y los del juego avanzan el mismo `presentProfiler`. La splash puede quitarse con el launcher visible (comportamiento correcto en el caso "hay modos de juego") o con solo dummy presents (pantalla negra con controles, sin splash y sin error). `boot_ok.txt` se escribe en ese mismo momento, así que MainActivity clasifica el arranque como éxito. Si el proceso `:game` muere (SIGSEGV tras el primer present), la splash ya no existe para mostrar el error: el usuario ve cerrarse el juego y volver al menú, y el contador **no** suma un fallo. Si el proceso sigue vivo pero bloqueado en `message_box` (F5), el sondeo sigue corriendo y a los 25 s muestra el error genérico (sin `last_boot_error.txt`, porque ese camino no lo escribe) mientras el diálogo SDL espera detrás. Si `nativeHasPresented()` lanza antes de cargar la librería, el `catch (Throwable)` del sondeo sigue esperando: correcto. |
| **Señal visible** | Splash → fundido al primer present; a 15 s aviso; a 25 s error en español + Reintentar / Volver al inicio. `game.log`: `[SSSV][BOOT] first present t+…ms`, `[SSSV][FPS] …` cada 5 s. |

### Paso 16 — Salida normal y reinicio

| | |
|---|---|
| **Archivo:línea** | `GameActivity.java:393-435` (`onDeviceLost`, `exitToStart`, `restartWith`), `:440-483` (`onPause/onResume/onDestroy`: `System.exit(0)` si termina), `MainActivity.java:145-190` (`restoreIfAsked`, copias de partida) |
| **Qué hace** | Pausa ☰ → "Salir al inicio" o botón de la splash → `restartWith(0)`: intent a `MainActivity` con `EXTRA_SHOW_MENU = true` + `killProcess(myPid())` (proceso `:game` completo). "Reintentar" o cargar copia → `restartWith(slot)`: sin `EXTRA_SHOW_MENU`; `MainActivity.restoreIfAsked()` espera hasta 5 s a que el proceso `:game` muera, restaura la copia si la hay y entra directo. `onDeviceLost()` (GPU reiniciada): diálogo "Error de la GPU… Se volverá a abrir desde tu último guardado" con Reiniciar / Salir. `onDestroy()` con `isFinishing()` → `System.exit(0)` (SDL y runtime solo arrancan una vez por proceso). |
| **Qué puede romperlo** | `restartWith` mata el proceso sin esperar a que el guardado se escriba: el comentario afirma que librecomp escribe el save al momento, pero si el guardado estaba en vuelo (hilo de guardado), se pierde el último checkpoint sin aviso. `restoreIfAsked` sondea `getRunningAppProcesses()` (API restringida en Android modernos: puede no ver el proceso `:game` y dar por muerto un proceso vivo). |
| **Señal visible** | Menú de inicio con `showMenu = true` (no re-entra solo). Copias: Toast "Copia N cargada: elige tu partida en el menú del juego." |

---

## 2. Comparativa v0.4 / 1.0-beta / 1.0 FINAL / 1.0.1

### 2.1 Tabla comparativa (arranque)

| Aspecto | v0.4 (code 4, 0.4) | 1.0-beta (code 10) | 1.0 FINAL (code 11) | 1.0.1 (code 12, árbol actual) |
|---|---|---|---|---|
| Entrada al juego | Launcher RmlUi visible; el usuario pulsa **A** (botón A grande + pista en español, `TouchControlsView`) o toca "Start Game" | Igual que v0.4 | **Auto-start**: `MainActivity.maybeAutoStart()` + `recomp::start_game()` antes de `recomp::start()` | **Auto-start diferido**: `update_gfx()` dentro de `recomp::start()`, con contexto RT64 creado |
| `start_game()` antes de `start()` | No | No | **Sí** — causa raíz | No (comentario explícito `main.cpp:1513-1520`) |
| Hilo VI seguro con juego ya iniciado | Sí (por accidente temporal: ticks dummy previos) | Sí (igual) | **No** — SIGSEGV | Sí (doble defensa: init previa + guarda por tick) |
| Splash propia | No | No (`nativeHasPresented` aún no existía como tal; el FPS sí) | Sí (morada, 15 s aviso, **sin** error a 25 s: espera infinita si el proceso vive) | Sí + error a 25 s + Reintentar + `boot_ok.txt` |
| Anti-bucle auto-start | No existe (no hay auto-start) | No existe | Campo `lastAutoStartMs` (se perdía al recrear `MainActivity`); "regreso en <10 s no reintenta" | `SharedPreferences "sssv_boot"`: `last_start_ms` + `auto_start_failures`, 2 fallos = no reintentar |
| ROM por región | `rom.z64` compartido | `rom.z64` compartido | `rom.z64` compartido; borrado solo si guardado existe, más nuevo e **igual longitud** | `rom-us.z64` / `rom-eu.z64`; migración por nombre interno; aviso de región cruzada en menú |
| Marcador `.rom_validated` | Sí (genérico, tamaño+mtime) | Sí | Sí (genérico) | `.rom_validated_us_1.0.1` / `.rom_validated_eu_1.0.1` (región+versión, sigue siendo tamaño+mtime) |
| ROM inválida en `wait_for_game_started` | `message_box` + **sigue** a `init()`/entrypoint con ROM vacío | Igual | Igual | Escribe `last_boot_error.txt`, `game_status = None`, `return false` (vuelve al launcher); sin `message_box` en Android |
| `version_string` | 0.4 (dex) | 1.0-beta | **"1.0.0"** (según `INFORME_BUILD_1.0_FINAL.md` §2.2) | "1.0.1" (`main.cpp:94`) |

### 2.2 Por qué v0.4 arrancaba (y 1.0-beta también)

Cadena completa en v0.4, verificada en el árbol actual (el código de launcher y runtime no cambió en este punto entre v0.4 y 1.0.1 salvo los fixes citados):

1. `MainActivity` no auto-arrancaba: el usuario llegaba a `GameActivity` solo con JUGAR, y el nativo entraba en `recomp::start()` con `game_status == None`.
2. `recomp::start()` (`recomp.cpp:824-930`): `check_all_stored_roms()` → `create_gfx()` → `create_window()` → mods → hilo del juego → `preinit()` → `init_events()` → se lanza el hilo VI (`events.cpp:636`).
3. En ese momento `is_game_started()` era `false`, así que **cada tick VI ejecutaba `set_dummy_vi()`** (`events.cpp:221-223` en 1.0.1; en v0.4 la condición era solo `!is_game_started()`): `next_state->mode = &dummy_mode` quedaba fijado mucho antes de que el usuario pulsara A.
4. Segundos después, el usuario pulsaba A / tocaba "Start Game": `ui_launcher.cpp:457-465` → `update_game_mod_id` → `start_game()` → `game_status = Running`. El hilo del juego cargaba la ROM (`load_stored_rom`), hacía `init()` y el entrypoint; el juego llamaba a `osViSetMode()` y sustituía el dummy por el modo real. `update_vi()` nunca vio `mode == nullptr`.
5. Evidencia binaria: en `SpaceStationSiliconValley-Mali-v0.4.apk` el `.so` contiene **0** ocurrencias de `auto-start` y el `classes.dex` **no** contiene `maybeAutoStart`, `showSplash`, `nativeHasPresented` ni `lastAutoStartMs` (ver §2.5). El arranque era 100% launcher, sin atajo.

### 2.3 Por qué 1.0 FINAL no arrancaba: causa raíz exacta

Cadena verificada (números de línea de 1.0 según `INFORME_BUILD_1.0.1_FINAL.md` §2.1, que los verificó contra el árbol 1.0 antes de sobrescribirlo; el resto de líneas son del árbol 1.0.1, idénticas en estos ficheros salvo los fixes):

1. `main.cpp:1491` (1.0) llamaba `recomp::start_game()` **antes** de `recomp::start()`. `start_game()` (`librecomp/src/recomp.cpp:538-544`) hace `current_game = game_id; game_status.store(Running); game_status.notify_all();`.
2. Desde ese instante `ultramodern::is_game_started()` es `true` (`recomp.cpp:547-549`: `game_status != None`).
3. `recomp::start()` arranca el hilo del juego → `preinit()` (`ultrainit.cpp:24-30`) → `init_events()` (`events.cpp:583`) → al final, `vi.thread = std::thread{vi_thread_func}` (`events.cpp:636` en 1.0.1; `:613` en 1.0 según el informe).
4. El primer tick VI es inmediato (`events.cpp:193`, `total_vis = 0`). En `vi_thread_func` (`events.cpp:216-225` en 1.0.1), la guarda de 1.0 era solo `if (!is_game_started()) set_dummy_vi(...)`: con auto-start ya es `true`, así que **no corre**.
5. `events.cpp:236` (1.0.1; `:233` en 1.0) llama `update_vi()` (`events.cpp:72-76`), que hace `next_mode = next_state->mode` — `nullptr`, porque `events_context` es estático inicializado a cero (`events.cpp:138`) y nadie lo tocó — y lee `next_mode->comRegs` / `fldRegs` → **SIGSEGV con dirección cercana a 0, en el hilo "VI Thread", antes del primer fotograma**.
6. El único otro sitio que pone `mode` es `osViSetMode()` (`events.cpp:468-476`), solo llamado por el juego tras `load_stored_rom()` (~8 MB + hash XXH3) → `init()` → entrypoint → `osCreateScheduler`: el juego nunca llega a ese punto porque el proceso muere en el primer tick VI, milisegundos después de lanzar el hilo.
7. Por qué fallaban **las dos regiones con ROM válida**: la causa no depende de la ROM ni de la región; depende solo del orden `start_game` → `start`. Por eso USA y EU caían igual.
8. Evidencia binaria en `SSSV-arm64-1.0.apk`: el `.so` **sí** contiene `[SSSV][BOOT] auto-start: launcher saltado, entrando directo al juego t+…ms` y el `classes.dex` **sí** contiene `maybeAutoStart` + `lastAutoStartMs` + `showSplash` + `nativeHasPresented`, pero **no** contiene `auto_start_failures`, `boot_ok.txt`, `Reintentar` ni "dos veces seguidas" (todas aparecen solo en 1.0.1). Es decir: 1.0 tiene el auto-start temprano y la splash sin salida de error.

### 2.4 Causa secundaria de 1.0: ROM inválida → muerte silenciosa

1. `MainActivity.hasRom()` solo comprobaba existencia del archivo; `GameActivity` pasaba siempre `--start` y `--rom rom.z64` si existía.
2. `sssv_android_select_rom_if_any()` (1.0, `frontend.cpp:156-199` según el informe): el marcador `.rom_validated` era solo `"<tamaño> <mtime-ms>"`; con `--start` y ROM inválida, `main.cpp:1472-1474` (1.0) hacía `return EXIT_FAILURE` antes de `recomp::start()` → paso 4: la actividad terminaba y la splash (que esperaba `nativeHasPresented()` para siempre, sin timeout de error en 1.0) nunca llegaba a mostrar nada: en la práctica el usuario veía un flash y vuelta al menú, o splash colgada si el proceso no terminaba.
3. Si el marcador mentía y se pasaba, `recomp::start()` → `check_all_stored_roms()` **borraba** el guardado si el hash no coincidía (`recomp.cpp:198-205`), y el hilo del juego en `wait_for_game_started()` hacía `load_stored_rom()` → `false` → solo mostraba `message_box` (SDL, bloqueante en Android) y **continuaba** a `init()`/entrypoint con ROM vacío → `do_rom_read()` (`pi.cpp:64-72`) sobre vector vacío, con asserts compilados fuera (NDEBUG) → SIGSEGV.
4. En v0.4/1.0-beta el launcher calculaba `is_rom_valid()` y el botón era "Load ROM" si era inválido (`ui_launcher.cpp:380`, `450-467`): `start_game` era inalcanzable con ROM mala.
5. Trampa de cruce 1.0: `rom.z64` era compartido y región-agnóstico; `prepareFolder()` solo lo borraba si el guardado de esa región existía, era más nuevo y tenía **la misma longitud**. Instalar EU sobre USA (mismo paquete) con `rom.z64` USA remanente → `select_rom` → `IncorrectRom` (error 3) → `EXIT_FAILURE`.

### 2.5 Cómo se reconstruyó esta comparativa (límites de evidencia)

- **No hay git** en `~/workspace/sssv-recompilado-apk/` (`git log` → "not a git repository") y el árbol actual es 1.0.1: **el fuente de 1.0 y de v0.4 ya no existe en disco**. La comparativa de código 1.0 se apoya en (a) `INFORME_BUILD_1.0_FINAL.md` §2.2 (qué cambió: "basta llamar a `recomp::start_game()` antes de `recomp::start()`", `version_string` "1.0.0") y (b) `INFORME_BUILD_1.0.1_FINAL.md` §2 (causas con archivo:línea de 1.0, verificadas entonces contra el árbol 1.0); la de v0.4 en `INFORME_BUILD_v0.4_FINAL.md` §2 (solo se tocaron `touch_controls.cpp` y `TouchControlsView.java`; sin cambios en render, parches ni selector de ROM).
- **Evidencia binaria propia (esta auditoría, `/tmp/sssv_audit/`):** se extrajeron `libSssvRecomp.so` + `classes.dex` de los tres APK y se buscaron cadenas:
  - v0.4: `.so` 15.877.192 bytes, 0 × "auto-start"; dex sin `maybeAutoStart` / `showSplash` / `nativeHasPresented` / `lastAutoStartMs`; con `rom.z64` y la pista "Toca «Start Game»…".
  - 1.0: `.so` 15.885.928 bytes, 1 × "auto-start" (`auto-start: launcher saltado…`); dex con `maybeAutoStart`, `lastAutoStartMs`, `showSplash`, `nativeHasPresented`, `rom.z64`; sin `auto_start_failures`, `boot_ok.txt`, `Reintentar`.
  - 1.0.1: `.so` 15.889.056 bytes, 4 × "auto-start" (saltado / NO modos / NO ROM / RECHAZADO) + `last_boot_error.txt` + `.rom_validated_us_`; dex con `auto_start_failures`, `boot_ok.txt`, `Reintentar`, "dos veces seguidas", `rom-us.z64` (y aún `rom.z64` por la migración de legado).
- **Consecuencia:** las líneas exactas de 1.0 citadas en §2.3/§2.4 no se pueden re-verificar hoy en el árbol; son citas del informe 1.0.1, coherentes con el binario 1.0. Si hace falta certeza al 100%, habría que desensamblar `libSssvRecomp.so` de 1.0, no re-leer un fuente que ya no existe.

### 2.6 Qué cambió en 1.0.1 y qué quedó igual

- **VI** (`events.cpp`, compartido USA/EU por enlace `eu-tree/lib -> upstream/lib`): init de los dos estados con dummy antes de lanzar el hilo (`:623-636`) + guarda por tick (`:221`). **No** se añadió guarda dentro de `update_vi()` (el informe 1.0.1 §3.1 lo documenta como decisión consciente: `dummy_mode` se define en `:427`, después de `update_vi()` en `:72`; haría falta moverlo). Queda como riesgo residual (§4, F4).
- **Auto-start diferido** (`main.cpp:222-255`): mismo orden que el clic, dentro de `recomp::start()`, con RT64 creado, `is_rom_valid()` ya verdadero y mods escaneados. `version_string` "1.0.1".
- **`wait_for_game_started`** (`recomp.cpp:708-740`): ROM mala → `last_boot_error.txt` + vuelta al launcher, sin `init()`.
- **Marcador** por región+versión, **ROM por región**, **contador persistente**, **splash con error a 25 s** (ver pasos 1, 7, 15).
- **Sin tocar:** texturas, FPS, iconos, guardado, mods, render. El `message_box` de error de mods y los demás `message_box` siguen intactos (§4, F5).

---

## 3. El juego: entrypoint, hooks USA/EU y dependencia del launcher

### 3.1 Tabla de direcciones (verificadas en código, no en memoria)

| Concepto | USA (1.0.1) | EU (1.0.1) | Fuente |
|---|---|---|---|
| `game_id` | `sssv.n64.us.1.0` | `sssv.n64.eu.1.0` | `main.cpp:1042-1054` USA; `eu-tree/src/main/main.cpp:1042-1054` EU |
| `rom_hash` (XXH3-64) | `0x912A068AADB0D0C5` | `0x9113E8C8669617A4` | idem; EU en `INFORME_EU_1_0_BETA.md` §"GameEntry EU" |
| `internal_name` (offset `0x20`) | `"SILICON VALLEY"` | `"Silicon Valley"` | idem |
| Guardado | `sssv.n64.us.1.0.z64` | `sssv.n64.eu.1.0.z64` | `stored_filename()` = `game_id + ".z64"` (`recomp.cpp:63-65`) |
| `entrypoint` | `0x80125900` | `0x80125900` (**misma**) | `sssv.us.toml:5`; `sssv.eu.v2.toml:6`; syms USA `sssv.us.syms.toml:9` y EU `sssv.eu.syms.v2.toml:13` (`recomp_entrypoint`, size `0x50`) |
| `dma_read` + hook `load_overlays` | `0x80129290` (`before_vram`) | `0x80129290` (**misma**, `same_addr_high_match` 78,6%) | `sssv.us.toml:17-20`; `sssv.eu.v2.toml` hooks; syms USA `:48` y EU `:52` (`dma_read`, size `0x70`) |
| `check_collision_against_animals_6C8C7C` + hook trophy | `0x802B75CC` (`before_vram`), func size `0x5FC` | `0x802B75EC` (`before_vram`), func size `0x60C` | `sssv.us.toml:26-29`; `sssv.eu.v2.toml`; syms USA `:763`, EU `:780` |
| Hitbox trofeo (parche) | `0x803AD3F3` → `0x15` | `0x803AD423` → `0x15` | `src/game/trophy_collision_patch.cpp:9` USA; `INFORME_EU_1_0_BETA.md` (overlay2 data +0x30) EU |
| `save_type` | `Eep4k` | `Eep4k` | `main.cpp` ambos |
| Refresco | 60 Hz NTSC (Manual 60 por defecto) | 50 Hz PAL (Manual 50 por defecto) | `SettingsActivity` EU; `INFORME_EU_1_0_BETA.md` §5 |

**Corrección al encargo:** la dirección `0x802B75EC` del encargo es la **EU**, no la USA. La USA es `0x802B75CC` (20 bytes antes). El informe de avance EU lo explica: 5/5 callers USA jalan a `0x802B75EC` en EU y `0x802B75FC` es una función hermana que nadie llama. Usar la dirección EU en un build USA (o viceversa) pondría el hook en mitad de otra función.

### 3.2 Entrypoint: qué hace y qué necesita

- USA `recomp_entrypoint` (`RecompiledFuncs/funcs_0.c:4-50`): cero en RAM `0x8015F1D0…`, `$sp = 0x8015FDD0`, salto a `func_80125950` (0x80125950, `funcs_0.c:52-96`): `osInitialize` → `clear_framebuffer` (0x80129AD0) → `init2` (0x801355B0, `funcs_3.c:5744`), que crea el hilo principal del juego y lo arranca. EU `RecompiledFuncs_v2/funcs_0.c` tiene el mismo `recomp_entrypoint` en `0x80125900` (código generado distinto por dentro, misma dirección de entrada).
- El primer `osViSetMode` del juego está en `osCreateScheduler` (`funcs_3.c:13223`; `jal` en VRAM `0x80138BD4`, tras `osCreateViManager` en `0x80138BB4` y antes de `osViBlack(1)`): es decir, **el juego crea su ViManager y fija su modo VI por sí mismo**, varias llamadas después del entrypoint. Nada de eso lee el launcher.
- `dma_read` (`funcs_0.c:10343` USA; `RecompiledFuncs_v2/funcs_0.c:10349` EU): la primera línea es el hook `load_overlays(ctx->r4, ctx->r5, ctx->r6)`, **antes** del cuerpo original (que hace `osWritebackDCacheAll` → `osPiStartDma` → `osRecvMesg`). Cada DMA del juego carga overlays; la DMA inicial de 1 MB de `init()` (`recomp.cpp:502`) también pasa por aquí. Si el hook no estuviera registrado (dirección equivocada en el `.toml`), los overlays no se cargarían y el salto a código de overlay fallaría sin mensaje.
- `check_collision_against_animals_6C8C7C` (USA `funcs_11.c:12043`; EU `funcs_11.c:17997`, primera línea el hook en ambos): el parche solo escribe un byte de hitbox. No interviene en boot: la función solo se llama desde gameplay (5 callers).

### 3.3 ¿Hay algo en el entrypoint/boot del juego que dependa de que el launcher haya corrido antes?

**No.** Verificado en código:

- El entrypoint no llama a ninguna función de `recompui`, no lee `mods.json`, no espera input y no consulta `is_rom_valid()` ni `game_status`: esas son precondiciones del **runtime** (`wait_for_game_started` → `load_stored_rom` → `init`), no del juego.
- Lo único que el juego necesita que el runtime haya hecho antes: (a) RDRAM mapeada y protegida (paso 8); (b) ROM cargada en `pi.cpp::rom` vía `load_stored_rom` (paso 13); (c) overlays registrados para que `load_overlays` funcione (el registro ocurre en `init_overlays()` dentro de `init()`, paso 13; el hook `dma_read` solo los **carga**, no los registra); (d) símbolos de parche `0x8Fxxxxxx` restaurados por `sssv::on_init` (`config.cpp:413-421`, tras `init_overlays()` que limpia `func_map`); (e) un modo VI válido — dummy del runtime — hasta que el juego fija el suyo (paso 11); (f) hilos VI/Gfx/SP y RSP (`aspMain` para audio) en marcha.
- El launcher sí aporta dos cosas **antes** del auto-start diferido que el entrypoint no necesita pero el flujo sí: `create_menus()` (construye el menú, `init_hook` → `ui_state.cpp:512-517`) y `scan_mods()` (el conteo de modos de juego decide si se auto-arranca). Si `create_menus()` fallara (fuente no registrada, `recomp.rcss` ausente en `assets/`), `init_hook` lanzaría `std::runtime_error("No primary font…")` en el hilo Gfx → `std::terminate`. Es un fallo de **assets**, no del juego.
- El botón "Start Game" del launcher y el auto-start diferido son equivalentes en efectos: ambos hacen `update_game_mod_id` → `start_game` → `hide_all_contexts` (o `hide_game_mode_menu` en el caso con modos). La única diferencia es **cuándo** ocurre respecto al hilo VI y a RT64 (ver §5).

### 3.4 EU: diferencias reales de boot

- Mismo entrypoint (`0x80125900`) y mismo `dma_read` (`0x80129290`): el boot temprano es idéntico en direcciones. Difieren: `rom_hash`, `internal_name`, `game_id`, guardado, colisión (`+0x20`), hitbox trofeo (`+0x30`), 3 literales de parches (`sRigBillboardTextures`, `CHEAT_INPUT_BUFFER_ADDR`, `syms.ld`, ver `INFORME_EU_1_0_BETA.md` §3) y el refresco por defecto (50 Hz).
- `eu-tree/lib` es un **enlace** a `upstream/lib`: los fixes de `events.cpp`/`recomp.cpp` de 1.0.1 son compartidos; el build EU recompila desde ese enlace (verificado en `INFORME_BUILD_1.0.1_FINAL.md` §4 por cadenas en el `.so` EU).
- **Punto sin verificar (para 1.1):** `recomp::init()` fija `osTvType = 1` (NTSC) en `0x80000300` (`recomp.cpp:512-520`) en **ambos** árboles, porque es código compartido. El juego EU tiene `set_region` (0x8012923C, syms EU) y `read_rom_header` (0x80129210) justo antes de `dma_read`: es probable que el juego EU determine su región desde la cabecera ROM y no desde `osTvType`, pero no está verificado en código en esta auditoría si alguna ruta EU lee `osTvType` para decidir 50/60 Hz. No afirmar que EU es PAL "por `osTvType`": el 50 Hz viene de la configuración de refresco (`targetRate`), no de esa variable.

---

## 4. Fallos silenciosos: lista completa

Gravedad: **A** = el usuario no sabe qué pasó ni qué hacer; **B** = pierde datos o tiempo; **C** = diagnóstico engañoso. "Estado en 1.0.1" indica si el fix existe.

### F1 — SIGSEGV en el hilo VI por `start_game()` antes de `recomp::start()` (1.0) — GRAVE A
- **Dónde:** `main.cpp:1491` (1.0) → `recomp.cpp:538-544` → `events.cpp:233/72-76` (1.0).
- **Síntoma:** proceso `:game` muere en milisegundos, antes del primer fotograma; splash flash y vuelta al menú. Sin mensaje en pantalla.
- **Estado en 1.0.1:** **Corregido** (auto-start diferido + doble defensa VI). Queda el residual F4.
- **Estado visible que debería mostrarse:** no aplica en 1.0.1; en 1.0 debería haber sido "El juego se cerró al arrancar (error interno del motor). Pasa el informe." — nunca existió.

### F2 — `EXIT_FAILURE` antes de `recomp::start()` con ROM inválida: sin `last_boot_error.txt`, sin mensaje — GRAVE A (residual en 1.0.1)
- **Dónde:** `frontend.cpp:182-235` (`select_rom_if_any` devuelve `false`, solo `fprintf` con el código numérico) → `main.cpp:1509-1511` (`return EXIT_FAILURE`) → `SDLActivity.java:1891-1895` (`finish()`).
- **Síntoma:** flash de splash y vuelta al menú. `game.log` solo tiene `[SSSV][BOOT] auto-start RECHAZADO: ROM no válida` (sin decir si es `IncorrectRom` / `IncorrectVersion` / `NotARom` / `FailedToOpen`, códigos que `select_rom` sí distingue en `recomp.cpp:360-410`). La vista de error de 25 s **no** se muestra porque el proceso murió; `readBootError()` no tiene nada que leer.
- **Estado en 1.0.1:** parcial: el contador (paso 1) muestra tras 1 fallo "El juego no arrancó. Revisa que la ROM sea la USA…" — genérico y culpa a la ROM aunque el motivo pueda ser otro (ver F8).
- **Estado visible que debería mostrarse:** en el menú, con el motivo exacto: "La ROM no es válida: es de otro juego / es de la versión Europa / no es una ROM de N64 / no se pudo leer." Para eso `select_rom_if_any()` debe escribir `logs/last_boot_error.txt` con el texto del `RomValidationError` **antes** de devolver `false`, y `MainActivity` debe leerlo en `noteLastStartOutcome()`.

### F3 — ROM guardada con hash incorrecto: se sigue a `init()` con ROM vacío → SIGSEGV (1.0) — GRAVE A
- **Dónde:** `recomp.cpp:701-740` (1.0: `message_box` + continuar) → `init()` (`:494`) → `do_rom_read()` (`pi.cpp:64-72`, `rom.data()` de vector vacío).
- **Síntoma:** SIGSEGV tras la splash; `game.log` con backtrace pero sin explicación en español.
- **Estado en 1.0.1:** **Corregido**: `last_boot_error.txt` + `game_status = None` + `return false` (vuelve al launcher, la splash de 25 s muestra el motivo).
- **Estado visible que debería mostrarse (1.0.1, ya existe):** "No se pudo cargar la ROM guardada (sssv.n64.us.1.0): hash incorrecto o archivo dañado. Elige de nuevo la ROM correcta en el menú." — texto correcto; falta que también aparezca en el menú si el usuario vuelve sin esperar 25 s.

### F4 — Sin guarda dentro de `update_vi()`: el SIGSEGV del VI puede volver por otra vía — GRAVE B (residual)
- **Dónde:** `events.cpp:72-76` (`update_vi` desreferencia `next_mode` sin comprobar) vs defensas en `:623-636` (init) y `:221` (guarda por tick).
- **Síntoma:** cualquier escritor futuro de `mode = nullptr`, o una carrera entre `osViSetMode()` (hilo del juego, con `message_mutex`) y `update_vi()` (hilo VI, sin mutex sobre `mode`), reproduce F1. Hoy el único escritor es `osViSetMode()` (`:468-476`) y nunca escribe `nullptr` (recibe el puntero del juego), así que el riesgo es bajo pero no cero: la invariante "mode nunca es nullptr al entrar a `update_vi()`" depende de dos sitios lejanos, no de la propia función.
- **Estado en 1.0.1:** documentado como decisión consciente en `INFORME_BUILD_1.0.1_FINAL.md` §3.1 (mover `dummy_mode`, definido en `:427`, antes de `update_vi()` en `:72`).
- **Estado visible que debería mostrarse:** ninguno nuevo; es un fix de código (ver §5): guarda `if (next_mode == nullptr) { set_dummy_vi(...); next_mode = ...; }` dentro de `update_vi()` o al inicio de `vi_thread_func` antes de cada `update_vi()`.

### F5 — `message_box` de SDL bloqueante en Android, en 5 caminos que 1.0.1 no tocó — GRAVE A (residual)
- **Dónde:** `recompui::message_box` (`ui_state.cpp:903-906` → `SDL_ShowSimpleMessageBox`) es el callback de `error_handling` (`main.cpp:1487`). Llamadas restantes sin guarda Android: error de mods (`recomp.cpp:774`, hilo del juego, tras `load_mods`); fallo de renderer (`events.cpp:600`, `init_events`, antes del `throw`); fallo de audio (`main.cpp:424`, `reset_audio`); versión inválida (`main.cpp:1278`); `register_game` sin nombre (`recomp.cpp:77`); reserva de RDRAM (`recomp.cpp:896`).
- **Síntoma:** el hilo que llama se bloquea esperando a que el usuario descarte un diálogo SDL que en Android puede quedar **detrás de la splash** (una `View` Android por encima de la superficie SDL) o no mostrarse nunca; la splash sigue su temporizador y a los 25 s muestra el error genérico mientras el diálogo sigue esperando detrás. Si el usuario pulsa "Reintentar", `restartWith` mata el proceso y el diálogo muere con él sin haberse leído.
- **Estado en 1.0.1:** solo el camino de ROM vacía está guardado con `#if !defined(__ANDROID__)` (`recomp.cpp:729-731`). Los demás no.
- **Estado visible que debería mostrarse:** en Android, `message_box` no debe bloquear: debe escribir el texto en `logs/last_boot_error.txt` + `game.log` y retornar de inmediato (o mostrar un diálogo Android nativo desde el hilo UI). Textos en español, p. ej.: "Un mod no se pudo cargar: <nombre>. Quítalo de SSSVRecompiled/mods y reintenta." / "La GPU no se pudo iniciar. Prueba «Modo seguro Mali»."

### F6 — `check_stored_rom()` y `load_stored_rom()` borran el ROM guardado sin copia ni aviso — GRAVE B
- **Dónde:** `recomp.cpp:198-205` (`check_stored_rom`: `remove()` si el hash falla) y `:223-241` (`load_stored_rom`: mismo borrado).
- **Síntoma:** tras un arranque con ROM corrupta/sustituida, `sssv.n64.us.1.0.z64` desaparece del disco. Como `prepareFolder()` ya había borrado la copia `rom-us.z64` al existir el guardado (paso 0), **no queda ninguna ROM**: el menú solo dice "Elige tu ROM…" sin explicar que la anterior se borró por corrupta. El usuario tiene que volver a buscar su ROM.
- **Estado en 1.0.1:** sin cambiar.
- **Estado visible que debería mostrarse:** "La ROM guardada estaba dañada y se retiró. Elige de nuevo tu ROM USA." + renombrar a `sssv.n64.us.1.0.z64.corrupta` en vez de borrar (conserva evidencia y permite reintento manual).

### F7 — Primer present falso: splash y `boot_ok.txt` con dummy/launcher, no con el juego — GRAVE B (residual)
- **Dónde:** `main.cpp:268-285` (`first_present_logged` con cualquier cambio de `presentProfiler.index()`), `GameActivity.java:238-269` (`hideSplash` escribe `boot_ok.txt`), `touch_controls.cpp:221-224`.
- **Síntoma:** la splash se quita y el arranque se marca como éxito aunque solo haya presentado el workload dummy (320×240 de relleno, `rt64_render_context.cpp:386-394`) o el launcher. Si el juego muere **después** de ese present (p. ej. SIGSEGV en el entrypoint o en el primer task), el usuario ve cerrarse el juego sin splash de error, y `noteLastStartOutcome()` **resetea el contador** (clasifica éxito) en vez de sumar un fallo.
- **Estado en 1.0.1:** sin cambiar (es el diseño del contador).
- **Estado visible que debería mostrarse:** la splash debería quitarse solo con el primer present **con el juego iniciado** (`is_game_started()` + present posterior a `start_game`), y `boot_ok.txt` debería escribirse en ese mismo momento. Si solo presentó el launcher, la splash puede quitarse igualmente (el launcher es visible y usable), pero `boot_ok.txt` no debería marcar éxito de arranque del juego.

### F8 — Fallo de renderer (`Application::setup`): `message_box` + `throw` sin `catch` → `std::terminate` — GRAVE B
- **Dónde:** `rt64_render_context.cpp:345-351` (`setup_result != Success` → `app = nullptr`) → `events.cpp:595-622` (`init_events`: `message_box` + `throw std::runtime_error`) → lanzado en el hilo del juego desde `preinit()` (`ultrainit.cpp:24-30`), sin `try/catch` en `recomp::start()` (`recomp.cpp:904-915`).
- **Síntoma:** SIGABRT (`std::terminate`), proceso muerto, splash muerta; `game.log` con el motivo en inglés ("Unable to initialize Vulkan…") y backtrace, pero en pantalla solo vuelta al menú con el mensaje genérico de ROM. No se escribe `last_boot_error.txt`.
- **Estado visible que debería mostrarse:** "La GPU no se pudo iniciar (Vulkan). Prueba «Modo seguro Mali» en Ajustes y pasa el informe." — requiere capturar el `throw` en el hilo del juego o escribir el error antes de lanzar.

### F9 — Fallo de audio o de versión antes de validar la ROM: el menú culpa a la ROM — GRAVE C
- **Dónde:** `main.cpp:1330-1340` (`reset_audio` false → `EXIT_FAILURE`, tras `message_box`); `main.cpp:1277-1280` (versión inválida → `EXIT_FAILURE`).
- **Síntoma:** idéntico a F2 (flash y vuelta al menú, contador +1, texto "Revisa que la ROM sea la USA…"), pero la ROM está bien: el problema es el dispositivo de audio o un `version_string` mal formado. Diagnóstico engañoso que hace al usuario re-elegir la ROM inútilmente.
- **Estado visible que debería mostrarse:** "No se pudo abrir el audio del teléfono. Reinicia el teléfono y reintenta." / error de versión interna. Requiere escribir `last_boot_error.txt` en estos caminos y que `MainActivity` lo lea.

### F10 — `importRom()` acepta cualquier ROM N64 (otro juego, otra región, truncada) — GRAVE B
- **Dónde:** `MainActivity.java:524-578` (solo `isN64Header`, 4 bytes) + `GameActivity.java:510-525` (pasa `--rom` sin más).
- **Síntoma:** el usuario elige la ROM EU en la app USA (o un Mario 64): la copia se guarda como `rom-us.z64`, el contador se resetea, entra directo… y el nativo la rechaza (`IncorrectRom`/`IncorrectVersion`) → F2. Un intento fallido completo para un error detectable en Java en milisegundos: el nombre interno está en el offset `0x20` y el tamaño esperado es 8.388.608 bytes (USA).
- **Estado en 1.0.1:** parcial: la migración de `rom.z64` heredado sí mira el nombre interno (`romInternalName()`, `:456-471`), pero la importación nueva no lo usa.
- **Estado visible que debería mostrarse:** en el selector, al elegir: "Esa ROM es de la versión Europa / de otro juego. Esta app necesita la ROM USA de Space Station Silicon Valley." Sin copiar el archivo ni resetear el contador.

### F11 — Launcher visible por "hay modos de juego" sin explicación — GRAVE C
- **Dónde:** `main.cpp:224-255` (`auto-start NO: hay modos de juego`) → `draw_hook` (`ui_state.cpp:659-660`) re-muestra el launcher.
- **Síntoma:** el usuario esperaba entrar directo y ve el launcher de PC sin saber por qué; la única explicación está en `game.log`. El botón A grande + pista de v0.4 (`TouchControlsView.java:231`, `MENU_HINT`) sigue existiendo y permite entrar, así que no es un bloqueo, pero es un silencio: un mod `.nrm` que define un modo de juego cambia el comportamiento de arranque sin avisar.
- **Estado visible que debería mostrarse:** Toast o pista en el launcher: "Hay un modo de juego instalado: elige el modo para entrar." (o, si es un mod accidental, indicar su nombre).

### F12 — Splash de 25 s inalcanzable cuando el proceso muere, y engañosa cuando vive bloqueado — GRAVE C
- **Dónde:** `GameActivity.java:150-236` (sondeo cada 250 ms) + paso 4 (`finish()` al retornar `SDL_main`).
- **Síntoma:** (a) Si `main()` retorna `EXIT_FAILURE`/`EXIT_SUCCESS` (F2, F8, F9), la actividad termina antes de los 25 s: el usuario nunca ve la vista de error. (b) Si el nativo está bloqueado en `message_box` (F5), la vista de error aparece a los 25 s con el mensaje genérico mientras el diálogo espera detrás; "Reintentar" mata el proceso y el usuario nunca leyó el motivo real.
- **Estado visible que debería mostrarse:** el error de 25 s debería leer `last_boot_error.txt` **también** si el proceso ya terminó (lo lee `MainActivity`, no la splash): unificar el canal de error en ese archivo (ver §5).

### F13 — Borrado de la copia `rom-us.z64` en `prepareFolder()` antes de saber si el guardado es válido — GRAVE C
- **Dónde:** `MainActivity.java:338-342` (si `rom.isFile() && stored.isFile()` → `rom.delete()`, sin comprobar hash).
- **Síntoma:** si el guardado resulta corrupto después (F6 lo borra), no queda copia de la ROM: hay que re-elegirla desde el selector. La copia solo "ocupa espacio" si el guardado es válido; si no lo es, era el único respaldo.
- **Estado visible que debería mostrarse:** ninguno si se corrige el orden: borrar la copia solo después de validar el guardado (o conservarla hasta el primer present con éxito).

### F14 — `endGameProcess()` + `sleep(300)` en el hilo UI: reinicio con proceso aún vivo — GRAVE C
- **Dónde:** `MainActivity.java:817-838` (`killProcess` + `Thread.sleep(300)`, sin verificar muerte).
- **Síntoma:** si el sistema tarda >300 ms en recoger el proceso `:game`, la nueva `GameActivity` puede arrancar en el proceso viejo, donde SDL/`main()` ya corrió: el hilo SDL no se recrea limpiamente (los estáticos de `SDLActivity` se reinician en `initialize()`, pero el runtime nativo no) → arranque colgado en splash hasta 25 s o negro tras la splash.
- **Estado visible que debería mostrarse:** si el proceso anterior no murió en 300 ms, esperar (con timeout y mensaje "Cerrando el juego anterior…") en vez de lanzar igual.

### F15 — `restoreIfAsked()` sondea procesos con una API que puede no ver `:game` — GRAVE C
- **Dónde:** `MainActivity.java:145-190` (`getRunningAppProcesses()`, hasta 50×100 ms).
- **Síntoma:** en Android modernos `getRunningAppProcesses()` solo devuelve el propio proceso y poco más: puede dar por muerto un proceso `:game` aún vivo y restaurar la copia (sobrescribir el guardado) mientras el juego viejo sigue escribiendo, o lanzar el juego nuevo contra un proceso viejo (F14).
- **Estado visible que debería mostrarse:** ninguno nuevo; es un fix de sincronización (p. ej. archivo de bloqueo `logs/game_running.lock` escrito por `GameActivity` y borrado en `onDestroy()`).

### F16 — `prepareFolder()` falla a medias y `onResume` sigue auto-arrancando — GRAVE C
- **Dónde:** `MainActivity.java:192-210` (el `catch (IOException)` pone el texto pero no retorna).
- **Síntoma:** si `prepareFolder` falló tras crear `mods/` pero antes de copiar `assets/` (p. ej. sin espacio), el menú muestra el error y aun así `maybeAutoStart()` puede lanzar el juego, que fallará por falta de `recomp.rcss`/fuentes con `std::runtime_error` en `init_hook` (§3.3).
- **Estado visible que debería mostrarse:** si `prepareFolder` falló, no auto-arrancar: quedarse en el menú con el error y el botón JUGAR deshabilitado hasta reintentar.

### Los 5 fallos silenciosos más graves (resumen)

1. **F2 — `EXIT_FAILURE` pre-`start()` sin `last_boot_error.txt`:** ROM inválida (o audio/versión) → flash y vuelta al menú; el motivo exacto se pierde y el menú culpa a la ROM.
2. **F5 — `message_box` SDL bloqueante en 5 caminos:** error de mods, renderer, audio, versión, memoria; el diálogo queda detrás de la splash y la vista de error de 25 s miente.
3. **F7 — Primer present falso:** dummy/launcher quitan la splash y marcan éxito; un crash posterior no cuenta como fallo de arranque.
4. **F6 — Borrado destructivo del ROM guardado:** hash incorrecto → `remove()` sin copia; el usuario pierde su ROM y el menú no dice por qué.
5. **F8 — Fallo de renderer → `std::terminate`:** `throw` sin `catch` en el hilo del juego; SIGABRT sin `last_boot_error.txt` y con mensaje genérico de ROM en el menú.

(En 1.0, el nº 1 era F1, el SIGSEGV del hilo VI; en 1.0.1 F1 está corregido y estos cinco son los que quedan.)

---

## 5. Especificación del flujo correcto de arranque (para 1.1)

El orden correcto es el del clic "Start Game" del launcher (`ui_launcher.cpp:457-465`), con cada paso en el punto exacto donde sus precondiciones ya se cumplen. **No cambiar el orden de 1.0.1; cerrar los huecos de §4.**

### 5.1 Orden normativo (fases, precondición → acción → postcondición)

| # | Fase | Dónde debe ocurrir | Precondición (todo debe ser verdad) | Acción | Postcondición / evidencia |
|---|---|---|---|---|---|
| 0 | Permiso + carpeta | `MainActivity.onResume` → `prepareFolder()` | "All files access" concedido | Crear `mods/`, `portable.txt`, copiar `assets/` si cambia la versión; migrar `rom.z64` por nombre interno | `logs/boot.txt` escrito; **si falla, no auto-arrancar** (F16) |
| 1 | Elegir/validar ROM (Java, barato) | `importRom()` / `hasRom()` | Archivo elegido por el usuario | Comprobar cabecera N64 (4 bytes) **+ nombre interno offset `0x20` + tamaño 8.388.608 (USA)**; rechazar en el selector si no coincide (F10) | Solo ROM de la región llega a `rom-us.z64`; contador reseteado solo si se acepta |
| 2 | Decidir auto-entrada | `maybeAutoStart()` tras `noteLastStartOutcome()` | `!showMenu && !busy && hasRom()` y `auto_start_failures < 2` | Entrar directo; si no, quedarse en menú con el motivo | Sin bucles de reintento (2 fallos = parar) |
| 3 | Matar juego anterior | `startGame()` → `endGameProcess()` | Existe proceso `:game` | `killProcess` **y verificar muerte** (no solo dormir 300 ms) antes de lanzar (F14) | Proceso `:game` muerto confirmado |
| 4 | Actividad + log + splash | `GameActivity.onCreate` | Librerías cargadas | `GameLog.begin()` (sobrescribe `game.log`), `SSSV_RES_SCALE`, splash morada + sondeo 250 ms | Splash visible antes de que el nativo tarde |
| 5 | Hilo SDL → `main()` | `SDLMain` → `SDL_main` | Args `--data/--rom/--start` | Redirigir salida + crash handler; `HOME` + `chdir` a `SSSVRecompiled/`; fijar versión de app | `[SSSV][BOOT] main() t+0ms`; si `chdir` falla, **abortar con error**, no seguir (paso 5) |
| 6 | Audio + registro | `main()` antes de ROM | `version_string` válido | `reset_audio()`; `register_config_path()`; `register_game()`; `init_config()`; callbacks | `[SSSV][BOOT] audio listo`; **cualquier fallo aquí escribe `last_boot_error.txt`** (F9) |
| 7 | Validar + guardar ROM (nativo) | `sssv_android_select_rom_if_any()` | `config_path` y juego registrados | `select_rom` (XXH3) o marcador (tamaño+mtime) o `check_all_stored_roms()`; **escribir el motivo exacto en `last_boot_error.txt` si se rechaza** (F2) | `is_rom_valid()` refleja el hash real; el marcador nunca es la única validación |
| 8 | `recomp::start()` (1): ROM, gfx, ventana | `recomp.cpp:837-866` | Paso 7 OK | `check_all_stored_roms()` → `create_gfx()` (SDL + hint orientación) → `create_window()` (Vulkan) → `initialize_mods()` + `scan_mods()` | `is_rom_valid()` verdadero; ventana Vulkan creada; mods escaneados (el conteo de modos ya es exacto) |
| 9 | `recomp::start()` (2): RDRAM + hilos | `recomp.cpp:884-915` | Ventana creada | `mmap` RDRAM (8 MB, resto protegido) → hilo del juego → `preinit()` → `init_events()` | Hilos Gfx/SP listos; si `mmap` falla, error escrito, no `return` silencioso |
| 10 | Contexto RT64 | Hilo Gfx → `create_render_context` | `rdram` + ventana | `set_render_hooks()` → `RT64::Application::setup` (Vulkan + shaders) → `sssv_rt64_app` asignado | `[SSSV][BOOT] create_render_context …ms`; si falla, **`last_boot_error.txt` + vuelta al launcher**, no `throw` sin `catch` (F8) |
| 11 | VI dummy **antes** del hilo VI | `init_events()`, antes de `vi.thread` | Contexto RT64 creado (o su fallo ya gestionado) | Inicializar los dos `ViState` con `dummy_mode` + `framebuffer 0x80700000`; lanzar hilo VI; guarda por tick; **además guarda dentro de `update_vi()`** (F4) | Primer tick VI seguro aunque `is_game_started()` ya sea `true` |
| 12 | Auto-start diferido | `update_gfx()`, hilo principal, cada 1 ms | `sssv_rt64_app != nullptr` **y** `is_rom_valid()` **y** `game_mode_count() == 0` | **Una sola vez:** `update_game_mod_id(mod_game_id)` → `recomp::start_game(game_id, {})` → `recompui::hide_all_contexts()` | `[SSSV][BOOT] auto-start: launcher saltado…`; si hay modos → launcher visible **con explicación** (F11); si ROM inválida → launcher visible (no `EXIT_FAILURE` previo: el paso 7 ya no debe abortar el proceso, ver 5.2) |
| 13 | Carga del juego | Hilo del juego, `wait_for_game_started()` | `game_status == Running` | `load_stored_rom()` (XXH3; si falla → `last_boot_error.txt` + `None` + volver a esperar, **sin** borrar el archivo: renombrar a `.corrupta`, F6) → `init()` (overlays + DMA 1 MB + IPL3) → `on_init` (restaurar símbolos `0x8F…`) → `load_mods()` (error → `last_boot_error.txt`, sin `message_box` en Android, F5) → `init_heap` + `init_saving` | ROM en `pi.cpp::rom`; overlays cargados vía hook `dma_read` |
| 14 | Entrypoint | Hilo del juego | Pasos 11 + 13 | `recomp_entrypoint` (0x80125900) → `func_80125950` → `init2` → hilo principal del juego → `osCreateScheduler` → **el juego fija su `osViSetMode()`** | El dummy deja de usarse; el modo real gobierna `update_vi()` |
| 15 | Primer fotograma **del juego** | Hilo Gfx + hilo principal | Juego iniciado | Tasks Gfx → RT64 → present; `sssv_has_presented` solo si `is_game_started()` **y** el present es posterior a `start_game()` (F7); `hideSplash()` + `boot_ok.txt` en ese momento | Splash fuera; `boot_ok.txt` = "el juego presentó", no "algo presentó" |
| 16 | Juego en marcha | — | Paso 15 | `update_gfx` sigue (FPS por `presentProfiler`, opciones de pausa); `draw_hook` ya no re-muestra el launcher porque `is_game_started()` es `true` | `[SSSV][FPS] …` cada 5 s |

### 5.2 Reglas invariantes (para 1.1)

1. **Nunca `start_game()` antes de `recomp::start()`** (F1). El único disparo es el paso 12, con RT64 creado.
2. **Nunca `EXIT_FAILURE` silencioso antes de `recomp::start()` sin dejar `last_boot_error.txt`.** El canal único de error pre-arranque es `SSSVRecompiled/logs/last_boot_error.txt` (español, una línea de motivo + una de acción). Lo escriben: `select_rom_if_any` (F2, con el `RomValidationError` exacto), `reset_audio` / versión (F9), `init_events` / fallo de renderer (F8), `load_stored_rom` (ya lo hace), `load_mods` (F5). `MainActivity.noteLastStartOutcome()` lo lee y lo muestra en el menú si la splash ya no existe (F12).
3. **`message_box` en Android no bloquea.** Centralizar en `recompui::message_box` (`ui_state.cpp:903-906`): en `__ANDROID__`, escribir en `last_boot_error.txt` + `stderr` y retornar; el diálogo nativo Android, si se quiere, se muestra desde el hilo UI de `GameActivity`, nunca desde un hilo nativo bloqueado (F5).
4. **El marcador `.rom_validated` nunca sustituye al hash.** Solo ahorra la primera lectura; `check_all_stored_roms()` en `recomp::start()` y `load_stored_rom()` siempre hashean. Si se quiere ahorrar más, el marcador debe guardar el hash XXH3, no tamaño+mtime (F2/F7 de 1.0-beta).
5. **No borrar la ROM guardada.** Hash incorrecto → renombrar a `sssv.n64.us.1.0.z64.corrupta` (o `.eu.`), avisar en español y pedir re-elegir (F6). No borrar la copia `rom-us.z64` hasta validar el guardado (F13).
6. **`boot_ok.txt` = juego presentó.** Escribirlo solo con `is_game_started()` + primer present posterior (F7). Un present del launcher no es éxito de arranque.
7. **Guarda en `update_vi()`.** La invariante "mode nunca es nullptr" debe sostenerse en la propia función, no solo en sus llamantes (F4).
8. **Validación Java completa.** Nombre interno + tamaño en `importRom()` antes de copiar (F10); `prepareFolder()` que falla bloquea el auto-start (F16); `endGameProcess()` verifica muerte (F14).
9. **El launcher es un estado válido, no un fallo.** Si el auto-start no dispara por modos de juego, el usuario debe ver por qué en español (F11); la pista del botón A (v0.4) debe seguir visible.
10. **Cada fallo deja una línea `[SSSV][BOOT]` en `game.log`.** Sin línea, el fallo no existe para el diagnóstico: hoy F2 deja una línea sin motivo, F8 deja el motivo en inglés y F9 no deja ninguna.

### 5.3 Checklist de verificación en teléfono (1.1, con `game.log` + `last_boot_error.txt`)

1. ROM válida guardada → splash → juego, sin launcher. Log: `main()` → `ROM validada` → `recomp::start()` → `create_render_context` → `auto-start: launcher saltado` → `first present`. Sin SIGSEGV en "VI Thread".
2. Sin ROM → selector; elegir ROM USA → entra directo. Primera vez: validación completa (el marcador de la versión anterior no sirve).
3. ROM EU en app USA → rechazo **en el selector** (F10) o, como mínimo, menú con "es de la versión Europa" + `last_boot_error.txt` con `IncorrectRom`, nunca splash infinita ni cierre sin mensaje.
4. ROM corrupta (mismo nombre, hash distinto) → `last_boot_error.txt` con el motivo, guardado renombrado a `.corrupta` (no borrado), menú con "estaba dañada".
5. Dos intentos fallidos seguidos → "no se reintentará solo"; JUGAR manual sigue; al elegir ROM válida, contador a cero.
6. >25 s sin presentar con proceso vivo → error en español con Reintentar / Volver al inicio; el motivo es el de `last_boot_error.txt`, no el genérico.
7. Mod `.nrm` que define modo de juego → launcher visible con explicación, botón A funciona.
8. Mod corrupto → `last_boot_error.txt` "Un mod no se pudo cargar: <nombre>…", vuelta al launcher, sin diálogo bloqueante detrás de la splash.
9. Salir por pausa → menú, sin re-entrar; JUGAR vuelve al juego; cargar copia → reinicia y entra directo.

---

## 6. Evidencia, límites y archivos

- **Árbol auditado (1.0.1):** `upstream/src/main/main.cpp` (1.550 líneas), `android-port/host/src/sssv_android_frontend.cpp` (272) + `android_main.cpp` (204) + `android/touch_controls.cpp` (318), `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/MainActivity.java` (904) + `GameActivity.java` (525), `upstream/lib/N64ModernRuntime/librecomp/src/recomp.cpp` (~940) + `pi.cpp`, `upstream/lib/N64ModernRuntime/ultramodern/src/events.cpp` (640) + `ultrainit.cpp`, `upstream/lib/RecompFrontend/recompui/src/base/ui_launcher.cpp` + `ui_state.cpp`, `upstream/lib/RecompFrontend/recompui/src/renderer/rt64_render_context.cpp`, `upstream/RecompiledFuncs/` (USA), `work/rea-eu-100/` (EU: `n64recomp-eu/sssv.eu.syms.v2.toml`, `RecompiledFuncs_v2/`, `eu-tree/src/main/main.cpp`, `eu-host/src/sssv_android_frontend.cpp`, `INFORME_EU_1_0_BETA.md`).
- **Informes usados como fuente secundaria (1.0 / v0.4, fuente sobrescrito):** `INFORME_BUILD_1.0_FINAL.md`, `INFORME_BUILD_1.0.1_FINAL.md` (§2-§3), `INFORME_BUILD_v0.4_FINAL.md`, `INFORME_BUILD_1.0-BETA_FINAL.md`.
- **Evidencia binaria propia:** extracción de `libSssvRecomp.so` + `classes.dex` de los tres APK en `/tmp/sssv_audit/{v04,v10,v101}/` (efímero, no entregable): conteos de "auto-start" (0 / 1 / 4), presencia de `maybeAutoStart` / `lastAutoStartMs` / `auto_start_failures` / `boot_ok.txt` / `Reintentar` / `rom-us.z64` por versión (ver §2.5). Tamaños: v0.4 45.810.183 bytes (SHA-256 `62ae3273…`), 1.0 USA 45.430.299 (`dc70ed91…`), 1.0.1 USA 45.434.395 (`660a4527…`).
- **No verificado en esta auditoría (fuera de alcance o sin teléfono):** render al 100% en el Edge 40 Neo; tiempo real de compilación de shaders en frío; comportamiento PAL 50 Hz de EU en teléfono (`osTvType`, §3.4); si `SDL_ShowSimpleMessageBox` en Android muestra diálogo visible o no (se audita el código que lo llama, no su presentación en el teléfono); `getRunningAppProcesses()` en el Android exacto del usuario (F15). Todo ello requiere `game.log` + `last_boot_error.txt` tras un intento en el teléfono.
- **No se modificó código.** Solo se leyó y se escribió este informe.
