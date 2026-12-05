# COMPATIBILIDAD MALI v0.3 — Space Station Silicon Valley: Recompiled (Android, Mali-G68)

**Fecha:** 2026-12-05 · **Teléfono objetivo:** Motorola Edge 40 Neo (Dimensity 7030, Mali-G68 MC4, solo Vulkan del sistema, sin Turnip, sin root)
**Base:** v0.2 (`INFORME_BUILD_v0.2_FINAL.md`) · **Parche:** `work/rt64_sssv_mali_v03.patch` (12 archivos, 714 líneas, `patch -p1 --dry-run` OK sobre la base v0.2 en `work/tmp/baseline_v02/`)
**Alcance de este agente:** solo compatibilidad Mali + opciones. **No se empaquetó el APK** (lo hace el coordinador con el `.so` ya compilado en `work/build/host-android/libSssvRecomp.so`).

## 1. Defaults finales para Mali-G68

Con «Modo seguro Mali» activado (default en Android), esto es lo que el juego usa aunque el menú o el preset digan otra cosa. Apagar el modo seguro devuelve el control al menú/preset.

| Ajuste | Default en Mali-G68 | Dónde se impone | En vivo |
|---|---|---|---|
| Resolución de render | **Original 240p (1x)** — NUEVO en v0.3, era 480p (2x) | Modo seguro la limita a 1x en `set_application_user_config` y en `apply_mali_render_options` | Sí |
| MSAA | **None** (v0.2; default Android + forzado por modo seguro) | `Application::setup` y `apply_mali_render_options` | Sí |
| Mezcla dual-source | **OFF (variantes ND)** con modo seguro; si el driver dice `dualSrcBlend` pero `maxFragmentDualSrcAttachments == 0`, OFF siempre (v0.2) | Caché de shaders + `plume_vulkan.cpp` | Solo tras reinicio |
| HDR (high precision FB) | **Standard/Off** (forzado por modo seguro) | `Application::setup` y `apply_mali_render_options` | Parcial (completo tras reinicio) |
| Descriptor indexing | **Según el driver** (Mali-G68 lo soporta; RT64 tiene camino sin él si falta) — revisado, NO forzado (ver §4) | `plume_vulkan.cpp` (solo se activa si el driver reporta las 5 features) | N/A |
| Distancia de dibujado | **Cercana** — NUEVO en v0.3 (era Completa, todo dibujado) | Opción → `recomp_get_draw_distance_mode` (0x8F00000C) → `lod_patches.c` | Sí |
| Filtrado de texturas | **Escalado de píxeles** (v0.2); **Cercano** en modo previa | `apply_mali_render_options` | Sí |
| Calidad de texturas | **Original** (sin filtrado de tres puntos) — NUEVO en v0.3 | `apply_mali_render_options` (`threePointFiltering`) | Sí |
| Copias de framebuffer | **Automático** (v0.2); **Desactivadas** en modo previa | `apply_mali_render_options` | Sí |
| Sprites 2D | **Original** (v0.2; forzado por modo seguro y por modo previa) | `apply_sprite_upscaling_config` | Sí |
| VSync | **Activado** (v0.2) | `apply_mali_render_options` | Sí |
| LOD por ramas F3DEX | Desactivado por la app (`f3dex.forceBranch = true`, sin cambio) | `rt64_render_context.cpp` al crear el contexto | No (inicio) |
| Escala LOD de texturas | Activado por la app (`textureLOD.scale = true`, sin cambio) | `rt64_render_context.cpp` al crear el contexto | No |
| Arrays de texturas | **1024** para Mali (vendor 0x13B5; RT64 usaba 8192, que en Mali dibujaba texturas en blanco) — ya existía en plume, sin cambio | `plume_vulkan.cpp` | No (inicio) |
| FPS | 60 manual (preset Equilibrado, sin cambio) | `SettingsActivity` | No |

Sin modo seguro (apagado a mano): resolución = la del menú o preset (Equilibrado → Auto + escala 2 = 480p), MSAA/HDR = los del menú, dual-source = lo que diga el driver, distancia = la de la opción (default Completa fuera de Android).

## 2. Sistema de previa / fallback automático (NUEVO en v0.3)

