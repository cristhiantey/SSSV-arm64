# Orientación v0.3 — El juego siempre en horizontal

Fecha: 2026-12-05. Alcance: solo orientación. No se tocó menú, controles
táctiles, selector ROM por SAF, marca de agua «Cristhian Tey» ni render.
Sin Turnip, sin root, sin Snapdragon.

## Reporte del usuario

2026-12-05 00:28: al entrar e iniciar el juego la app se pone VERTICAL;
debe quedar HORIZONTAL automáticamente siempre.

## Causa raíz

**No era el manifiesto.** Las tres actividades ya declaraban
`android:screenOrientation="sensorLandscape"` en
`android-port/app/src/main/AndroidManifest.xml:28,38,44`. El manifiesto
estaba bien y no se cambió.

El culpable es **SDL2, que reescribe la orientación en tiempo de
ejecución y anula el manifiesto**. Cadena completa, verificada en el
código que se empaqueta en v0.2 (SDL 2.32.10, mismo código en
`upstream/tools/SDL2/` y en el checkout del donante que usa el script de
empaquetado):

1. `upstream/src/main/main.cpp:150` — la ventana se crea con
   `SDL_WINDOW_RESIZABLE`, 1280×720, y **nadie fija
   `SDL_HINT_ORIENTATIONS`** (grep: ningún `SDL_SetHint` de ese hint en
   todo el juego).
2. `upstream/tools/SDL2/src/video/android/SDL_androidwindow.c:52`
   (`Android_CreateWindow`) y `:170` (`Android_SetWindowResizable`) llaman
   a `Android_JNI_SetOrientation(w, h, resizable,
   SDL_GetHint(SDL_HINT_ORIENTATIONS))` con hint vacío.
3. `upstream/tools/SDL2/android-project/app/src/main/java/org/libsdl/app/SDLActivity.java:969-1029`
   (`setOrientationBis`): sin hint y con ventana redimensionable pide
   `req = ActivityInfo.SCREEN_ORIENTATION_FULL_USER` y ejecuta
   `setRequestedOrientation(req)`.
4. `FULL_USER` = seguir el sensor y el bloqueo de rotación del usuario.
   Con el teléfono derecho (vertical) y la rotación automática activa,
   la actividad gira a vertical justo al crear la ventana, es decir, al
   entrar e iniciar el juego. Una petición `setRequestedOrientation()` en
   tiempo de ejecución tiene prioridad sobre el `screenOrientation` del
   manifiesto, por eso el manifiesto no lo impedía.

Descartado: el launcher RmlUi no toca la orientación (grep sin
resultados en `upstream/lib/RecompFrontend/recompui/src/`); corre dentro
de la misma ventana SDL, así que hereda el mismo arreglo. Tampoco hay
ningún otro `setRequestedOrientation` en el proyecto: el único punto de
decisión era SDL.

## Cambios hechos (3 capas, defensa en profundidad)

Todas fijan `SENSOR_LANDSCAPE`: horizontal normal o girado 180°, nunca
vertical, sin depender de cómo se sostenga el teléfono ni de la rotación
automática. Si algún día se quiere horizontal fijo sin giro de 180°,
cambiar `SENSOR_LANDSCAPE` por `SCREEN_ORIENTATION_LANDSCAPE` en los tres
sitios (documentado en el código).

### 1. SDL — hint nativo (primera defensa)

`android-port/host/src/sssv_android_frontend.cpp:125-142`,
`sssv_android_on_gfx_created()`:

```cpp
SDL_SetHint(SDL_HINT_ORIENTATIONS, "LandscapeLeft LandscapeRight");
```

Archivo propio del port Android (no upstream). Se fija aquí porque
`recomp.cpp:824` llama a `create_gfx()` antes que a `create_window()`
(`:829`), y SDL lee el hint al crear la ventana. Con este hint,
`setOrientationBis` pide `SENSOR_LANDSCAPE` en vez de `FULL_USER`.

### 2. GameActivity — anulación de SDL (segunda defensa)

`android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/GameActivity.java`:

