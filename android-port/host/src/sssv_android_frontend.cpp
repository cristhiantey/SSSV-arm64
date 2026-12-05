// sssv_android_frontend.cpp — Android glue for SSSV: Recompiled (Mali v0.1).
//
// Wires the Android app (GameActivity/MainActivity) to the upstream entry
// points. Mirrors the donor fork's host/src/main.cpp + host/src/frontend.cpp
// + host/src/conker_config.cpp (codepdbh CBFD-Recompiled-Android-Evolved):
// the donor parsed --data/--rom/--start itself because upstream ignores
// argv, set HOME + working directory to the game folder, and selected the
// ROM with recomp::select_rom before recomp::start().
//
// Game folder layout (MainActivity): <shared storage>/SSSVRecompiled/ with
// portable.txt, assets/, mods/, saves/, logs/game.log, rom-us.z64 (picked ROM)
// and, once stored, sssv.n64.us.1.0.z64. The ROM is never in the APK.

#include "sssv_android_frontend.h"

#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <chrono>
#include <filesystem>
#include <fstream>
#include <string>

#include <SDL.h>
#include <SDL_syswm.h>

#include "librecomp/game.hpp"

// 1.3 (Fix A, EU): XXH3-64 en línea (el header define XXH_INLINE_ALL;
// librecomp ya lo usa igual en recomp.cpp).
#include "xxHash/xxh3.h"

// plume (rt64.patch): the window a swap chain shows, which Android replaces
// when the app comes back from the background.
namespace plume {
    void setAndroidWindowProvider(ANativeWindow* (*provider)());
}

extern SDL_Window* window; // upstream src/main/main.cpp

namespace {
    ANativeWindow* sssv_android_current_window() {
        if (window == nullptr) {
            return nullptr;
        }
        SDL_SysWMinfo info;
        SDL_VERSION(&info.version);
        if (!SDL_GetWindowWMInfo(window, &info)) {
            return nullptr;
        }
        return info.info.android.window;
    }
}

void sssv_android_attach_touch_controller(); // android/touch_controls.cpp
void sssv_android_apply_pending_options();   // android/touch_controls.cpp
void sssv_android_add_options(recomp::config::Config& config); // android/touch_controls.cpp

namespace {
    std::filesystem::path g_data_dir{};
    std::filesystem::path g_rom_path{};
    bool g_start_directly = false;
    bool g_setup_done = false;
    // 1.1: región pedida por Java (--region us|eu) y región activa elegida
    // por hash (game_id completo). Por defecto USA.
    std::string g_region_hint{};
    std::u8string g_active_game_id = u8"sssv.n64.us.1.0";
}

std::u8string sssv_android_active_game_id() {
    return g_active_game_id;
}

// 1.1: canal único de error pre-arranque (auditoría §5.2, invariante 2):
// logs/last_boot_error.txt, en español, motivo + acción. Lo leen la splash
// de GameActivity (error a los 25 s) y MainActivity (menú al volver).
void sssv_android_write_boot_error(const std::string& message) {
    std::fprintf(stderr, "[SSSV][BOOT] ERROR: %s\n", message.c_str());
    if (g_data_dir.empty()) {
        return;
    }
    std::error_code ec;
    std::filesystem::path log_dir = g_data_dir / "logs";
    std::filesystem::create_directories(log_dir, ec);
    std::ofstream err(log_dir / "last_boot_error.txt", std::ios::trunc);
    if (err) {
        err << message << "\n";
    }
}

// 1.1: estado visible de arranque para la splash (una línea en
// logs/boot_state.txt). GameActivity lo sondea cada 250 ms.
void sssv_android_write_boot_state(const std::string& state) {
    std::fprintf(stderr, "[SSSV][BOOT] estado: %s\n", state.c_str());
    if (g_data_dir.empty()) {
        return;
    }
    std::error_code ec;
    std::filesystem::path log_dir = g_data_dir / "logs";
    std::filesystem::create_directories(log_dir, ec);
    std::ofstream out(log_dir / "boot_state.txt", std::ios::trunc);
    if (out) {
        out << state << "\n";
    }
}

namespace {
    const char* region_name(const std::u8string& game_id) {
        return game_id == u8"sssv.n64.eu.1.0" ? "Europa" : "USA";
    }

    std::string stored_filename(const std::u8string& game_id) {
        return std::string(reinterpret_cast<const char*>(game_id.data()), game_id.size()) + ".z64";
    }

