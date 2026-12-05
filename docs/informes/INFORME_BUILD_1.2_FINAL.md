# SSSV arm64 1.2 — Informe final de build

Fecha: 2026-12-05. Autorización del usuario (2026-12-05 13:30): «Sí, autoriza
ejecutar N64Recomp y el build de la 1.2».

## Entregable

| Dato | Valor |
|---|---|
| APK | `~/workspace/your_files/SSSV-arm64-1.2.apk` |
| Tamaño | 49.153.563 bytes |
| SHA-256 | `a8bcbbd8d8dce9b756e4b66c691c2988175c1b28cf9ad91cf831d1ef96b53834` |
| Paquete | `com.cristhiantey.sssvrecompiled` |
| versionCode / versionName | 15 / 1.2 |
| Firma | debug del toolchain, **la misma que la 1.1.1** (cert SHA-256 `8594ea8a80230e5d788c49e9872356b68e67e0bfb98bccfc0aff131ea77778d4`) — se instala encima de la 1.1.1 y los guardados se conservan |
| Solo | arm64-v8a (`native-code: 'arm64-v8a'`) |

Scripts: `work/build_native_1.2.sh` (CMake + NDK r28c, `-j2`, TMPDIR en disco)
y `android-port/build/package_apk_sssv_1.2.sh` (aapt2 + javac + d8 + zipalign +
apksigner), derivados de los de la 1.1.1 con versionCode 15 / versionName 1.2.
Build nativo supervisado en primer plano: configure OK + build OK sin errores
(0 `error:` en `work/logs/cmake_build_usa_1_2.log`; solo warnings ya conocidos
de SDL2/RT64). Empaquetado: `PACKAGE_OK`.

## 1. Regeneración con N64Recomp: IDÉNTICA

El motor se regeneró antes de este build y el veredicto fue **idéntico**: el
motor actual ya es el regenerado. Detalle completo en
`work/regen-1.2/REGEN_COMPARACION.md` (no se copió nada de `work/regen-1.2/`
a `upstream/`).

- USA: 1812 funciones, los 37 archivos de `RecompiledFuncs/` byte-idénticos;
  `patches.bin` 91.792 B, md5 `efb5277cf8ce0b9244041abaf5fa3e9a` idéntico.
- EU: 1821 funciones, 37 archivos idénticos; `patches.bin` 91.792 B, md5
  `bf1d7ff25eac0ae3b162abdd7d9f3764` idéntico.
- Única diferencia: `patches_bin.c` EU difiere solo en **formato del texto**
  (hex `0x..` estilo xxd en la 1.1 vs decimal con signo de `file_to_c` en el
  regenerado): los 91.792 bytes de datos son idénticos. Sin consecuencia: el
  `.c` compila al mismo array con el mismo símbolo.
- ROMs verificadas como entrada (nunca en ningún entregable): USA SHA-1
  `e5e09205aa743a9e5043a42df72adc379c746b0b`, EU SHA-1
  `23710541bb3394072740b0f0236a7cb1a7d41531`; entrypoint `0x80125900` en ambas.
- Consecuencia: **ninguna regresión del motor frente a la 1.1.1**; todo lo que
  cambia en la 1.2 es código de arranque / ajustes, no el juego recompilado.

## 2. El hueco de la ROM inválida: cerrado

Antes (1.1.1): si la ROM no era válida, `main.cpp` hacía `return
EXIT_FAILURE` **antes** de `recomp::start()`. La app se cerraba sin explicar
nada y el usuario no podía elegir otra ROM sin reinstalar o borrar datos.

Ahora (1.2, `upstream/src/main/main.cpp`, verificado con grep antes de
compilar): la ROM inválida **ya no** hace `return EXIT_FAILURE`. El flujo
entra al launcher con `sssv_auto_start_declined=true`, `boot_state LAUNCHER`
y `register_region(sssv_android_active_game_id())`, y el log deja constancia:

```
[SSSV][BOOT] ROM no válida: se entra al launcher (sin EXIT_FAILURE) t+...ms
```

(cadena presente en el `.so` empaquetado, verificada con `grep -a`). El
usuario ve el menú y puede elegir otra ROM. La ROM corrupta sigue
retirándose a `.corrupta` (conservada como `.corrupta.prev`), no se borra.

## 3. Try/catch en el hilo de gráficos + `std::exit` eliminados

Dos vías por las que un fallo de render mataba el proceso sin llegar al menú:

