# SSSV arm64 — Iconos táctiles 1.0 FINAL (v2)

Rediseño de los 13 iconos táctiles + stick, porque en la 1.0-beta se veían
pequeños y con poco contraste en el teléfono. El usuario probó la beta y dijo
que la app está perfectamente bien salvo los iconos: esta es la corrección.

## Qué cambió (regla general)

- **Icono más grande dentro del botón**: redondo 1.05r → **1.32r**; ancho
  0.85r → **1.02r**; lápiz/disquete 0.62 → **0.78** de la altura del botón.
- **Formas más simples y grandes**: cada glifo llena ~85-90% de su caja 24×24
  (antes ~60-70%); se quitaron detalles que a tamaño real eran ruido
  (estrellita del cohete, puntito del rayo, segunda línea lavanda de L/R,
  anillo punteado de START, órbita punteada del stick).
- **Contraste**: cada forma principal lleva **outline oscuro grueso #1E0B33
  (1.6 en caja de 24)** debajo de su relleno blanco/vivo; los trazos de acento
  (anillo de B, estelas, franjas C) llevan sub-trazo oscuro más ancho debajo
  del color fucsia.
- **Stick**: anillo exterior 2→3dp, órbita 2→2.6dp y **sólida** (antes punteada),
  pomo 0.45r→**0.52r** con outline oscuro, núcleo 0.14r→0.17r, marcas N/E/S/O
  3.5dp y **dentro del anillo** (0.84r–0.99r; en la beta lo cruzaban y se salían
  del botón).

## Icono por icono (por qué se ve mejor)

| Icono | Cambio v2 | Antes (beta) |
|---|---|---|
| **A — cohete** | Cuerpo, aletas y llama más grandes; ventana r 2.5 violeta oscuro; outline en todo; sin estrellita | Cohete pequeño (~30% del botón), estrellita que era ruido |
| **B — planeta** | Planeta r 7.2, cráteres más grandes, anillo grueso 2.8 en **dos arcos**: el superior pasa POR DETRÁS del planeta y el inferior POR DELANTE (Saturno real) | Planeta pequeño, anillo fino 1.6 que apenas se veía |
| **Z — rayo** | Rayo más grueso y grande, banda fucsia superior ancha dentro del rayo; sin puntito suelto | Rayo pequeño que se leía como un triángulo raro; la banda parecía un bloque aparte |
| **L / R — swoosh** | **Rediseño total**: un solo trazo grueso en forma de ala/cometa (blanco 4.6 con outline 7) + estela fucsia paralela. Elegido entre 4 variantes renderizadas (ver abajo) | Ala plana fina + dos líneas finas: se veía como una «hoja» pequeña y una sonrisa separada |
| **C ↑ ↓ ← →** | Flecha mucho más grande (punta en 2.5, base en 21.5), outline oscuro, franja fucsia de la estela más gruesa (2.6) | Flecha pequeña (~35% del botón), franja casi invisible |
| **START — play** | Anillo **sólido** y grueso (blanco 2.6 con sub-trazo oscuro 4.2), triángulo más grande | Anillo punteado fino que se perdía; play pequeño |
| **Menú ☰** | Barras más gruesas (3.4 de alto, antes 2.6) y anchas, con outline | Barras finas y pequeñas |
| **✎ lápiz** | Más grueso (ocupa de 2.8 a 21.2), banda violeta más ancha, outline | Lápiz fino y pequeño |
| **💾 disquete** | Cuerpo más grande (2.5–21.5), outline, línea blanca en la etiqueta (el Canvas de la beta la omitía) | Disquete pequeño |
| **Stick** | Ver regla general arriba | Pomo pequeño, órbita punteada fina, marcas que se salían del borde |

## La letra: decisión por botón

**SE CONSERVA en todos los botones que la tenían** (A, B, Z, L, R, START y la
A grande del menú), pero **más grande y legible**: 0.28r → **0.34r**, blanca
casi opaca (0xF2) y con **sombra oscura** (2dp, 50% negro) para que se lea
sobre el fondo morado. En botones anchos (L/R/START) la letra va centrada en
+0.55r (antes +0.62r: en el render se vio que rozaba el borde inferior de la
píldora); en redondos sigue en +0.62r.

Motivo: el juego pide «pulsa A / B / Z / L / R / START» y solo la letra
identifica el botón sin ambigüedad; el icono es el tema visual, la letra es
el identificador. Quitarla haría el botón más bonito pero menos usable
a mitad de partida.

