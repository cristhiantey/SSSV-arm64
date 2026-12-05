# SSSV arm64 — UI 1.0-beta (agente UI morada + SVG + logo)

Versión: **1.0-beta**, versionCode **10** (salto limpio desde v0.4 code 4).
APK final: `SSSV-arm64-1.0-beta.apk` en `~/workspace/your_files/`.
Paquete: `com.cristhiantey.sssvrecompiled` (SIN cambiar: instala encima de v0.4).
Label del launcher: **SSSV arm64**. Subtítulo completo
«Space Station Silicon Valley: Recompiled» en la pantalla de inicio y README.
GitHub (lo sube el usuario, cristhiantey): tag/carpeta `SSSV-arm64`, release `v1.0-beta`.
No se tocó RT64, EU, ni la lógica de FPS/carga. No se empaquetó APK aquí.

## Paleta morada (sin naranja en la UI)

| Uso | Color |
|---|---|
| Fondo profundo / fondo | `#150826` / `#1E0B33` |
| Morado principal | `#8B5CF6` |
| Morado oscuro / claro | `#6D28D9` / `#A78BFA` |
| Lavanda (texto secundario) | `#C4B5FD` |
| Acento fucsia (brillo al pulsar) | `#E879F9` |
| Tarjeta / borde | `#2A1650` / `#7C3AED` |
| Amarillo | SOLO en la cabeza de Eve del logo (homenaje al anterior) |

Definida en `app/src/main/res/values/colors.xml` (`sssv_*` + `ic_launcher_background #1B0B33`).

## 1. Botones táctiles — `TouchControlsView.java`

- Iconos **originales** (cohete, planeta con anillo, cometa en zigzag, alas
  orbitales L/R, chevrones de nave C, play en anillo START, barras de
  acoplamiento ☰, planeta con órbitas en el stick). Nada de Nintendo ni del donante.
- Tres copias de cada icono, mismo trazado:
  - Fuente SVG: `android-port/svg-sources/ic_sssv_*.svg` (13 archivos).
  - VectorDrawable Android: `res/drawable/ic_sssv_*.xml` (13 archivos).
  - Trazado Canvas en `drawIcon()` (lo que realmente se dibuja en el juego).
- Animación al pulsar: el botón crece ~10% y se enciende un halo fucsia;
  al soltar vuelve (~90 ms, `pressAnim` por botón, `postInvalidateOnAnimation`).
  El stick crece 5% y su planeta se ilumina al moverse.
- Se conserva la **letra pequeña** (A, B, Z, L, R, START) debajo del icono,
  para que el jugador sepa qué botón le pide el juego.
- Editor de layout ✎ y botón de copias 💾 ahora son iconos dibujados
  (lápiz / disquete), no emoji.
- Conservado: multitouch por pointerId, deadzone del stick **5%**
  (ahora aplicada de verdad en `moveStick()`), editor de layout y
  guardado en `SSSVRecompiled/touch_layout.json`.
- Marca de agua «Cristhian Tey» intacta: solo cuando los controles están
  ocultos (menús), abajo centrada, 12sp, ~35% — nunca sobre HUD ni gameplay.
  Además, pie «Cristhian Tey» en Ajustes y en la pantalla de inicio.

## 2. Logo nuevo — basado en el anterior, rediseñado

- Idea heredada: la cabeza amarilla de Eve con gafas moradas; rediseño propio:
  cabeza geométrica simplificada, gafas con párpados rosas, antenas negras,
  anillo orbital inclinado (la estación), estrellas, texto **«SSSV» + «arm64»**.
- Máster vectorial: `svg-sources/sssv_logo_1_0_beta.svg`.
- Generador (re-ejecutable): `svg-sources/generate_logo_1_0_beta.py`
  (Pillow, supersample 4x). Regenera todos los PNG; no usa arte de internet.