**Idea:** nada de pantalla negra silenciosa. Si el driver rechaza todos los dibujos, el juego cae solo a un render simple que sí dibuja, y lo deja escrito en `game.log`.

**Cómo decide** (`lib/rt64/src/render/rt64_mali_fallback.h`, `rt64_framebuffer_renderer.cpp`):
- Cada escena raster cuenta sus draws. Una escena con draws y **todos** saltados por pipeline inválida suma 1 al contador de escenas vacías seguidas; cualquier escena que dibuje algo lo pone a 0. Las escenas sin draws de triángulos (solo limpiezas) no cuentan.
- **Nivel 1 a las 90 escenas seguidas vacías** (~1 s de negro): `RT64::maliFallbackLevel()` pasa a 1. El wrapper (`RT64CompatContext::send_dl`, una vez por display list) lo ve y activa el render simple.
- **Nivel 2 a las 600 escenas seguidas vacías**: el render simple tampoco dibuja. Solo se registra en el log; no hay nada más que hacer en vivo.

**A qué cae (render simple = «Modo previa»):** resolución Original 240p (1x), filtrado Cercano, copias de framebuffer desactivadas, MSAA None, HDR Standard, sprites 2D Original, texturas Original (sin tres puntos). Es el mismo camino que activa la opción manual «Modo previa (render simple)».

**Qué registra en `game.log`** (todo va a `stderr` → `SSSVRecompiled/logs/game.log`):
- `RT64: MALI FALLBACK NIVEL 1: 90 escenas seguidas sin ningun dibujo (todos los draws saltados por pipeline invalida). Activando render simple (res 1x, sin MSAA/HDR, sin copias de framebuffer, filtrado cercano).`
- `[SSSV][MALI] fallback automatico ACTIVADO: el driver saltaba todos los dibujos; render simple (...). Se mantiene hasta reiniciar la app.`
- `RT64: MALI FALLBACK NIVEL 2: 600 escenas seguidas sin ningun dibujo DESPUES del render simple. El render simple tampoco dibuja: reinicia la app con «Modo seguro Mali» activado para reconstruir los shaders sin mezcla dual-source.`
- `[SSSV][MALI] fallback NIVEL 2: el render simple TAMPOCO dibuja nada. Cierra y vuelve a abrir la app con «Modo seguro Mali» activado para reconstruir los shaders sin mezcla dual-source, y pasa el game.log.`
- Además, cada cambio del render simple deja su línea (`safe mode: render resolution capped at Original (1x)`, `framebuffer copies DISABLED by option`, `three-point texture filtering off (original)`…), y las líneas v0.2 siguen ahí (`RT64: scene: N draw calls, M skipped…`, `RT64: raster shader failed for desc hash…`).

**Límites honestos del fallback:**
- El fallback se mantiene hasta reiniciar la app (a propósito: si el driver rechazaba todo, quitarlo solo haría que volviera a saltar). La salida manual es reiniciar con «Modo seguro Mali» activado.
- Lo único que el fallback **no** puede cambiar en vivo es la caché de shaders sin dual-source: eso exige reinicio con modo seguro (nivel 2).
- Si el juego no llega a mandar display lists, o si el VI presenta vacío (`RT64: VI present with empty color target`, v0.2), el fallback no se dispara: no hay escenas que contar o no hay contenido VI que presentar. En ese caso el log dirá cuál de los dos es, y esa es la pista para v0.4.

## 3. Opciones nuevas / conectadas

Todas en Ajustes → Gráficos, en español, con su descripción en pantalla. Ninguna duplica una opción existente; las de v0.2 siguen intactas.

