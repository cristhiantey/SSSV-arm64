// Android: the on-screen controls, the phone's gyro and vibration, and their settings.
//
// The overlay in the app (TouchControlsView.java) presses a virtual SDL game controller through
// JNI, so the game sees it like any other controller, through RecompFrontend's input mapping
// (remappable in Controls). The game's rumble on it vibrates the phone, and the phone's gyro
// aims in R-Look (donor's look_aim.cpp — SSSV has no look_aim.cpp upstream; see
// ADAPTACION_ANDROID.md §6: the gyro path is kept but has no caller in SSSV yet).

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <mutex>
#include <string>
#include <vector>

#include <SDL.h>
#include <jni.h>

#include "recompui/config.h"
#include "recompui/recompui.h"

namespace plume {
    bool isAndroidDeviceLost(); // plume.patch
}

namespace {
    SDL_Joystick* touch_joystick = nullptr;

    // TouchControlsView, for calling back into it from the game's threads (FindClass there
    // can't see the app's classes).
    jclass view_class = nullptr;
    jmethodID rumble_method = nullptr;

    // The phone's turn since the game last took it, in degrees (x: tilt, y: turn).
    std::mutex gyro_mutex;
    float gyro_x = 0.0f, gyro_y = 0.0f;

    namespace options {
        const std::string touch_opacity = "android_touch_opacity";
        const std::string touch_visibility = "android_touch_visibility";
        const std::string touch_haptics = "android_touch_haptics";
        const std::string phone_rumble = "android_phone_rumble";
        const std::string phone_gyro = "android_phone_gyro";
        const std::string show_fps = "android_show_fps";
    }
    enum class Visibility : uint32_t { Auto, Always, Hidden };
    enum class Toggle : uint32_t { Off, On };

    template <typename T>
    T enum_option(const std::string& id) {
        return static_cast<T>(std::get<uint32_t>(recompui::config::get_general_config().get_option_value(id)));
    }

    double number_option(const std::string& id) {
        return std::get<double>(recompui::config::get_general_config().get_option_value(id));
    }

    // SDL's virtual controller rumble: the phone vibrates, as strong as the stronger motor.
    int SDLCALL rumble(void*, Uint16 low, Uint16 high) {
        if (view_class == nullptr || rumble_method == nullptr) {
            return -1;
        }
        float strength = std::max(low, high) / 65535.0f;
        try {
            if (enum_option<Toggle>(options::phone_rumble) == Toggle::Off) {
                strength = 0.0f;
            }
        } catch (...) {
        }
        auto* env = (JNIEnv*)SDL_AndroidGetJNIEnv();
        if (env == nullptr) {
            return -1;
        }
        env->CallStaticVoidMethod(view_class, rumble_method, (jfloat)strength);
        return 0;
    }
}

// The Android settings, on the General tab (the SSSV host's config file — the donor's
// host config file has no SSSV equivalent yet; the build agent wires this call there).
void sssv_android_add_options(recomp::config::Config& config) {
    using EnumOptions = const std::vector<recomp::config::ConfigOptionEnumOption>;
    static EnumOptions visibility = {
        {Visibility::Auto, "Auto", "Auto"},
        {Visibility::Always, "Always", "Always"},
        {Visibility::Hidden, "Hidden", "Hidden"},
    };
    static EnumOptions toggle = {
        {Toggle::Off, "Off", "Off"},
        {Toggle::On, "On", "On"},
    };
    config.add_enum_option(options::touch_visibility, "Touch Controls",
        "When the on-screen controls show. <recomp-color primary>Auto</recomp-color> hides them while a controller is connected."
        "<br />Move and resize them with the pencil button at the top of the screen.",
        visibility, Visibility::Auto);
    config.add_percent_number_option(options::touch_opacity, "Touch Controls: Opacity",
        "How visible the on-screen controls are.", 60.0);
    config.add_enum_option(options::touch_haptics, "Touch Controls: Vibration",
        "A short vibration when you press an on-screen control.", toggle, Toggle::On);
    config.add_enum_option(options::phone_rumble, "Phone Rumble",
        "The phone vibrates with the game's rumble while you play with the on-screen controls. "
        "Its strength follows Rumble Strength.", toggle, Toggle::On);
    // 1.3 (F3): "Mostrar FPS en pantalla" como opción bool OCULTA del
    // General tab: así el guardado nativo de general.json ya no borra la
    // clave (antes solo la escribía Java y el nativo la perdía al guardar).
    // El "On"/"Off" que escribe Ajustes se parsea como bool.
    config.add_bool_option(options::show_fps, "Mostrar FPS en pantalla",
        "Contador pequeño con los cuadros reales por segundo que presenta el juego.", false, true);
    // 1.3 (F4): el giro por teléfono QUEDÓ FUERA: sssv_android_take_gyro()
    // no tiene consumidor (no existe look_aim.cpp en SSSV) y la opción
    // android_phone_gyro ya no se registra: ningún texto de la app promete
    // apuntar con el teléfono. Se conserva take_gyro() por si se cablea en
    // el futuro; hoy nadie lo llama.
}

