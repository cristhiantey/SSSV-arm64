// sssv_android_frontend.h — Android glue for SSSV: Recompiled (Mali v0.1).
//
// Only used on Android: upstream src/main/main.cpp and src/game/config.cpp
// include this file under `#ifdef __ANDROID__` and call these functions.
// None of it is game code — it only wires the Android app around the upstream
// entry points, following the donor fork's proven pattern (codepdbh
// CBFD-Recompiled-Android-Evolved, Android 0.2.16).
//
// Deliberate deviations from ADAPTACION_ANDROID.md §6.2, found while wiring:
//  - §6.2(a) said `#define main sssv_main`. That is WRONG for the RT64 build:
//    GameActivity extends SDLActivity, and SDLActivity starts the game by
//    calling SDL_main(). So main() is renamed to SDL_main via <SDL_main.h>
//    (exactly like the donor's host/src/main.cpp does under __ANDROID__),
//    and sssv_main does not exist. android_main.cpp's NativeBridge_run JNI
//    entry is only for the headless build (guarded by !SSSV_RT64 there).
//  - Upstream main() ignores argc/argv, so the --data / --rom / --start
//    arguments GameActivity passes (SDLActivity.getArguments()) would be
//    lost. This file parses them before anything uses paths:
//    --data sets HOME and the working directory to the game folder
//    (portable.txt + assets/ + recompcontrollerdb.txt resolve there, and
//    RT64 keeps its settings under $HOME/.rt64), and --rom is validated
//    and stored with recomp::select_rom before recomp::start().

#pragma once

#include <cstdint>
#include <string>

namespace recomp {
namespace config {
class Config;
}
}

void sssv_android_redirect_output(); // android_main.cpp

// Parse GameActivity's arguments (--data <folder> [--rom <rom.z64>] [--start]).
// Call first thing in main(), before any path is used.
void sssv_android_setup_data_dir(int argc, char** argv);

// Validate and store the --rom file with recomp::select_rom (hash-checked,
// written as <game_id>.z64 in the config path). Call after
// recomp::register_config_path() and recomp::register_game(), before
// recomp::start(). Returns false if a required ROM is missing or invalid.
// 1.1: prueba la ROM USA y luego la EU por hash XXH3 completo; la región
// que pase queda como activa (sssv_android_active_game_id). Si falla, el
// motivo exacto queda en logs/last_boot_error.txt (nunca salir en silencio).
bool sssv_android_select_rom_if_any();

// 1.1: game_id de la región activa (sssv.n64.us.1.0 o ssssv.n64.eu.1.0),
// elegida por sssv_android_select_rom_if_any(). Por defecto USA.
std::u8string sssv_android_active_game_id();

// 1.1: escribe el motivo exacto de un fallo de arranque en
// logs/last_boot_error.txt (canal único de error pre-arranque, en español)
// y lo registra en el log. Lo leen GameActivity (splash 25 s) y
// MainActivity (menú).
void sssv_android_write_boot_error(const std::string& message);

// 1.1: escribe el estado visible de arranque en logs/boot_state.txt (una
// línea: ROM_USA <bytes>, ROM_EU <bytes>, ROM_VERIFICADA <REGION>, MOTOR,
// JUEGO, PRIMER_FOTOGRAMA, ROM_NO_VALIDA). Lo lee GameActivity para la
// splash en español.
void sssv_android_write_boot_state(const std::string& state);

// 1.0 FINAL: true when GameActivity passed --start: on Android the game
// always starts directly, without the desktop launcher (main.cpp calls
// recomp::start_game() before recomp::start()).
bool sssv_android_start_directly();

// Attach the on-screen controls' virtual SDL controller (touch_controls.cpp),
// once SDL's joystick subsystem is up. Called from create_gfx().
void sssv_android_on_gfx_created();

// Give plume the ANativeWindow SDL shows now, so it can recreate the
// swap-chain surface when the app comes back from the background (plume.patch
// setAndroidWindowProvider; donor pattern). Called from create_window()
// once the SDL window exists.
void sssv_android_register_window_provider();

// Apply settings changed from the pause menu (touch_controls.cpp).
// Called every frame from update_gfx().
void sssv_android_on_gfx_update();

// 1.0-beta: FPS reales presentados (main.cpp, RT64 presentProfiler), 0 si
// todavía no hay presents. Leído por GameActivity (JNI) para el contador.
double sssv_android_present_fps();

// 1.0 FINAL: true cuando RT64 ya presentó su primer fotograma (main.cpp,
// update_gfx). Lo lee GameActivity (JNI) para quitar la pantalla de carga.
bool sssv_android_has_presented();

// 1.1.1 (B1): true cuando la splash ya puede quitarse: primer present DEL
// JUEGO, o present cualquiera con el auto-start ya rechazado (destino: el
// launcher). Lo lee GameActivity (JNI) para quitar la pantalla de carga.
bool sssv_android_should_hide_splash();

// Register the on-screen controls / gyro / rumble options on the General tab.
// Called from sssv::init_config().
void sssv_android_on_config_created(recomp::config::Config& general_config);

// 1.3 (pre-carga, main.cpp): progreso del warmup de shaders (fase 0
// inactivo, 1 uber, 2 censo, 3 hecho, 4 cancelado; done/total, con total 0
// = modo descubrimiento, sin censo). Lo lee GameActivity para la barra de
// la splash.
void sssv_android_warmup_progress(int* phase, int* done, int* total);

// 1.3 (pre-carga, main.cpp): cancelar el warmup (se sigue al juego con lo
// compilado hasta entonces).
void sssv_android_cancel_warmup();

// 1.3 (F6/F8, main.cpp): tasa de la pantalla medida por RT64
// (swapChainRate), 0 si el renderer aún no existe. La pausa solo ofrece
// FPS por debajo de este valor.
uint32_t sssv_android_display_rate();

// 1.3 (F8, main.cpp): detalle de FPS para el contador en pantalla: FPS
// presentados, target RT64, tasa lógica del juego (VI), tasa de la
// pantalla, interpolación activa (0/1) y cuadros interpolados saltados
// acumulados.
void sssv_android_fps_detail(double* fps, int* target, int* vi_orig, int* swap_rate, int* interp, int* skipped);