| Opción nueva | Valores / default Android | Cómo se conecta de verdad |
|---|---|---|
| **Modo previa (render simple)** (`sssv_preview_mode`, bool) | Off / **apagado** | `main.cpp`: fuerza el mismo camino mínimo del fallback (§2) en vivo, sin reiniciar |
| **Distancia de dibujado** (`sssv_draw_distance`) | Cercana / Completa; **Cercana** en Android | `main.cpp` empuja el modo al juego por la función cargada `recomp_get_draw_distance_mode` (0x8F00000C, `patches/syms.ld` + `register_patches.cpp`); `patches/lod_patches.c` lo lee una vez por objeto clasificado y activa o no el LOD y el descarte de lejanía originales. En vivo, sin reiniciar. Default del host = Completa (1) para que un build sin la opción se comporte exactamente como antes |
| **Calidad de texturas** (`sssv_texture_quality`) | Original / Suave; **Original** en Android | `main.cpp`: `threePointFiltering` off/on en `userConfig` (se lee por frame en RT64). En vivo, sin reiniciar. No toca `textureLOD.scale` (la app lo pone en `true` al arrancar a propósito) |

**Conectadas (no nuevas, pero ahora cableadas al modo seguro / previa):**
- Resolución: el modo seguro la limita a 1x en el arranque (`set_application_user_config`, lee `SSSV_MALI_SAFE_MODE`, que `main.cpp` refresca en cada `update_config`) y en vivo (`apply_mali_render_options` con `updateUserConfig(true)` al cambiarla).
- «Modo seguro Mali»: su texto ahora dice que también limita la resolución a 240p.

**No tocado:** menú, controles táctiles, selector ROM por SAF, marca de agua «Cristhian Tey», presets de `SettingsActivity` (Equilibrado sigue escribiendo Auto + escala 2; el modo seguro lo limita a 1x por encima). Sin Turnip, sin drivers, sin root, sin Snapdragon, sin Adreno.

## 4. Qué se revisó y NO se cambió (con motivo)

- **Descriptor indexing:** plume solo lo activa si el driver reporta las 5 features (`descriptorBindingPartiallyBound`, `VariableDescriptorCount`, `runtimeDescriptorArray`, `SampledImageUpdateAfterBind`, `shaderSampledImageArrayNonUniformIndexing`); si falta alguna, RT64 usa su camino sin indexing. Mali-G68 lo soporta (Vulkan 1.2). Forzarlo a off cambiaría el camino de texturas sin evidencia de que sea el problema; el fallback + el log dirán si algún shader concreto falla.
- **HDR:** ya forzado a Standard por el modo seguro (v0.2).
- **Dual-source:** ya OFF con modo seguro (v0.2); el cambio en vivo es imposible (caché de shaders de inicio) — por eso existe el nivel 2.
- **Resolución 480p del preset Equilibrado:** se mantiene como elección manual; el default efectivo con modo seguro es 240p (§1).

## 5. Verificación en disco (sin teléfono)

- **Build incremental: `BUILD_EXIT=0`, 0 errores.** Logs: `work/logs/19_cmake_build_v03.log` (C++), `20_patches_make_v03.log` (MIPS), `21_patches_n64recomp_v03.log` (N64Recomp, function count 574 → 576), `22_cmake_build_v03.log` (rebuild final). Solo el warning preexistente de `sse2neon.h`; ningún warning nuevo en los archivos tocados.
- **Parches:** `patches.elf` regenerado (símbolo `recomp_get_draw_distance_mode = 0x8F00000C` verificado con `mips64-elf-nm`); `RecompiledPatches/patches.c` regenerado con la llamada (`lod_disabled_runtime_00006C74` → `LOOKUP_FUNC(0x8F00000C)`); `patches_bin.c` regenerado con `file_to_c` (4 args).
- **`.so` rebuilt** (`work/build/host-android/libSssvRecomp.so`): cadenas verificadas — `Modo previa (render simple)`, `Distancia de dibujado`, `Calidad de texturas`, `MALI FALLBACK NIVEL 1/2`, `fallback automatico ACTIVADO`, `render resolution capped at Original`, `three-point texture filtering`; símbolos `sssv::get_draw_distance()`, `get_draw_distance_mode()`, `RT64::g_maliFallbackLevel`.
- **Parche v0.3:** `work/rt64_sssv_mali_v03.patch` (12 archivos, 714 líneas), `patch -p1 --dry-run` OK sobre `work/tmp/baseline_v02/` (snapshots v0.2 de cada archivo tocado).
- **Toolchain restaurada para el build:** el `.deb` MIPS seguía en `work/tmp/gcc-toolchain-mips64-x86_64.deb` y se reinstaló (`/opt/libdragon/bin/mips64-elf-gcc` 16.2.0, la VM lo había perdido); el binario N64Recomp seguía en `work/host-tools/N64RecompSource/cmake-build/N64Recomp` y se copió a `upstream/N64Recomp`, donde el build lo espera.
- **Ojo para el coordinador:** `cmake --build` por sí solo **no** regenera los parches cuando cambia `patches/*.c` (los `.c` no están en DEPENDS del custom command). Los pasos manuales son: `make -f patches/Makefile` con `CC/LD` de `/opt/libdragon/bin` → `./N64Recomp ../work/build/patches.recomp.toml` → `cmake -DINPUT_FILE=... -P patches/fix_generated_patch_calls.cmake` → `file_to_c patches.bin sssv_patches_bin patches_bin.c patches_bin.h` → `cmake --build`. Sin esos pasos, el APK saldría con los parches viejos (sin distancia de dibujado en vivo).

