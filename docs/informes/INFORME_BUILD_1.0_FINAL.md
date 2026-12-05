# INFORME BUILD 1.0 FINAL — SSSV arm64 (Android, Mali)

**Fecha:** 2026-12-05 (São Paulo) · **Sucesora de 1.0-beta (code 10)** · **Paquete:** `com.cristhiantey.sssvrecompiled` (sin cambiar, instala encima de 1.0-beta sin perder guardados) · **Teléfono objetivo:** Motorola Edge 40 Neo (Dimensity 7030, Mali-G68 MC4, Vulkan del sistema, sin Turnip, sin root)
**ROMs del usuario:** USA 1.0 (SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b`) y Europa (SHA-1 `23710541bb3394072740b0f0236a7cb1a7d41531`) — **no van dentro de los APK**.

## 1. Resultado

| | USA | EU |
|---|---|---|
| Archivo | `~/workspace/your_files/SSSV-arm64-1.0.apk` | `~/workspace/your_files/SSSV-arm64-EU-1.0.apk` |
| Tamaño | **45.430.299 bytes** | **45.446.683 bytes** |
| SHA-256 | `dc70ed91d68d7014e9629fd9db90c5f6c90dd704d71758663449c958807250d7` | `3ffc1110c54023b427740559a418f2d2be68856c30fea4ad5576fa0d94bd180b` |
| versionCode / versionName | 11 / **1.0** | 11 / **1.0** |
| `aapt2 dump badging` | Solo arm64-v8a, MainActivity lanzable, minSdk 30 / targetSdk 36, label «SSSV arm64» | Igual |
| `apksigner verify` | v3 true, 1 firmante | v3 true, 1 firmante |
| `zipalign -c -P 16 4` | OK | OK |
| ROM dentro / Turnip | 0 / 0 | 0 / 0 |
| Marca de agua | «Cristhian Tey» en classes.dex (×2) | Igual |

Los dos APK comparten paquete: instalar uno sustituye al otro; los guardados no chocan (nombres distintos por `game_id`). Los APK 1.0-beta antiguos siguen en `~/workspace/your_files/` sin tocar, por si hace falta volver atrás.

## 2. Qué cambió vs 1.0-beta (solo las 2 cosas pedidas)

### 2.1 Iconos táctiles v2 — que se vean perfectamente bien

Base: 13 SVG de 1.0-beta (`android-port/svg-sources/ic_sssv_*.svg` + VectorDrawable + trazado Canvas en `TouchControlsView.java`). El usuario dijo que no se veían perfectamente bien. Informe completo: `android-port/ICONS_1_0_FINAL.md`.

- **Icono más grande en el botón:** redondo 1.05r → **1.32r**, ancho 0.85r → **1.02r**, lápiz/disquete 0.62 → **0.78** de la altura. Cada glifo llena ~85-90% de su caja 24×24 (antes ~60%).
- **Trazos más gruesos, formas más simples, outline oscuro grueso #1E0B33 (1.6)** en cada forma + relleno blanco/vivo; acentos con sub-trazo oscuro más ancho debajo del fucsia. Se quitaron detalles que a tamaño real eran ruido (estrellita del cohete, puntito del rayo, segunda línea de L/R, anillo punteado de START, órbita punteada del stick).
- **Por icono:** A cohete más grande con ventana mayor; B planeta r 7.2 con anillo grueso en dos arcos (superior por detrás, inferior por delante, efecto Saturno); Z rayo grueso con banda fucsia ancha; **L/R rediseño total** — de ala plana a **swoosh grueso con estela** (la plana se veía como dos elementos sueltos; probadas 4 variantes a tamaño real y ganó el swoosh+estela); C flechas mucho más grandes con franja gruesa; START anillo sólido grueso + play mayor; menú barras de 3.4; ✎/💾 más grandes; stick con pomo 0.52r con outline, órbita sólida y **marcas N/E/S/O dentro del anillo** (en la beta lo cruzaban y se salían del botón).
- **La letra se conserva, más grande:** A, B, Z, L, R, START y la A grande del menú, porque el juego pide «pulsa A/B/Z/L/R/START» y solo la letra identifica el botón sin dudar. Ahora es **0.34r (antes 0.28r)**, blanca casi opaca con **sombra oscura**; en botones anchos va en +0.55r (antes +0.62r, que rozaba el borde inferior). Sin letra: C (la dirección es la etiqueta), menú y stick.
- **Verificación visual real:** cada botón renderizado a su tamaño real en px a densidad 2.625x (Edge 40 Neo) — A 44dp→231 px, B/Z 30dp→157 px, C 21dp→110 px, stick 64dp→336 px — y revisado a ojo en imagen (`android-port/icon-check/v2_sheet.png`, `v2_sheet_x3.png`, `beta_sheet.png` para comparar, `l_variants_x3.png` con la iteración L/R). Comparación automática SVG ↔ VectorDrawable: **0 diferencias** en las 14 parejas. SVG nuevos versionados en `android-port/svg-sources/v2/` (los de la beta quedan intactos); las 3 copias actualizadas sin divergencias.
- Conservado: multitouch por pointerId, deadzone del stick **5%** (aplicada de verdad), editor de layout ✎, animación al pulsar (~10% + halo fucsia ~90 ms).

### 2.2 Arranque directo — eliminada la interfaz de PC

Problema del usuario: al entrar y colocar la ROM, la app lo mandaba al launcher de PC (RecompFrontend/RmlUi, estilo escritorio) en vez de entrar directo al juego.

Investigación (flujo real, no adivinado): `GameActivity` ya pasaba `--start`, pero nadie lo usaba para saltar el launcher — `g_start_directly` solo decidía si la falta de ROM era fatal, y `main.cpp` llamaba `recomp::start()` incondicionalmente. El arranque real es: «Start Game» llama `recomp::start_game(game_id, {})` → `game_status = Running` → el hilo del juego carga el ROM guardado. Y `draw_hook` solo muestra el launcher cuando NO hay juego iniciado. Conclusión: **no hizo falta reescribir el frontend ni simular A**: basta llamar a `recomp::start_game()` antes de `recomp::start()`.

- **Con ROM válida guardada:** abrir la app → `MainActivity` entra directo a `GameActivity` → **splash morada propia** («SSSV arm64 · Cristhian Tey», «Cargando el juego…», botón «Volver al inicio») → el juego. Sin menús de PC en el camino. La splash se quita con fundido al primer fotograma (`nativeHasPresented()` sondeado cada 250 ms); a los 15 s avisa «Sigue cargando…».
- **Sin ROM:** solo el **selector de ROM propio de Android** (morado, en español: «Elige tu ROM de Space Station Silicon Valley (USA) para empezar») → al elegirla y validarla (cabecera N64), entra directo al juego.
- **Cambiar ROM:** en el menú de inicio (botón «Cambiar ROM») o desde pausa ☰ → «Salir al inicio» → menú → «Cambiar ROM». Al elegir otra, entra directo.
- **Ajustes:** en el menú (Ajustes morados: gráficos, FPS, VSync, sonido, táctiles) y dentro del juego en pausa ☰ → «Ajustes rápidos» (calidad, FPS, VSync, volumen, opacidad). «Texturas seguras», FPS y VSync siguen funcionando igual (no se tocaron).
- **Mods:** en el menú (botón Mods, .nrm/.rtz) y en el menú avanzado del juego. **Informe:** en el menú («¿Problemas? Enviar el informe»).
- **Salir:** pausa ☰ → «Salir al inicio» (llega al menú y **se queda ahí**, no re-entra solo; `EXTRA_SHOW_MENU`); error de GPU → «Salir al inicio». Las copias de partida siguen en pausa ☰ → «Copias de partida» (restaurar reinicia y entra directo, como antes).
- **Anti-bucle:** si el juego no arranca (ROM con cabecera N64 pero hash incorrecto: el nativo la rechaza y el proceso `:game` termina), el regreso al menú en menos de 10 s **no** reintenta solo; muestra «El juego no arrancó. Revisa que la ROM sea la USA…» y espera a que el usuario toque JUGAR.

**Pantallas de PC que quedan: ninguna visible.** El menú del launcher se sigue construyendo en `create_menus()` (código upstream, inofensivo) pero nunca se muestra porque el juego ya está iniciado antes del primer fotograma; la música del launcher se inicializa pero nunca suena. Lo único de escritorio que sigue existiendo es el **menú de configuración dentro del juego** (Gráficos/Controles/Sonido/Mods), que se abre como antes con Select o desde pausa ☰ → «🎮 Menú avanzado (mando y teclado)» — intencional: es la única vía para remapear mando/teclado, y queda documentado en el menú de pausa.

Archivos tocados (arranque): `upstream/src/main/main.cpp` (auto-start tras validar ROM + log `[SSSV][BOOT] auto-start: launcher saltado…` + flag `sssv_has_presented` + `version_string` «1.0.0»), `android-port/host/src/sssv_android_frontend.h/.cpp`, `android-port/host/src/android/touch_controls.cpp` (JNI `nativeHasPresented`), `GameActivity.java`, `MainActivity.java`, `SettingsActivity.java` (pie «1.0»).

**EU sincronizado:** `eu-tree/src/main/main.cpp` y `eu-host/src/sssv_android_frontend.cpp` son copias, no enlaces — se aplicaron los mismos cambios de arranque directo (diff USA↔EU de main.cpp muestra solo las diferencias EU legítimas: rom_hash, internal_name, game_id). Java/res EU copiados desde android-port (`GameActivity` con splash, `TouchControlsView` v2, 14 `ic_sssv_*.xml` v2; `MainActivity` re-parcheada con valores EU; `SettingsActivity` con default EU 50 Hz; `SaveSlots` EU intacto). Build nativo EU incremental exit 0 (~80 s).

### 2.3 Lo que NO se tocó

Texturas, FPS, EU (salvo la sincronización de arranque/iconos), ni la lógica de guardado/restauración. La app (launcher, ajustes, controles, logo, marca, empaquetado) es propia e independiente; el motor sigue siendo N64Recomp + RT64 + SDL2 upstream — no se reescribió.

## 3. Build

| Paso | Resultado | Log |
|---|---|---|
| Rebuild nativo USA (arranque directo) | BUILD_EXIT=0 | agente de arranque |
| Strip USA .so (llvm-strip NDK r28c) | 162.590.648 → 15.885.928 bytes | — |
| Empaquetado USA (`package_apk_sssv_1.0.sh`, code 11 / 1.0) | PACKAGE_OK | `work/logs/package_usa_1.0.log` |
| Build nativo EU (`build_native_eu.sh all`, -j2) | exit 0, .so EU 15.901.928 bytes | `work/rea-eu-100/logs/cmake_build_eu.log` |
| Empaquetado EU (`package_apk_sssv_eu_1.0.sh`, code 11 / 1.0) | PACKAGE_OK | `work/logs/package_eu_1.0.log` |

Verificación de cadenas en los .so empaquetados: USA `auto-start: launcher saltado`, `sssv_safe_textures`, `sssv.n64.us.1.0`, 0 rastros de EU; EU `auto-start: launcher saltado`, `sssv.n64.eu.1.0`, `sssv_safe_textures`, 0 rastros de USA.

## 4. Qué debe probar el usuario en el teléfono

1. **Arranque directo (USA):** abrir la app con la ROM USA ya guardada: splash morada y luego el juego, **sin** el launcher de PC. Buscar en `SSSVRecompiled/logs/game.log`: `[SSSV][BOOT] auto-start: launcher saltado, entrando directo al juego t+…ms` y `[SSSV][BOOT] first present t+…ms`.
2. **Sin ROM:** borrar/renombrar la ROM guardada: debe salir solo el selector de ROM; elegirla → entra directo.
3. **Salir y volver:** pausa ☰ → «Salir al inicio»: quedarse en el menú (JUGAR / Cambiar ROM / Ajustes / Mods / informe) sin re-entrar solo; tocar JUGAR vuelve al juego. Cambiar ROM desde ahí.
4. **Iconos:** en el juego, mirar cada botón a tamaño real — sobre todo **L/R** (swoosh nuevo), **B** (que el anillo no se confunda con el fondo) y **Z** (que la banda fucsia no se lea separada del rayo). Si alguno sigue sin verse bien, mandar **una captura de los botones durante el juego** indicando cuál.
5. **Ajustes rápidos en pausa:** cambiar FPS y VSync; deben seguir aplicando en vivo. Copias de partida: cargar una → reinicia y entra directo.
6. **EU (APK separado):** cargar el ROM Europa legítimo, comprobar menús en español, 50 FPS y guardado, pasar `game.log`.

## 5. Para GitHub 1.0

Carpeta `~/workspace/sssv-recompilado-apk/github-1.0/` (antes `github-1.0-beta/`): README + PARA_GITHUB.md actualizados a v1.0 (tag `v1.0`, nombres/SHA/tamaños/code 11 de ambos APK, instalación con arranque directo). Los 2 APK van como **assets de la release, no commiteados**. Nada subido por el agente: lo sube el usuario desde su cuenta cristhiantey (la conexión vinculada no puede crear releases ni adjuntar binarios). La 1.0 final será code 11; la siguiente versión, code 12 o superior.

## 6. Honestidad

Render al 100% y EU en teléfono **SIN confirmar** hasta que el usuario pruebe ambos APK en su Edge 40 Neo y pase el `game.log` — como en la 1.0-beta, solo cambia que el arranque directo y los iconos v2 sí están verificados en código y compilación. Si aparece el launcher o la app vuelve sola al menú, pasar el `game.log` completo.