    // 1.3 (Fix A, EU): detalle de la ROM que el nativo rechaza: XXH3-64,
    // tamaño, código de región (NSVE/NSVP) y nombre interno, para que el
    // menú diga QUÉ ROM es y QUÉ se esperaba, sin pedir el game.log. El
    // hash se calcula exactamente como select_rom (recomp.cpp): pad a
    // múltiplo de 4, normalización del byteswap, XXH3-64 completo.
    struct RomProbe {
        bool readable = false;
        uint64_t xxh3 = 0;
        uint64_t size = 0;
        std::string code; // NSVE / NSVP / otro
        std::string name; // nombre interno 0x20
    };

    RomProbe probe_rom(const std::filesystem::path& path) {
        RomProbe probe;
        std::ifstream file(path, std::ios::binary);
        if (!file) {
            return probe;
        }
        std::vector<uint8_t> data((std::istreambuf_iterator<char>(file)), std::istreambuf_iterator<char>());
        if (data.empty()) {
            return probe;
        }
        probe.readable = true;
        probe.size = data.size();
        // Pad a múltiplo de 4 antes de normalizar, como select_rom.
        data.resize((data.size() + 3) & ~size_t(3));
        const uint32_t first_word = (uint32_t(data[0]) << 24) | (uint32_t(data[1]) << 16) |
            (uint32_t(data[2]) << 8) | uint32_t(data[3]);
        if (first_word == 0x37804012u) { // .v64: intercambiar bytes de cada par
            for (size_t i = 0; i + 1 < data.size(); i += 2) {
                std::swap(data[i], data[i + 1]);
            }
        } else if (first_word == 0x40123780u) { // .n64: invertir cada grupo de 4
            for (size_t i = 0; i + 3 < data.size(); i += 4) {
                std::swap(data[i], data[i + 3]);
                std::swap(data[i + 1], data[i + 2]);
            }
        }
        probe.xxh3 = XXH3_64bits(data.data(), data.size());
        if (data.size() >= 0x40) {
            probe.name = std::string(reinterpret_cast<const char*>(data.data()) + 0x20, 20);
            while (!probe.name.empty() && (probe.name.back() == ' ' || probe.name.back() == '\0')) {
                probe.name.pop_back();
            }
            probe.code = std::string(reinterpret_cast<const char*>(data.data()) + 0x3B, 4);
        }
        return probe;
    }

    std::string probe_text(const RomProbe& probe) {
        if (!probe.readable) {
            return "no se pudo leer el archivo";
        }
        char hash_buf[32];
        std::snprintf(hash_buf, sizeof(hash_buf), "0x%016llX", (unsigned long long)probe.xxh3);
        return "código " + (probe.code.empty() ? std::string("?") : probe.code) +
            ", " + std::to_string(probe.size) + " bytes, hash XXH3 " + hash_buf +
            " (se esperaba EU 0x9113E8C8669617A4 / USA 0x912A068AADB0D0C5)";
    }
}

// 1.1.1 (B10a): el marcador .rom_validated_* se eliminó: se escribía
// aquí pero NUNCA se leía, y la ROM se re-hashea siempre en
// recomp::start() (check_all_stored_roms) y en load_stored_rom(). El
// ahorro que daba (saltar una re-lectura de 8 MB) no compensaba un
// estado en disco que nadie consultaba.
namespace {
    std::string rom_error_text(recomp::RomValidationError result) {
        switch (result) {
            case recomp::RomValidationError::FailedToOpen:
                return "No se pudo leer el archivo de la ROM.";
            case recomp::RomValidationError::NotARom:
                return "El archivo elegido no es una ROM de Nintendo 64.";
            case recomp::RomValidationError::IncorrectRom:
                return "La ROM no es Space Station Silicon Valley (es de otro juego).";
            case recomp::RomValidationError::IncorrectVersion:
                return "La ROM es de Space Station Silicon Valley pero de otra versión (se necesita la 1.0 USA o la 1.0 Europa).";
            case recomp::RomValidationError::NotYet:
                return "La ROM es de Space Station Silicon Valley pero de otra versión (se necesita la 1.0 USA o la 1.0 Europa).";
            default:
                return "No se pudo validar la ROM (error interno).";
        }
    }
}