## 6. Qué probar en el teléfono (v0.3, cuando el coordinador empaquete el APK)

1. Instalar encima de v0.2 (misma firma/paquete) con el ROM USA 1.0 ya seleccionado. Entrar al juego con A o «Start Game».
2. **¿Se ve el juego?** Si sí, pasar `game.log` y buscar las líneas de §2: si aparece `MALI FALLBACK NIVEL 1`, el driver estaba rechazando todos los draws y el render simple lo salvó.
3. Ajustes → Gráficos: probar **Modo previa** on/off (el cambio se nota al instante: 240p, sin copias FB); **Distancia de dibujado** Cercana ↔ Completa (con Cercana, objetos lejanos aparecen al acercarse; con Completa, todo dibujado); **Calidad de texturas** Original ↔ Suave.
4. Si sigue en negro: pasar `game.log` — mirar `RT64: scene: N draw calls, M skipped`, `RT64: raster shader failed for desc hash…`, `RT64: VI present with empty color target` y si hay `MALI FALLBACK NIVEL 2`.
5. No reinstalar v0.2 encima para «volver»: el fallback se desactiva reiniciando la app con «Modo seguro Mali» apagado y «Modo previa» apagado.

## 7. Honestidad

**No se afirma render al 100%.** Todo lo de arriba compila, enlaza y está verificado en disco (cadenas, símbolos, llamada 0x8F00000C generada), y el fallback ataca el síntoma medido en v0.2 (draws saltados por pipeline inválida), pero solo la prueba en el Edge 40 Neo —con su `game.log`— puede confirmar que el juego se dibuja completo. Si sigue en negro, el log dirá exactamente en qué punto se queda (escenas vacías, VI vacío o shaders fallidos) y la v0.4 irá directa a ese punto.

## 8. Archivos

- Informe: `~/workspace/sssv-recompilado-apk/COMPATIBILIDAD_MALI_v0.3.md` (este archivo)
- Parche: `~/workspace/sssv-recompilado-apk/work/rt64_sssv_mali_v03.patch`
- Baselines v0.2: `~/workspace/sssv-recompilado-apk/work/tmp/baseline_v02/`
- `.so` compilado (sin empaquetar): `~/workspace/sssv-recompilado-apk/work/build/host-android/libSssvRecomp.so`
- Logs de build: `~/workspace/sssv-recompilado-apk/work/logs/19_cmake_build_v03.log`, `20_patches_make_v03.log`, `21_patches_n64recomp_v03.log`, `21b_fix_patch_calls_v03.log`, `21c_patches_bin_v03.log`, `22_cmake_build_v03.log`
- Archivos tocados (12): `src/game/config.cpp`, `include/sssv_config.h`, `src/main/main.cpp`, `src/game/recomp_api.cpp`, `src/main/register_patches.cpp`, `patches/syms.ld`, `patches/sssv_patch_symbols.h`, `patches/lod_patches.c`, `patches/sssv_patch_types.h`, `lib/rt64/src/render/rt64_framebuffer_renderer.cpp`, `lib/rt64/src/render/rt64_mali_fallback.h` (nuevo), `lib/RecompFrontend/recompui/src/renderer/rt64_render_context.cpp`
