# SSSV arm64 — Space Station Silicon Valley: Recompiled for Android

> **Proyecto de código abierto, sin assets ni ROM del juego.**
> **Versión v1.9 (build 56) — pre-release.**
> **Creado por [@cristhiantey](https://github.com/cristhiantey) con la ayuda de la inteligencia artificial.**
> **La ingeniería inversa / descompilación la hizo @cristhiantey con la ayuda de la inteligencia artificial.**
>
> ⚠️ **Ni este repositorio ni el APK llevan ROM ni assets del juego.** Al arrancar, la app pide seleccionar tu copia legítima del ROM y lo valida. Sin ese ROM, el juego no arranca.
>
> ❌ **Europa (EU) ya no funciona: compatibilidad removida. Solo USA.**

Port no oficial para Android arm64 de **SSSV Recompiled**, con app propia e independiente: launcher, ajustes, controles táctiles con iconos SVG originales y marca de agua «Cristhian Tey».

## ⬇️ Descarga

**[Release v1.9-build56 — SSSV 1.9 (pre-release)](https://github.com/cristhiantey/SSSV-arm64/releases/tag/v1.9-build56)**

Ahí está `SSSV.apk` y las notas completas con capturas de la interfaz renovada.

---

## 🎮 Qué cambió en v1.9

| Área | v1.3 | v1.9 |
|---|---|---|
| Interfaz | Interfaz anterior | **Interfaz renovada** |
| Motores gráficos | Ruta anterior con RT64 | **Dos motores: OpenGL y Vulkan** |
| RT64 | Motor pesado presente | **RT64 eliminado: ya no existe en la app** |
| Driver | Sin driver | **PanVK / PanVK-Tey en Mali** |
| Optimización y estabilidad | Base v1.3 | Mejoradas |
| Región | USA + Europa | **Solo USA: EU ya no funciona, compatibilidad removida** |
| ROM / assets del juego | No incluidos | Siguen sin incluirse |

### ❌ RT64 eliminado

RT64 era el motor pesado de la ruta anterior y **ya no existe** en v1.9. Se eliminó para dejar una ruta gráfica más directa y ligera.

### 🎨 Dos motores: OpenGL y Vulkan

| Motor | Uso recomendado | Estado |
|---|---|---|
| OpenGL | Compatibilidad y dispositivos donde Vulkan no rinda bien | ✅ Disponible |
| Vulkan | Dispositivos compatibles que aprovechen mejor Vulkan | ✅ Disponible |
| RT64 | Ya no forma parte de la app | ❌ Eliminado |

El cambio mayor de v1.9 son estos **dos motores OpenGL / Vulkan** junto con la eliminación de RT64.

### ✨ Interfaz renovada

Nueva interfaz respecto a v1.3, con capturas en las [notas de la release v1.9-build56](https://github.com/cristhiantey/SSSV-arm64/releases/tag/v1.9-build56).

<img width="2048" height="921" alt="Interfaz renovada de SSSV 1.9" src="https://github.com/user-attachments/assets/e68a224c-574d-4182-96e0-660a9d99384d" />
<img width="2048" height="921" alt="Ajustes de SSSV 1.9: 2 motores OpenGL / Vulkan" src="https://github.com/user-attachments/assets/d22e27ee-16b0-4368-8f88-553028d2f66b" />

### 🧩 Drivers — honesto

| Caso | Driver | Qué cambia realmente |
|---|---|---|
| v1.3 | Sin driver | No había driver propio |
| v1.9 en Mali | PanVK / PanVK-Tey | Mejora un poco, no mucho |
| v1.9 en Snapdragon | Otro camino | PanVK es la vía Mali; Snapdragon no va por ese camino |

Siendo honesto: el driver **no** es el cambio mayor de v1.9. En Mali, PanVK / PanVK-Tey ayuda y mejora un poco, pero no hay que esperar un salto grande solo por el driver.

---

## 📱 Requisitos

• Android 10 o superior
• arm64-v8a
• OpenGL o Vulkan, según el motor que elijas
• Sin root

## 💿 ROM aceptada (copia legítima del usuario, no incluida)

| Versión | Idiomas | Frecuencia | Estado |
|---|---|---|---|
| 🇺🇸 USA 1.0 | Inglés | NTSC · 60 FPS | ✅ Compatible |
| 🇪🇺 Europa (EU) | — | PAL | ❌ Ya no funciona: compatibilidad removida |

> ❌ **EU ya no funciona.** La compatibilidad con Europa fue removida: usa solo la versión USA.

## ⚠️ Sin ROM ni assets

• Este repositorio **no incluye ROM** ni **assets del juego**.
• El APK **no incluye ROM** ni **assets del juego**.
• Debes usar tu copia legítima del ROM USA; la app lo valida al arrancar.

## 🖼️ Capturas

![Gameplay USA — Eve en el bosque](docs/capturas/gameplay_usa_01.png)
![Gameplay USA — Eve en el bosque](docs/capturas/gameplay_usa_02.png)
![Gameplay USA — captura del usuario](docs/capturas/gameplay_usuario_01.png)

## 🧑‍💻 Proyecto de código abierto

Este es un **proyecto de código abierto, sin assets ni ROM del juego**.

Este repositorio contiene solo el código propio del port: la app Android (`android-port/`: Java, JNI/host, recursos, iconos SVG), los scripts de compilación (`work/`) y los informes de cada versión. No contiene assets ni ROM del juego.

Proyectos originales de la comunidad:

• SSSV Recompiled (PC): https://github.com/Cellenseres/SSSV_Recomp
• N64Recomp: https://github.com/N64Recomp/N64Recomp

## 📌 Estado

| Campo | Valor |
|---|---|
| Tipo de proyecto | Código abierto, sin assets ni ROM del juego |
| Versión actual | SSSV 1.9 (build 56) |
| Tipo | Pre-release |
| Compatibilidad | Solo USA; EU ya no funciona, compatibilidad removida |
| Motores | OpenGL y Vulkan |
| RT64 | Eliminado |
| Driver en Mali | PanVK / PanVK-Tey |
| ROM incluido | No |
| Assets del juego incluidos | No |
| Release | https://github.com/cristhiantey/SSSV-arm64/releases/tag/v1.9-build56 |