// look_aim.cpp, on each input poll: the phone's turn since the last one, in degrees, or none if
// the option is off.
bool sssv_android_take_gyro(float* x, float* y) {
    {
        std::lock_guard lock{gyro_mutex};
        *x = gyro_x;
        *y = gyro_y;
        gyro_x = gyro_y = 0.0f;
    }
    try {
        return enum_option<Toggle>(options::phone_gyro) == Toggle::On;
    } catch (...) {
        return false;
    }
}

// The pause menu's settings (PauseMenu.java). recompui's settings belong to the main thread, so
// the changes wait for it (sssv_android_apply_pending_options, from the SSSV host's
// frontend equivalent — the donor's frontend.cpp has no SSSV equivalent yet).
namespace {
    struct PendingOption {
        std::string config, option;
        int kind; // 0: enum (its index), 1: number, 2: bool
        double value;
    };
    std::mutex pending_mutex;
    std::vector<PendingOption> pending_options;

    std::string jstring_text(JNIEnv* env, jstring text) {
        const char* chars = env->GetStringUTFChars(text, nullptr);
        std::string result = chars;
        env->ReleaseStringUTFChars(text, chars);
        return result;
    }
}

void sssv_android_apply_pending_options() {
    std::vector<PendingOption> options;
    {
        std::lock_guard lock{pending_mutex};
        options.swap(pending_options);
    }
    if (options.empty()) {
        return;
    }
    std::vector<std::string> changed_configs;
    for (const PendingOption& p : options) {
        try {
            recomp::config::Config& config = recompui::config::get_config(p.config);
            recomp::config::ConfigValueVariant value;
            switch (p.kind) {
                case 0: value = (uint32_t)p.value; break;
                case 1: value = p.value; break;
                default: value = p.value != 0.0; break;
            }
            config.set_option_value(p.option, value);
            // 1.3 (F1): apply_option_value SOLO en configs que requieren
            // confirmación (graphics): ahí copia temp→storage. En
            // general/sound, set_option_value YA escribió en storage y el
            // apply lo sobrescribía con el valor por defecto (temp vacío),
            // así que volumen/opacidad/vibración se revertían solos.
            if (config.requires_confirmation) {
                config.apply_option_value(p.option);
            }
            if (std::find(changed_configs.begin(), changed_configs.end(), p.config) == changed_configs.end()) {
                changed_configs.push_back(p.config);
            }
        } catch (const std::exception& e) {
            std::fprintf(stderr, "[android] couldn't set %s.%s: %s\n", p.config.c_str(), p.option.c_str(), e.what());
        }
    }
    // Saving also applies them (graphics: the renderer takes its new configuration).
    for (const std::string& id : changed_configs) {
        try {
            recompui::config::get_config(id).save_config();
        } catch (const std::exception& e) {
            std::fprintf(stderr, "[android] couldn't save %s: %s\n", id.c_str(), e.what());
        }
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_cristhiantey_sssvrecompiled_PauseMenu_nativeSetOption(JNIEnv* env, jclass, jstring config, jstring option, jint kind, jdouble value) {
    std::lock_guard lock{pending_mutex};
    pending_options.push_back({jstring_text(env, config), jstring_text(env, option), kind, value});
}

// An option's value: an enum's index, a number, or a bool as 0 or 1 (-1 if there's none).
extern "C" JNIEXPORT jdouble JNICALL
Java_com_cristhiantey_sssvrecompiled_PauseMenu_nativeGetOption(JNIEnv* env, jclass, jstring config, jstring option) {
    try {
        recomp::config::ConfigValueVariant value =
            recompui::config::get_config(jstring_text(env, config)).get_option_value(jstring_text(env, option));
        if (auto* index = std::get_if<uint32_t>(&value)) {
            return *index;
        }
        if (auto* number = std::get_if<double>(&value)) {
            return *number;
        }
        if (auto* flag = std::get_if<bool>(&value)) {
            return *flag ? 1.0 : 0.0;
        }
    } catch (...) {
    }
    return -1.0;
}

// 1.0-beta: FPS reales presentados (main.cpp, RT64 presentProfiler), 0 si
// todavía no hay presents. Lo lee GameActivity para el contador en pantalla.
double sssv_android_present_fps(); // main.cpp

// 1.0 FINAL: true cuando RT64 presentó su primer fotograma (main.cpp).
// Lo lee GameActivity para quitar la pantalla de carga.
bool sssv_android_has_presented(); // main.cpp

// 1.1 (F7): true solo cuando el primer present es DEL JUEGO (después de
// start_game). Lo lee GameActivity para escribir boot_ok.txt.
bool sssv_android_has_game_presented(); // main.cpp

// 1.1.1 (B1): true cuando la splash ya puede quitarse (present del juego,
// o present cualquiera con el auto-start rechazado). Lo lee GameActivity.
bool sssv_android_should_hide_splash(); // main.cpp

// 1.3: progreso del warmup de shaders (main.cpp) para la barra de la
// splash; cancelación; tasa de pantalla medida; detalle de FPS.
void sssv_android_warmup_progress(int* phase, int* done, int* total);
void sssv_android_cancel_warmup();
uint32_t sssv_android_display_rate();
void sssv_android_fps_detail(double* fps, int* target, int* vi_orig, int* swap_rate, int* interp, int* skipped);

extern "C" JNIEXPORT jintArray JNICALL
Java_com_cristhiantey_sssvrecompiled_GameActivity_nativeWarmupProgress(JNIEnv* env, jclass) {
    int phase = 0, done = 0, total = 0;
    sssv_android_warmup_progress(&phase, &done, &total);
    jintArray result = env->NewIntArray(3);
    jint values[3] = { phase, done, total };
    env->SetIntArrayRegion(result, 0, 3, values);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_cristhiantey_sssvrecompiled_GameActivity_nativeCancelWarmup(JNIEnv*, jclass) {
    sssv_android_cancel_warmup();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_cristhiantey_sssvrecompiled_PauseMenu_nativeDisplayRate(JNIEnv*, jclass) {
    return (jint)sssv_android_display_rate();
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_cristhiantey_sssvrecompiled_GameActivity_nativeFpsDetail(JNIEnv* env, jclass) {
    double fps = 0;
    int target = 0, vi = 0, swap = 0, interp = 0, skipped = 0;
    sssv_android_fps_detail(&fps, &target, &vi, &swap, &interp, &skipped);
    jdoubleArray result = env->NewDoubleArray(6);
    jdouble values[6] = { fps, (double)target, (double)vi, (double)swap, (double)interp, (double)skipped };
    env->SetDoubleArrayRegion(result, 0, 6, values);
    return result;
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_cristhiantey_sssvrecompiled_GameActivity_nativeGetFps(JNIEnv*, jclass) {
    return sssv_android_present_fps();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_cristhiantey_sssvrecompiled_GameActivity_nativeHasPresented(JNIEnv*, jclass) {
    return sssv_android_has_presented() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_cristhiantey_sssvrecompiled_GameActivity_nativeHasGamePresented(JNIEnv*, jclass) {
    return sssv_android_has_game_presented() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_cristhiantey_sssvrecompiled_GameActivity_nativeShouldHideSplash(JNIEnv*, jclass) {
    return sssv_android_should_hide_splash() ? JNI_TRUE : JNI_FALSE;
}

// The SSSV host's frontend equivalent, once SDL's joystick subsystem is up
// (donor: frontend.cpp — no SSSV equivalent yet; see ADAPTACION_ANDROID.md §6).
void sssv_android_attach_touch_controller() {
    if (touch_joystick != nullptr) {
        return;
    }
    SDL_VirtualJoystickDesc desc{};
    desc.version = SDL_VIRTUAL_JOYSTICK_DESC_VERSION;
    desc.type = SDL_JOYSTICK_TYPE_GAMECONTROLLER;
    desc.naxes = SDL_CONTROLLER_AXIS_MAX;
    desc.nbuttons = SDL_CONTROLLER_BUTTON_MAX;
    // Every standard axis and button, so SDL maps them to the game controller's own.
    desc.axis_mask = (1u << SDL_CONTROLLER_AXIS_MAX) - 1;
    desc.button_mask = (1u << SDL_CONTROLLER_BUTTON_MAX) - 1;
    desc.name = "Touch Controls";
    desc.Rumble = rumble;
    int device_index = SDL_JoystickAttachVirtualEx(&desc);
    if (device_index < 0) {
        std::fprintf(stderr, "[touch] SDL_JoystickAttachVirtualEx failed: %s\n", SDL_GetError());
        return;
    }
    touch_joystick = SDL_JoystickOpen(device_index);
    if (touch_joystick == nullptr) {
        std::fprintf(stderr, "[touch] SDL_JoystickOpen failed: %s\n", SDL_GetError());
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_cristhiantey_sssvrecompiled_TouchControlsView_nativeSetButton(JNIEnv*, jclass, jint button, jboolean pressed) {
    if (touch_joystick != nullptr) {
        SDL_JoystickSetVirtualButton(touch_joystick, button, pressed ? SDL_PRESSED : SDL_RELEASED);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_cristhiantey_sssvrecompiled_TouchControlsView_nativeSetAxis(JNIEnv*, jclass, jint axis, jint value) {
    if (touch_joystick != nullptr) {
        SDL_JoystickSetVirtualAxis(touch_joystick, axis, (Sint16)value);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_cristhiantey_sssvrecompiled_TouchControlsView_nativeAddGyro(JNIEnv*, jclass, jfloat x, jfloat y) {
    std::lock_guard lock{gyro_mutex};
    gyro_x += x;
    gyro_y += y;
}

// What the overlay shows, polled a few times a second: { visible, opacity (0 to 1), haptics,
// device lost (the renderer can't go on: the game has to start again),
// menu capturing input (a launcher/settings menu owns the input: the overlay is hidden,
// but the Java side shows a big A button + hint so the game can still be started
// with A — START is APPLY_MENU in the launcher and does nothing there) }.
// v0.4: the 5th element is new; older callers only read the first four.
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_cristhiantey_sssvrecompiled_TouchControlsView_nativeGetState(JNIEnv* env, jclass cls) {
    if (view_class == nullptr) {
        view_class = (jclass)env->NewGlobalRef(cls);
        rumble_method = env->GetStaticMethodID(view_class, "rumble", "(F)V");
    }
    bool menu_capturing = recompui::is_context_capturing_input();
    float visible = menu_capturing ? 0.0f : 1.0f;
    float opacity = 0.6f, haptics = 1.0f;
    try {
        opacity = (float)(number_option(options::touch_opacity) / 100.0);
        haptics = enum_option<Toggle>(options::touch_haptics) == Toggle::On ? 1.0f : 0.0f;
        switch (enum_option<Visibility>(options::touch_visibility)) {
            case Visibility::Hidden:
                visible = 0.0f;
                break;
            case Visibility::Auto:
                // A game controller besides the touch one.
                if (SDL_WasInit(SDL_INIT_JOYSTICK)) {
                    for (int i = 0; i < SDL_NumJoysticks(); i++) {
                        if (SDL_IsGameController(i) && !SDL_JoystickIsVirtual(i)) {
                            visible = 0.0f;
                            break;
                        }
                    }
                }
                break;
            case Visibility::Always:
                break;
        }
    } catch (...) {
        // The settings aren't there yet.
    }
    float state[5] = { visible, opacity, haptics, plume::isAndroidDeviceLost() ? 1.0f : 0.0f,
        menu_capturing ? 1.0f : 0.0f };
    jfloatArray result = env->NewFloatArray(5);
    env->SetFloatArrayRegion(result, 0, 5, state);
    return result;
}