- `upstream/lib/N64ModernRuntime/ultramodern/src/events.cpp`:
  `gfx_thread_func` ahora envuelve `create_render_context` en try/catch: si
  falla, pone `renderer_setup_result = GraphicsDeviceNotFound`, señala
  `thread_ready` y **retorna** (el launcher/menu recibe el motivo en español
  en vez de un SIGABRT). El bucle de acciones también tiene try/catch por
  acción (acción que falla → se ignora y se sigue) y el shutdown está
  protegido. Cadenas presentes en el `.so`: `create_render_context falló` (×2)
  y `acción de render ignorada` (×2).
- `upstream/lib/RecompFrontend/recompui/src/renderer/rt64_render_context.cpp`:
  `map_setup_result` y `map_graphics_api` **ya no hacen `std::exit`**: un
  resultado no contemplado devuelve `GraphicsDeviceNotFound` y un API no
  contemplada devuelve `Auto` (fallback). Verificado: 0 `std::exit` en ese
  archivo.

Efecto conjunto: un fallo de Vulkan ya no es un cierre seco; es un error que
llega al menú con su motivo, y el usuario puede cambiar de modo de render y
reintentar.

## 4. Los dos modos de render: Calidad y Seguro, los dos en Vulkan

Nuevo ajuste en `SettingsActivity.java` — selector **«Modo de render
(Vulkan)»** (Calidad / Seguro (Mali)) — que escribe en `graphics.json`:
`sssv_render_mode` (`"quality"` | `"safe"`), `sssv_mali_safe_mode`,
`msaa_option` y `hpfb_option`. `writeDefaults` escribe
`sssv_render_mode: "safe"`. Marca de agua de Ajustes: «1.2».

| Modo | Qué hace |
|---|---|
| **Seguro (Mali)** — por defecto en Android | Sin mezcla dual-source, resolución 1x, sin MSAA ni HDR, filtrado cercano, sin copias de framebuffer, sprites originales. Es el camino que reconstruye los shaders sin dual-source en Mali-G68. |
| **Calidad (Vulkan)** | Lo que el driver dice soportar: mezcla dual-source, MSAA 2X, HDR Auto. |

En el código (`upstream/src/game/config.cpp` + `upstream/include/sssv_config.h`):
opción enum `sssv_render_mode` (`"quality"` | `"safe"`, default Safe en
Android); `get_mali_safe_mode_enabled()` usa el modo como fuente de verdad,
con fallback al booleano. El log de arranque deja el modo elegido:

```
[SSSV][MALI] safe mode ... — modo de render (Vulkan): ...
```

(cadena `Modo de render (Vulkan)` presente en el `.so` y en `classes.dex`).

**Por qué no hay OpenGL:** RT64 no tiene backend OpenGL en Android — solo
Vulkan (y Metal en Apple). No existe un «modo OpenGL» que ofrecer, y
ofrecerlo sería mentir: en Mali-G68 el único camino real es Vulkan del
sistema, con los dos perfiles de arriba. Por eso ningún texto de Ajustes
menciona OpenGL (verificado: 0 menciones en `SettingsActivity.java`,
`config.cpp` y `main.cpp` salvo el comentario interno que explica que no
existe backend OpenGL). Las únicas menciones a `android.opengl.*` en el
`classes.dex` son las clases EGL/GLES20 internas de SDL2 (gestión de la
superficie), no texto visible ni opción de usuario.

## 5. Qué se conservó de la 1.1.1

- **Un solo APK USA + Europa** (código EU renombrado con prefijo `eu_`;
  runtime compartido compilado una sola vez).
- Iconos táctiles v2 (rediseñados, trazo grueso).
- Sin launcher de PC visible: arranque directo al juego con splash morada y
  estados visibles en español (ROM encontrada → ROM verificada ✓ → motor →
  juego), pantalla de error con lista y «Reintentar» a los 60 s.
- Fixes B1–B7: splash solo con present del juego; launcher fallback con la
  región activa; try/catch en preinit; timeout 25→60 s con Reintentar no
  destructivo; limpieza de errores al arrancar; no lanzar si el proceso
  `:game` sigue vivo; guarda dentro de `update_vi()`; Fix A con interruptor
  propio default ON.
- `version_string` del motor: `"1.2.0"` (presente en el `.so`).
- 0 ROM y 0 Turnip en el APK (verificado).

## 6. Verificación en disco (todo OK)