- Salidas: `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png`
  (48/72/96/144/192, fondo morado) e `ic_launcher_foreground.png`
  (108/162/216/324/432, transparente, emblema dentro de la zona segura 66dp),
  `drawable-nodpi/logo.png` (900, transparente, lockup «SSSV arm64» entero
  debajo de la cabeza), y `mipmap-anydpi-v26/ic_launcher.xml` (adaptativo, sin cambios).
- Verificado a ojo: cabeza amarilla uniforme, anillo visible, «SSSV» y «arm64»
  legibles y sin solaparse ni cortarse.

## 3. Ajustes morados — `SettingsActivity.java`

- Misma lógica y **todas** las opciones de antes (presets Fluido/Equilibrado/
  Calidad, FPS vía `FrameRates`, pantalla ancha, volumen, visibilidad/
  transparencia/vibración táctil, giroscopio, rumble, inversión de cámara).
  Solo cambió el estilo; no se duplicó lógica de FPS.
- Morado en tarjetas, encabezados (`#A78BFA`), switches y sliders
  (`#8B5CF6` / `#A78BFA`); textos secundarios `#C4B5FD`; fondo degradado morado.
- Animaciones: tarjetas entran con fade + subida escalonada (70 ms entre
  tarjetas); botón elegido hace un rebote (escala 0.94 → 1); barra superior
  con fade-in. Los Switch conservan su deslizamiento nativo.
- Pie con marca de agua: «Cristhian Tey · SSSV arm64 · 1.0-beta».

## 4. Otros archivos tocados

- `res/drawable/{bg_launcher,btn_primary,btn_secondary,panel}.xml`: morados.
- `res/layout/activity_main.xml`: título «SSSV arm64» + subtítulo completo,
  pie «Cristhian Tey», colores morados (informe `#A78BFA`).
- `AndroidManifest.xml`: `android:label="SSSV arm64"` (paquete intacto).
- `app/build.gradle.kts` (referencia): versionCode 10, versionName `1.0-beta`,
  salida `SSSV-arm64-${versionName}.apk`.

## Verificación hecha (sin empaquetar APK)

- `javac` 17 contra `android-36/android.jar` + fuentes SDL + stub de `R`:
  **compila sin errores** (solo notas de API deprecada preexistentes).
- `aapt2 compile --dir app/src/main/res`: **OK** (32 recursos, incluidos los
  13 VectorDrawable nuevos y todos los PNG del logo).
- Todos los XML parsean bien (21 archivos).
- Logo revisado visualmente (icono 192 y logo 900).

## Pendiente para el coordinador

- `build/package_apk_sssv_v04.sh` todavía apunta a
  `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.4.apk`.
  Crear la variante 1.0-beta con `OUT=~/workspace/your_files/SSSV-arm64-1.0-beta.apk`,
  versionCode 10 / versionName `1.0-beta`. No subir nada a GitHub: lo sube el usuario.

## Qué verificar en el teléfono

1. Icono del launcher: cabeza amarilla con anillo morado, «SSSV» y «arm64»;
   nombre visible «SSSV arm64»; instala encima de v0.4 sin borrar guardados.
2. Pantalla de inicio: logo grande «SSSV arm64» + pie «Cristhian Tey».
3. En el juego: botones con iconos (cohete A, planeta B, cometa Z, alas L/R,
   chevrones C, play START, barras ☰, stick con planeta); al pulsar, crecen y
   brillan en fucsia; al soltar, vuelven. Letra pequeña visible en cada botón.
4. Stick: empujones mínimos (<5%) no mueven a Eve; empuje normal sí.
5. Editor ✎: mover y cambiar tamaño sigue funcionando; se guarda en
   `touch_layout.json`; Restablecer/Listo funcionan.
6. Ajustes: todo morado, tarjetas que entran animadas, rebote al elegir
   preset/FPS; cambiar un ajuste lo guarda (gráficos, sonido, táctil, opacidad).
7. Marca de agua «Cristhian Tey» visible en menús/inicio/Ajustes y
   **ausente** durante el gameplay (sin tapar HUD).