**Sin letra (sin cambio)**: C ↑ ↓ ← → (la dirección de la flecha ES la
etiqueta), menú ☰ y stick (no la tenían).

## Tres copias actualizadas (sin divergencias)

1. **SVG fuente (v2)**: `android-port/svg-sources/v2/ic_sssv_*_v2.svg` (14
   archivos). Las beta quedan intactas en `svg-sources/ic_sssv_*.svg`.
2. **VectorDrawable**: `app/src/main/res/drawable/ic_sssv_*.xml` (14 archivos).
   Las beta están copiadas en `android-port/drawable-1.0-beta/`.
3. **Trazado Canvas**: `drawIcon()` + `drawStick()` + `drawPencilIcon()` +
   `drawFloppyIcon()` en
   `app/src/main/java/com/cristhiantey/sssvrecompiled/TouchControlsView.java`
   (también `drawControl()` y `drawMenuAButton()` para tamaño de icono/letra).
   Coordenadas Canvas = coordenadas SVG − 12; verificado por revisión.

No se tocó nada más: multitouch por pointerId, deadzone 5%, editor de layout
✎, animación al pulsar (~10% + halo fucsia ~90 ms), texturas, FPS, EU ni
arranque. No se empaquetó el APK (lo hace el coordinador).

## Verificación visual (hecha, no afirmada)

Herramienta: `android-port/icon-check/render_buttons.py` (cairosvg + Pillow).
Renderiza cada botón **a su tamaño real en píxeles a densidad 2.625x**
(Edge 40 Neo): A 44dp→231 px de diámetro, B/Z 30dp→157 px, C 21dp→110 px,
L/R píldora 24dp, START 22dp, menú 18dp, stick 64dp→336 px, ✎/💾 34dp.
El stick se dibuja con los mismos parámetros que `drawStick()` (es Canvas,
no SVG, igual que en la app).

- **Beta (antes)**: `icon-check/beta_sheet.png` — se ven los problemas:
  iconos pequeños dentro del botón, B/Z/L/R casi ilegibles, «START» rozando
  el borde inferior de la píldora, marcas del stick fuera del anillo.
- **v2 (después)**: `icon-check/v2_sheet.png` (1:1, tamaño real) y
  `icon-check/v2_sheet_x3.png` (ampliada x3 para mirar el detalle). Todos los
  botones se leen a tamaño real: cohete, Saturno, rayo, swoosh, flechas,
  play+START, barras, lápiz, disquete y stick con pomo grande.
- **Iteración L/R**: la primera v2 (ala plana) seguía viéndose como dos
  elementos sueltos; se probaron 4 variantes a tamaño real
  (`icon-check/l_variants_x3.png`): v2 ala, v3a swoosh+estela, v3b
  swoosh+punto, v3c ala con raíz. **Ganó v3a (swoosh+estela)** y es la que
  quedó en L/R (espejo). Los SVG de las variantes descartadas quedan en
  `icon-check/variants/`.

## Verificación de compilación

- `aapt2 compile --dir app/src/main/res`: **OK** (los 14 VectorDrawable nuevos
  compilan; `aapt2 link` genera R.java sin errores).
- `javac` 17 contra `android-36/android.jar` + fuentes SDL + R generado:
  **OK** (solo notas de API deprecada preexistentes, como en la beta).
- Los 14 XML parsean bien.
- Comparación automática SVG ↔ VectorDrawable (canonicalización de paths con
  H/V/relativos expandidos y círculos/rects convertidos): **0 diferencias**
  en las 14 parejas.
- Coordenadas Canvas revisadas una a una contra el SVG (SVG − 12); el
  `addArc` del anillo de B se comprobó: arco trasero = mitad superior
  (180°, +180), delantero = mitad inferior (180°, −180).

## Qué pedir al usuario (captura)

Cuando pruebe la 1.0 FINAL en el teléfono, que pase **una captura de los
botones durante el juego** (o diga si alguno sigue sin verse bien),
indicando cuál. Sospechosos a vigilar, aunque en el render se ven bien:

1. **L / R**: el swoosh es el icono más cambiado; si no se lee como «ala»,
   la alternativa guardada es v3b (swoosh + punto fucsia).
2. **B (planeta)**: comprobar que el anillo se ve entero y no se confunde
   con el fondo del juego.
3. **Z (rayo)**: comprobar que la banda fucsia superior no se lee como un
   elemento separado del rayo.
4. **START**: comprobar que «START» no se corta en el borde de la píldora.