| Comprobación | Resultado |
|---|---|
| aapt2 dump badging | `com.cristhiantey.sssvrecompiled`, versionCode 15, versionName 1.2, `native-code: 'arm64-v8a'`, `launchable-activity: ...MainActivity`, minSdk 30 / targetSdk 36, Vulkan requerido |
| apksigner verify --verbose | v3 **true**, v1/v2/v3.1/v4 false, **1 firmante**, cert SHA-256 `8594ea8a…77778d4` = misma firma debug que la 1.1.1 |
| zipalign -c -p 4 | OK |
| 0 ROM en el APK | 0 archivos `.z64`/`.n64`/`.v64` |
| 0 Turnip | 0 restos Turnip/PanVK/AdrenoTools/GpuDriver |
| `.so` empaquetado | `sssv.n64.us.1.0` ×2, `sssv.n64.eu.1.0` ×1, `eu_func_80125950` ×1, `sssv_render_mode` ×1, `Modo de render (Vulkan)` ×1, `ROM no válida: se entra al launcher` ×1, `create_render_context falló` ×2, `acción de render ignorada` ×2, `1.2.0` presente |
| `classes.dex` | `Cristhian Tey` ×2, `Modo de render (Vulkan)` ×1 |
| Tamaño / SHA-256 | 49.153.563 B / `a8bcbbd8d8dce9b756e4b66c691c2988175c1b28cf9ad91cf831d1ef96b53834` |
| Libs | `libSssvRecomp.so` 19.611.216 B + `libSDL2.so` 1.408.760 B (stripped), en `lib/arm64-v8a/` |

Nota de verificación: las tres cadenas con acentos (`válida`, `falló`,
`acción`) dan 0 con `strings` clásico porque corta en el byte UTF-8
(0xC3); con `grep -a` sobre el `.so` están presentes (conteos de la tabla).
No es una ausencia real.

## 7. Lo que SOLO se puede confirmar en el teléfono

Nada de esto es verificable en disco; hace falta probarlo en el Edge 40 Neo:

1. **Arranque USA**: con el ROM USA, la app entra directo al juego y se ve
   el título / Eve (sin pantalla negra, sin vuelta silenciosa al menú).
2. **Arranque EU**: con el ROM Europa, lo mismo en PAL (menús en español,
   50 FPS reales) y **cambio USA ↔ EU sin reinstalar** (elegir la otra ROM
   en el menú).
3. **Cambiar Calidad ↔ Seguro**: en Ajustes → «Modo de render (Vulkan)»,
   cambiar de modo, volver al juego y comprobar si el render cambia
   (negro/rayas en Calidad → probar Seguro; Seguro es el default).
4. **Arranque en frío**: cerrar la app del todo (quitar de recientes) y
   volver a abrir: debe entrar directo al juego sin quedarse en la splash.

**Si algo fallara, hace falta exactamente esto (nada más, nada menos):**

- `SSSVRecompiled/logs/game.log` **completo** (tras 10 s en el título o en
  el punto donde se quede), y
- `SSSVRecompiled/logs/last_boot_error.txt` (si existe).

**El discriminador es dónde se corta el log:** la última línea del `game.log`
dice en qué fase murió — si se corta en la validación del ROM (problema de
ROM/región), en `create_render_context` / `[SSSV][GFX]` (problema de Vulkan
o del modo de render), en `[SSSV][MALI]` (texturas/fallback Mali), o después
del primer present (problema ya dentro del juego). Sin el log completo no se
puede distinguir entre esas cuatro causas; con el log, sí.

## 8. GitHub (nada subido)

Carpeta `github-1.2/` en `~/workspace/sssv-recompilado-apk/github-1.2/`
(copia de `github-1.1.1/` actualizada): `README.md` + `PARA_GITHUB.md` +
`.gitignore`, tag sugerido `v1.2`, APK `SSSV-arm64-1.2.apk` con SHA-256,
tamaño (49.153.563 B) y versionCode 15. La release la crea el usuario a mano
en github.com (la conexión vinculada no puede crear releases ni adjuntar
binarios). No se subió nada.

## 9. Prueba en teléfono

**Pendiente del usuario** (no se puede probar sin el teléfono): instalar
`SSSV-arm64-1.2.apk` encima de la 1.1.1 y probar los 4 puntos del §7.
Si falla, pasar `game.log` completo + `last_boot_error.txt` (§7).