- `:56`, en `onCreate()` tras `super.onCreate()`:
  `setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)`
  (cubre el rato entre que arranca la actividad y SDL crea la ventana).
- `:259-261`, anulación de `setOrientationBis(int w, int h, boolean
  resizable, String hint)`: SDLActivity lo documenta como sobreescribible
  («This can be overridden») y lo invoca sobre `mSingleton`, que es esta
  actividad, así que la anulación intercepta **todas** sus peticiones
  (creación de ventana y cambios de tamaño) y fuerza siempre
  `SENSOR_LANDSCAPE`, ignore lo que SDL pida.

### 3. MainActivity — menú (tercera capa)

`android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/MainActivity.java:80`,
en `onCreate()`: la misma petición `SENSOR_LANDSCAPE`. Aquí no hay SDL,
así que el manifiesto ya bastaba; la petición en tiempo de ejecución lo
hace explícito y resistente a cambios del manifiesto.

Sin cambios: `AndroidManifest.xml` (ya correcto),
`SettingsActivity.java` (manifiesto `sensorLandscape`, sin SDL; queda
cubierta por el manifiesto), menú, controles, ROM, marca de agua, render.

## Verificación en disco (hecha)

- Grep de todas las decisiones de orientación del proyecto
  (`screenOrientation`, `setRequestedOrientation`, `setOrientationBis`,
  `SDL_HINT_ORIENTATIONS`): solo existen los tres puntos de arriba y el
  manifiesto; no queda ningún otro sitio que pueda girar la app.
- **Java: compila.** Pasos 1–3 del script de empaquetado
  (`build/package_apk_sssv_v02.sh`: aapt2 compile/link + javac, 20
  fuentes: app + SDL2 Java del checkout del donante + R.java generada)
  ejecutados en un directorio temporal (`work/tmp/orient-check`, ya
  limpiado): `JAVAC_OK`, `GameActivity.class` y `MainActivity.class`
  generadas. La anulación con `@Override` compila, así que la firma
  coincide con la de SDLActivity.
- **Nativo: sintaxis OK.** `sssv_android_frontend.cpp` compilado con
  `-fsyntax-only` con el clang++ NDK r28c (el mismo del build real),
  `-std=c++20 -DANDROID -DSSSV_RT64 -DHLSL_CPU` y los mismos include dirs
  del target `SssvRecomp` en `host/CMakeLists.txt`:
  `NATIVE_SYNTAX_OK`. Es comprobación de sintaxis, no enlace completo:
  el `.so` enlazado lo produce el build CMake del agente de build.
- **No se empaquetó el APK final** (eso lo hace otro agente con
  `build/package_apk_sssv_v02.sh`, actualizando versionCode/versionName a
  v0.3 en ese momento; este informe no cambia versiones).

## Cómo verificarlo en el teléfono (v0.3 instalada)

1. Teléfono **derecho (vertical)** y rotación automática **activada**:
   abrir la app. El menú debe aparecer ya en horizontal (si el teléfono
   estaba derecho, la app gira sola a horizontal al abrirse).
2. Tocar Jugar: el menú del juego y la partida deben seguir en
   horizontal, sin pasar por vertical en ningún momento.
3. Girar el teléfono 180° en horizontal: la pantalla puede voltearse
   (sensorLandscape lo permite); nunca debe ponerse vertical.
4. Con rotación automática **desactivada** y el teléfono derecho: igual,
   siempre horizontal.
5. Salir al menú con Back / pausa y volver a entrar: sigue horizontal.

**Honesto:** sin el teléfono no se puede verificar el comportamiento real
en el Edge 40 Neo — solo la lógica (código SDL 2.32.10 leído, orden
`create_gfx` → `create_window` confirmado en `recomp.cpp`) y la
compilación. Si tras instalar v0.3 siguiera girando a vertical, el
siguiente sospechoso sería el fabricante (Motorola) ignorando la
petición, y habría que probarlo con `SCREEN_ORIENTATION_LANDSCAPE` fijo
en los tres sitios.