void sssv_android_setup_data_dir(int argc, char** argv) {
    if (g_setup_done) {
        return;
    }
    g_setup_done = true;

    for (int i = 1; i < argc; i++) {
        if (std::strcmp(argv[i], "--data") == 0 && i + 1 < argc) {
            g_data_dir = argv[++i];
        }
        else if (std::strcmp(argv[i], "--rom") == 0 && i + 1 < argc) {
            g_rom_path = argv[++i];
        }
        else if (std::strcmp(argv[i], "--region") == 0 && i + 1 < argc) {
            // 1.1: región activa según Java ("us" o "eu"): orden de prueba
            // del --rom y preferencia entre dos ROM guardadas.
            g_region_hint = argv[++i];
        }
        else if (std::strcmp(argv[i], "--start") == 0) {
            g_start_directly = true;
        }
    }

    if (!g_data_dir.empty()) {
        // An app's HOME is /data, which it can't write to: RT64 keeps its
        // settings in $HOME/.rt64, so keep them in the game's folder like
        // everything else (donor pattern).
        setenv("HOME", g_data_dir.string().c_str(), 1);
        std::error_code error;
        std::filesystem::current_path(g_data_dir, error);
        if (error) {
            std::fprintf(stderr, "[android] couldn't chdir to %s: %s\n",
                g_data_dir.string().c_str(), error.message().c_str());
        }
        else {
            std::fprintf(stderr, "[android] data dir: %s (rom: %s, start: %d)\n",
                g_data_dir.string().c_str(),
                g_rom_path.empty() ? "(none)" : g_rom_path.string().c_str(),
                g_start_directly ? 1 : 0);
        }
    }
    else {
        std::fprintf(stderr, "[android] no --data argument: using default paths\n");
    }
}

bool sssv_android_start_directly() {
    return g_start_directly;
}

bool sssv_android_select_rom_if_any() {
    // 1.1: los dos game_id registrados en main() (supported_games). La
    // detección es por hash XXH3 completo (select_rom): el nombre interno
    // de cabecera 0x20 es "Silicon Valley" en AMBAS ROM, así que nunca se
    // usa para distinguir regiones. El intento fallido no escribe nada,
    // así que probar en orden es seguro.
    const std::u8string game_us = u8"sssv.n64.us.1.0";
    const std::u8string game_eu = u8"sssv.n64.eu.1.0";
    std::u8string first = game_us, second = game_eu;
    if (g_region_hint == "eu") {
        first = game_eu;
        second = game_us;
    }
    if (!g_rom_path.empty()) {
        std::error_code ec;
        const uintmax_t rom_size = std::filesystem::file_size(g_rom_path, ec);
        const std::string size_text = ec ? std::string("?") : std::to_string(rom_size);
        recomp::RomValidationError first_result = recomp::select_rom(g_rom_path, first);
        if (first_result == recomp::RomValidationError::Good) {
            g_active_game_id = first;
            std::fprintf(stderr, "[android] ROM stored: %s (%s, %s bytes)\n",
                g_rom_path.string().c_str(), region_name(first), size_text.c_str());
            sssv_android_write_boot_state(std::string("ROM_") +
                (first == game_eu ? "EU " : "USA ") + size_text);
            sssv_android_write_boot_state(std::string("ROM_VERIFICADA ") +
                (first == game_eu ? "EU" : "USA"));
            return true;
        }
        recomp::RomValidationError second_result = recomp::select_rom(g_rom_path, second);
        if (second_result == recomp::RomValidationError::Good) {
            g_active_game_id = second;
            std::fprintf(stderr, "[android] ROM stored: %s (%s, %s bytes)\n",
                g_rom_path.string().c_str(), region_name(second), size_text.c_str());
            sssv_android_write_boot_state(std::string("ROM_") +
                (second == game_eu ? "EU " : "USA ") + size_text);
            sssv_android_write_boot_state(std::string("ROM_VERIFICADA ") +
                (second == game_eu ? "EU" : "USA"));
            return true;
        }
        // Ninguna de las dos: motivo exacto (el más específico de los dos
        // intentos) en el canal único de error, antes de salir (F2).
        // 1.3 (Fix A): con el detalle del archivo (código, tamaño, hash)
        // para que el menú diga qué ROM es y cuál se necesita.
        const RomProbe probe = probe_rom(g_rom_path);
        std::fprintf(stderr, "[android] ROM rejected: %s (error %d / %d, %s)\n",
            g_rom_path.string().c_str(), static_cast<int>(first_result),
            static_cast<int>(second_result), probe_text(probe).c_str());
        sssv_android_write_boot_state("ROM_NO_VALIDA");
        const recomp::RomValidationError shown =
            (first_result == recomp::RomValidationError::IncorrectVersion ||
             second_result == recomp::RomValidationError::IncorrectVersion)
                ? recomp::RomValidationError::IncorrectVersion
                : first_result;
        std::string detail = "La ROM no es válida: " + rom_error_text(shown) +
            " Se necesita la ROM 1.0 USA o la 1.0 Europa de Space Station Silicon Valley."
            " Elige de nuevo tu ROM en el menú.";
        if (shown == recomp::RomValidationError::IncorrectVersion && probe.readable) {
            detail = "La ROM no es válida: es de Space Station Silicon Valley pero de otra versión (" +
                probe_text(probe) + "). Se necesita la ROM 1.0 Europa (archivo "
                "SpaceStation_Silicon_Valley__Europe___En_Fr_De_Es_It_Nl_Pt__2_1ftc.z64, SHA-1 "
                "23710541bb3394072740b0f0236a7cb1a7d41531) o la 1.0 USA (SHA-1 "
                "e5e09205aa743a9e5043a42df72adc379c746b0b). Elige de nuevo tu ROM en el menú.";
        }
        sssv_android_write_boot_error(detail);
        if (g_start_directly) {
            std::fprintf(stderr, "[SSSV][BOOT] auto-start RECHAZADO: ROM no válida\n");
        }
        return false;
    }
    // Sin --rom: ROM guardada de un arranque anterior. check_all_stored_roms
    // hashea las dos guardadas registradas; la activa es la pedida por Java
    // si es válida, si no la única válida, si no ninguna. Se hashea siempre:
    // son 8 MB por ROM y el marcador .rom_validated_* ya no existe (B10a).
    auto validation_start = std::chrono::steady_clock::now();
    recomp::check_all_stored_roms();
    const long long validation_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - validation_start).count();
    std::u8string chosen;
    if (recomp::is_rom_valid(first)) {
        chosen = first;
    } else if (recomp::is_rom_valid(second)) {
        chosen = second;
    }
    if (!chosen.empty()) {
        g_active_game_id = chosen;
        std::error_code ec;
        const uintmax_t stored_size =
            std::filesystem::file_size(g_data_dir / stored_filename(chosen), ec);
        std::fprintf(stderr, "[SSSV][BOOT] ROM validated in %lldms (%s, %s bytes)\n",
            validation_ms, region_name(chosen),
            ec ? "?" : std::to_string(stored_size).c_str());
        sssv_android_write_boot_state(std::string("ROM_") +
            (chosen == game_eu ? "EU " : "USA ") + (ec ? "?" : std::to_string(stored_size)));
        sssv_android_write_boot_state(std::string("ROM_VERIFICADA ") +
            (chosen == game_eu ? "EU" : "USA"));
        return true;
    }
    if (!g_start_directly) {
        // Launcher sin ROM: no hay nada que validar todavía.
        return true;
    }
    // 1.1: con --start y sin ROM guardada válida, main() haría EXIT_FAILURE
    // antes de recomp::start(). El rechazo queda en el canal de error para
    // el menú (F2), no solo en el log.
    std::fprintf(stderr, "[SSSV][BOOT] auto-start RECHAZADO: ROM no válida\n");
    sssv_android_write_boot_state("ROM_NO_VALIDA");
    sssv_android_write_boot_error(
        "No hay ninguna ROM guardada válida de Space Station Silicon Valley."
        " Elige tu ROM 1.0 USA o 1.0 Europa en el menú.");
    return false;
}

void sssv_android_on_gfx_created() {
    // Orientación v0.3: el juego (menú RmlUi y partida) siempre en horizontal.
    // SDL 2.32, sin este hint, llama a SDLActivity.setOrientationBis() con hint
    // vacío y ventana redimensionable, y eso pide SCREEN_ORIENTATION_FULL_USER:
    // esa petición en tiempo de ejecución ANULA el sensorLandscape del
    // manifiesto, y con el teléfono derecho y la rotación automática activa la
    // actividad gira a vertical al crear la ventana (upstream/src/main/main.cpp
    // crea la ventana con SDL_WINDOW_RESIZABLE, 1280x720, sin hint).
    // Con "LandscapeLeft LandscapeRight" SDL pide SENSOR_LANDSCAPE y la
    // actividad ya no sale de horizontal, esté el teléfono como esté.
    // Se fija aquí (create_gfx, tras SDL_Init) porque recomp llama a
    // create_gfx() antes que a create_window(): SDL lee el hint al crear la
    // ventana (SDL_androidwindow.c: Android_CreateWindow y
    // Android_SetWindowResizable). La capa Java (GameActivity) lo refuerza por
    // si SDL volviera a pedir orientación.
    SDL_SetHint(SDL_HINT_ORIENTATIONS, "LandscapeLeft LandscapeRight");

    // The on-screen controls' virtual controller (donor frontend.cpp).
    if (SDL_WasInit(SDL_INIT_JOYSTICK)) {
        sssv_android_attach_touch_controller();
    }
}

void sssv_android_register_window_provider() {
    // SDL keeps the window Android shows now (none while the app is in the
    // background); plume asks for it whenever it (re)creates its surface.
    plume::setAndroidWindowProvider(&sssv_android_current_window);
}

void sssv_android_on_gfx_update() {
    // Settings changed in the pause menu (donor frontend.cpp).
    sssv_android_apply_pending_options();
}

void sssv_android_on_config_created(recomp::config::Config& general_config) {
    // On-screen controls / gyro / rumble options on the General tab
    // (donor conker_config.cpp).
    sssv_android_add_options(general_config);
}
