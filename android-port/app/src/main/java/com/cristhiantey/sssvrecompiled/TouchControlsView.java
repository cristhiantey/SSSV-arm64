package com.cristhiantey.sssvrecompiled;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * On-screen N64 controller over the game. It presses a virtual SDL game controller
 * (host/src/android/touch_controls.cpp), so the game takes it like any controller, through
 * the Controls mapping: A = south, B = west, Z = left trigger, R = right trigger,
 * L = left shoulder, C buttons = right stick, Start = start, the menu button = back.
 *
 * A touch that starts away from every control goes on to the game's window, and while a
 * menu has the input (the launcher, settings...) the overlay hides and the menu takes
 * touches as clicks.
 *
 * The pencil button edits the layout: drag a control to move it, and resize the selected
 * one with - and +. The layout is kept in SSSVRecompiled/touch_layout.json.
 *
 * v0.4 — the launcher gap: in the launcher START is APPLY_MENU (upstream
 * recompinput/input_mapping.cpp binds controller START to APPLY_MENU as well as
 * N64 START, and recompui maps APPLY_MENU to "apply settings", which does
 * nothing in the launcher), so START can never start the game there; A
 * (ACCEPT_MENU) is what activates "Start Game". But the overlay hides whenever
 * a menu captures the input, so on the launcher there was no A button at all.
 * Now, while a menu owns the input, this view still draws a big A button
 * (bottom right, same place as the gameplay A) plus a hint in Spanish, and
 * touches anywhere else still pass through to the menu (tap "Start Game").
 * The native state gained a 5th element (menu capturing) so this mode is only
 * shown for a menu, never when the user hid the controls or a physical
 * controller is connected.
 *
 * 1.0 FINAL (v2) — iconos rediseñados para verse PERFECTAMENTE BIEN a tamaño
 * real en el teléfono: formas más grandes y simples, trazos más gruesos,
 * outline oscuro grueso (#1E0B33) en cada forma y relleno claro/vivo; el icono
 * ocupa más % del botón (1.32r redondo / 1.02r ancho, antes 1.05r / 0.85r) y la
 * letra es más grande (0.34r, antes 0.28r) con sombra oscura para leerse sobre
 * el fondo morado. L/R pasaron de ala plana a swoosh grueso con estela (la
 * variante plana se veía como dos elementos sueltos en el render a tamaño real).
 * Las fuentes SVG v2 viven en android-port/svg-sources/v2/ y sus VectorDrawable
 * en res/drawable/ic_sssv_*.xml (beta preservadas en svg-sources/ y
 * drawable-1.0-beta/). Verificado visualmente renderizando cada botón a su
 * tamaño real en px (densidad 2.625x, Edge 40 Neo): ver ICONS_1_0_FINAL.md.
 *
 * Watermark (new in SSSV v0.1, not in the donor): the text "Cristhian Tey" is drawn
 * by drawWatermark(), only while the touch controls are hidden (a menu owns the
 * input: launcher / title screen / game menus), small and faint at the bottom centre,
 * so it never covers the HUD or the gameplay. See drawWatermark() for the exact spot
 * and the fallback if the title screen counts as gameplay.
 */
public class TouchControlsView extends View {
    private static final String TAG = "SssvRecomp";

    // SDL_GameControllerButton and SDL_GameControllerAxis.
    private static final int BUTTON_SOUTH = 0, BUTTON_WEST = 2, BUTTON_BACK = 4, BUTTON_START = 6,
        BUTTON_LEFTSHOULDER = 9;
    private static final int AXIS_LEFTX = 0, AXIS_LEFTY = 1, AXIS_RIGHTX = 2, AXIS_RIGHTY = 3,
        AXIS_TRIGGERLEFT = 4, AXIS_TRIGGERRIGHT = 5;
    private static final int AXIS_MAX = 32767;

    static native void nativeSetButton(int button, boolean pressed);
    static native void nativeSetAxis(int axis, int value);
    static native void nativeAddGyro(float x, float y);
    /** { visible, opacity (0 to 1), haptics, device lost }, from the game's settings, menus and renderer. */
    static native float[] nativeGetState();

    private static Vibrator vibrator;

    /** The game's rumble on the touch controller (touch_controls.cpp): 0 stops it. */
    static void rumble(float strength) {
        Vibrator v = vibrator;
        if (v == null) {
            return;
        }
        if (strength <= 0.01f) {
            v.cancel();
        } else {
            int amplitude = Math.max(1, Math.min(255, Math.round(strength * 255)));
            v.vibrate(VibrationEffect.createOneShot(1000, amplitude));
        }
    }

    private enum Kind { BUTTON, TRIGGER, C_BUTTON, STICK }

    /** A control, placed by its center as a fraction of the view's size, sized in dp. */
    private static final class Control {
        final String key; // in touch_layout.json
        final Kind kind;
        final String label;
        final int id; // button, trigger axis, or C direction (0 left, 1 right, 2 up, 3 down)
        final float defaultX, defaultY, radiusDp;
        final int color;
        final boolean wide;
        float fx, fy, scale = 1;
        float pressAnim = 0; // 0 = suelto, 1 = pulsado (animación escala+brillo)
        float cx, cy, radius;
        boolean pressed;

        Control(String key, Kind kind, String label, int id, float fx, float fy, float radiusDp, int color, boolean wide) {
            this.key = key;
            this.kind = kind;
            this.label = label;
            this.id = id;
            this.defaultX = this.fx = fx;
            this.defaultY = this.fy = fy;
            this.radiusDp = radiusDp;
            this.color = color;
            this.wide = wide;
        }

        boolean hit(float x, float y, float slop) {
            float r = radius * slop;
            if (wide) {
                return Math.abs(x - cx) <= r * 1.6f && Math.abs(y - cy) <= r;
            }
            float dx = x - cx, dy = y - cy;
            return dx * dx + dy * dy <= r * r;
        }
    }

    // 1.0-beta: paleta morada (antes azul/verde/amarillo/rojo/naranja). A = violeta,
    // B = fucsia, C = lavanda, Z/L/R/menú = pizarra morada, START = rosa orbital.
    private static final int VIOLET = 0xFF8B5CF6, FUCHSIA = 0xFFD946EF, LAVENDER = 0xFFA78BFA,
        SLATE = 0xFF8B7BB8, PURPLE_DARK = 0xFF6D28D9, ACCENT = 0xFFE879F9, SELECT = 0xFFC084FC;
    // Deadzone del stick: 5% (v0.4): empujones menores no mueven al personaje.
    private static final float STICK_DEADZONE = 0.05f;
    private static final float MIN_SCALE = 0.5f, MAX_SCALE = 2.5f, SCALE_STEP = 0.1f;

    private final List<Control> controls = new ArrayList<>();
    private final Control stick;
    private final Map<Integer, Control> pointers = new HashMap<>();
    private float stickX, stickY; // -1..1, the knob's offset
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    // Watermark "Cristhian Tey": its own paint so its size/opacity never follow the
    // controls' opacity. White at ~35% (0x59), 12sp, centred — set up in drawWatermark().
    private static final String WATERMARK_TEXT = "Cristhian Tey";
    private final Paint watermark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    // Layout editing.
    private boolean editing = false;
    private Control selected = null;
    private int dragPointer = -1;
    private float dragOffsetX, dragOffsetY;
    private final RectF editButton = new RectF();
    private final String[] toolLabels = { "−", "+", "Restablecer", "Listo" };

    // The save copies' button (GameActivity shows them).
    private final RectF saveButton = new RectF();
    private Runnable saveListener;

    void setOnSaveCopies(Runnable listener) {
        saveListener = listener;
    }

    // The menu button's pause menu (GameActivity shows it).
    private Runnable menuListener;

    void setOnMenu(Runnable listener) {
        menuListener = listener;
    }

    // When the renderer loses the GPU (GameActivity offers to start again).
    private Runnable deviceLostListener;
    private boolean deviceLostReported = false;

    void setOnDeviceLost(Runnable listener) {
        deviceLostListener = listener;
    }
    private final RectF[] toolRects = { new RectF(), new RectF(), new RectF(), new RectF() };

    /**
     * Hidden while a menu has the input (touches go to it then), or as the Touch Controls
     * setting says; opacity and haptics come from the settings too.
     * menuCapturing (v0.4, native state[4]) tells the two apart: only while a menu
     * owns the input does the view show the big menu A button + hint.
     */
    private boolean hidden = true;
    private boolean menuCapturing = false;
    private float opacity = 0.6f;
    private boolean haptics = true;
    // The big A button shown while a menu owns the input (v0.4): same spot as
    // the gameplay A, bigger (52dp radius), presses SOUTH = ACCEPT_MENU.
    private float menuACx, menuACy, menuARadius;
    private int menuAPointerId = -1;
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconAccent = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconViolet = new Paint(Paint.ANTI_ALIAS_FLAG);
    // 1.0 FINAL (v2): outline oscuro grueso para cada forma del icono, violeta
    // profundo para la ventana del cohete, y trazo fucsia grueso para anillos y
    // estelas (con su sub-trazo oscuro dibujado con iconOutline más ancho).
    private final Paint iconOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconDeep = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconLavender = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconAccentStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path iconPath = new Path();
    private long lastFrameTime = 0;
    private float menuPressAnim = 0;
    private final Paint hintBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final String MENU_HINT = "Toca «Start Game» en la pantalla o pulsa A para entrar";
    private final Runnable checkState = new Runnable() {
        @Override
        public void run() {
            float[] state = null;
            try {
                state = nativeGetState();
            } catch (UnsatisfiedLinkError e) {
                // The game's library isn't there.
            }
            if (state != null && state.length > 3 && state[3] > 0.5f && !deviceLostReported) {
                deviceLostReported = true;
                releaseAll();
                if (deviceLostListener != null) {
                    deviceLostListener.run();
                }
            }
            if (state != null) {
                boolean newHidden = state[0] < 0.5f;
                boolean newMenuCapturing = state.length > 4 && state[4] > 0.5f;
                boolean changed = newHidden != hidden || Math.abs(state[1] - opacity) > 0.01f
                    || newMenuCapturing != menuCapturing;
                haptics = state[2] > 0.5f;
                opacity = state[1];
                if (menuCapturing && !newMenuCapturing && menuAPointerId >= 0) {
                    // The menu closed while the menu A button was held: release it.
                    menuAPointerId = -1;
                    try {
                        nativeSetButton(BUTTON_SOUTH, false);
                    } catch (UnsatisfiedLinkError e) {
                        // The game's library isn't there.
                    }
                }
                menuCapturing = newMenuCapturing;
                if (newHidden != hidden) {
                    hidden = newHidden;
                    if (hidden) {
                        releaseAll();
                        if (editing) {
                            finishEditing();
                        }
                    }
                }
                if (changed) {
                    invalidate();
                }
            }
            postDelayed(this, 150);
        }
    };

    // The phone's gyro, in degrees turned around the screen's axes (x: tilting toward you,
    // y: turning left), for aiming in R-Look (look_aim.cpp).
    private final SensorManager sensors;
    private long lastGyroTime = 0;
    private final SensorEventListener gyroListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (lastGyroTime != 0) {
                float dt = (event.timestamp - lastGyroTime) * 1e-9f;
                if (dt > 0 && dt < 0.1f) {
                    // The sensor's axes are the phone's natural (portrait) ones: turn them to the
                    // landscape screen's.
                    float wx = event.values[0], wy = event.values[1];
                    float sx, sy;
                    if (getDisplay() != null && getDisplay().getRotation() == Surface.ROTATION_270) {
                        sx = -wy;
                        sy = wx;
                    } else {
                        sx = wy;
                        sy = -wx;
                    }
                    float toDegrees = (float) (180.0 / Math.PI) * dt;
                    try {
                        nativeAddGyro(sx * toDegrees, sy * toDegrees);
                    } catch (UnsatisfiedLinkError e) {
                        // The game's library isn't there.
                    }
                }
            }
            lastGyroTime = event.timestamp;
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    public TouchControlsView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        sensors = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
        stick = new Control("stick", Kind.STICK, "", 0, 0.15f, 0.68f, 64, SLATE, false);
        controls.add(stick);
        controls.add(new Control("z", Kind.TRIGGER, "Z", AXIS_TRIGGERLEFT, 0.07f, 0.36f, 30, SLATE, false));
        controls.add(new Control("l", Kind.BUTTON, "L", BUTTON_LEFTSHOULDER, 0.08f, 0.10f, 24, PURPLE_DARK, true));
        controls.add(new Control("r", Kind.TRIGGER, "R", AXIS_TRIGGERRIGHT, 0.92f, 0.10f, 24, PURPLE_DARK, true));
        controls.add(new Control("a", Kind.BUTTON, "A", BUTTON_SOUTH, 0.80f, 0.78f, 44, VIOLET, false));
        controls.add(new Control("b", Kind.BUTTON, "B", BUTTON_WEST, 0.70f, 0.64f, 30, FUCHSIA, false));
        float cx = 0.89f, cy = 0.44f, step = 0.075f;
        controls.add(new Control("c_left", Kind.C_BUTTON, "◀", 0, cx - step * 0.55f, cy, 21, LAVENDER, false));
        controls.add(new Control("c_right", Kind.C_BUTTON, "▶", 1, cx + step * 0.55f, cy, 21, LAVENDER, false));
        controls.add(new Control("c_up", Kind.C_BUTTON, "▲", 2, cx, cy - step * 1.2f, 21, LAVENDER, false));
        controls.add(new Control("c_down", Kind.C_BUTTON, "▼", 3, cx, cy + step * 1.2f, 21, LAVENDER, false));
        controls.add(new Control("start", Kind.BUTTON, "START", BUTTON_START, 0.44f, 0.90f, 22, ACCENT, true));
        controls.add(new Control("menu", Kind.BUTTON, "☰", BUTTON_BACK, 0.56f, 0.90f, 18, SLATE, true));
        loadLayout();

        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2 * density);
        watermark.setColor(0x59FFFFFF);
        watermark.setTextAlign(Paint.Align.CENTER);
        iconPaint.setColor(Color.WHITE);
        iconPaint.setStyle(Paint.Style.FILL);
        iconAccent.setColor(ACCENT);
        iconAccent.setStyle(Paint.Style.FILL);
        iconViolet.setColor(VIOLET);
        iconViolet.setStyle(Paint.Style.FILL);
        iconOutline.setColor(0xFF1E0B33);
        iconOutline.setStyle(Paint.Style.STROKE);
        iconOutline.setStrokeWidth(1.6f);
        iconOutline.setStrokeJoin(Paint.Join.ROUND);
        iconOutline.setStrokeCap(Paint.Cap.ROUND);
        iconDeep.setColor(PURPLE_DARK);
        iconDeep.setStyle(Paint.Style.FILL);
        iconLavender.setColor(LAVENDER);
        iconLavender.setStyle(Paint.Style.FILL);
        iconAccentStroke.setColor(ACCENT);
        iconAccentStroke.setStyle(Paint.Style.STROKE);
        iconAccentStroke.setStrokeWidth(2.8f);
        iconAccentStroke.setStrokeJoin(Paint.Join.ROUND);
        iconAccentStroke.setStrokeCap(Paint.Cap.ROUND);
        text.setColor(Color.WHITE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        setHapticFeedbackEnabled(true);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(checkState);
        resumeSensors();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(checkState);
        pauseSensors();
        super.onDetachedFromWindow();
    }

    /** GameActivity, when the game shows and goes away. */
    void resumeSensors() {
        Sensor gyro = sensors != null ? sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE) : null;
        if (gyro != null) {
            lastGyroTime = 0;
            sensors.registerListener(gyroListener, gyro, SensorManager.SENSOR_DELAY_GAME);
        }
    }

    void pauseSensors() {
        if (sensors != null) {
            sensors.unregisterListener(gyroListener);
        }
        rumble(0);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        place();
    }

    /** Pixel positions and sizes from the layout, and the edit button and toolbar. */
    private void place() {
        int w = getWidth(), h = getHeight();
        for (Control c : controls) {
            c.cx = c.fx * w;
            c.cy = c.fy * h;
            c.radius = c.radiusDp * density * c.scale;
        }
        float size = 34 * density;
        editButton.set(w / 2f - size / 2, 8 * density, w / 2f + size / 2, 8 * density + size);
        // v0.4: the menu A button, same corner as the gameplay A, bigger.
        menuACx = 0.88f * w;
        menuACy = 0.80f * h;
        menuARadius = 52 * density;
        saveButton.set(editButton.left - size - 12 * density, editButton.top, editButton.left - 12 * density, editButton.bottom);
        float toolWidth = 72 * density, toolHeight = 40 * density, gap = 10 * density;
        float left = w / 2f - (toolRects.length * toolWidth + (toolRects.length - 1) * gap) / 2;
        float top = h * 0.22f;
        for (int i = 0; i < toolRects.length; i++) {
            float x = left + i * (toolWidth + gap);
            toolRects[i].set(x, top, x + toolWidth, top + toolHeight);
        }
    }

    // Drawing.

    @Override
    protected void onDraw(Canvas canvas) {
        // Animación de pulsado (1.0-beta): cada botón avanza su pressAnim hacia
        // 1 al pulsar y vuelve a 0 al soltar (~90 ms); mientras algo se mueve se
        // pide otro frame, así la escala y el brillo se animan de verdad.
        long now = SystemClock.uptimeMillis();
        if (lastFrameTime == 0) {
            lastFrameTime = now;
        }
        float dt = Math.min(50, now - lastFrameTime);
        lastFrameTime = now;
        boolean animating = false;
        for (Control c : controls) {
            float target = c.pressed ? 1f : 0f;
            float next = c.pressAnim + clamp(target - c.pressAnim, -dt / 90f, dt / 90f);
            if (next != c.pressAnim) {
                c.pressAnim = next;
                animating = true;
            }
        }
        float menuTarget = menuAPointerId >= 0 ? 1f : 0f;
        float menuNext = menuPressAnim + clamp(menuTarget - menuPressAnim, -dt / 90f, dt / 90f);
        if (menuNext != menuPressAnim) {
            menuPressAnim = menuNext;
            animating = true;
        }
        if (animating) {
            postInvalidateOnAnimation();
        }
        if (hidden) {
            // Menus own the input here (launcher, title screen, game menus): the
            // watermark is the only thing this view draws, so it cannot cover the
            // HUD or the gameplay (those show with the controls, below).
            drawWatermark(canvas);
            if (menuCapturing) {
                // v0.4: the launcher shows no controls, and START does nothing
                // there (APPLY_MENU), so the user gets a hint plus a big A.
                drawMenuHint(canvas);
                drawMenuAButton(canvas);
            }
            return;
        }
        if (editing) {
            canvas.drawColor(0x66000000);
        }
        // The Opacity setting fades the controls (not while editing them).
        int layer = canvas.saveLayerAlpha(null, editing ? 255 : Math.round(255 * clamp(opacity, 0.05f, 1)));
        for (Control c : controls) {
            drawControl(canvas, c);
        }
        canvas.restoreToCount(layer);
        drawEditButton(canvas);
        if (editing) {
            drawToolbar(canvas);
        }
    }

    // 1.0 FINAL (v2): cada botón es un icono SVG original (cohete, planeta, rayo,
    // swoosh, flechas, play, barras) sobre fondo morado, con animación al pulsar:
    // crece ~10% y se enciende un halo. El icono ocupa más % del botón que en la
    // beta (1.32r redondo / 1.02r ancho) y la letra es más grande (0.34r) y con
    // sombra oscura, para que se lea sin dudar sobre el fondo morado. La letra
    // SE CONSERVA en A, B, Z, L, R y START: el juego pide «pulsa A/B/Z/L/R/START»
    // y solo la letra identifica el botón sin ambigüedad; el icono es el tema
    // visual, la letra es el identificador. C y menú no llevan letra: la flecha
    // (dirección) y las barras ya son el identificador, y el icono va centrado.
    private void drawControl(Canvas canvas, Control c) {
        boolean lit = c.pressed || (editing && c == selected);
        float anim = c.pressAnim;
        float scale = 1f + 0.10f * anim; // al pulsar crece; al soltar vuelve
        if (c.kind == Kind.STICK) {
            drawStick(canvas, c, anim);
            return;
        }
        float r = c.radius * scale;
        // Halo de brillo al pulsar (fucsia, crece con la animación).
        if (anim > 0.02f) {
            fill.setColor((ACCENT & 0x00FFFFFF) | ((int) (0x55 * anim) << 24));
            if (c.wide) {
                canvas.drawRoundRect(new RectF(c.cx - r * 1.6f, c.cy - r * 0.8f,
                    c.cx + r * 1.6f, c.cy + r * 0.8f), r * 0.6f, r * 0.6f, fill);
            } else {
                canvas.drawCircle(c.cx, c.cy, r * 1.18f, fill);
            }
        }
        fill.setColor((c.color & 0x00FFFFFF) | ((lit ? 0xE8 : 0xA0) << 24));
        stroke.setColor(editing && c == selected ? SELECT
            : (0x00FFFFFF | ((lit ? 0xF0 : 0xA0) << 24)));
        stroke.setStrokeWidth(2 * density);
        if (c.wide) {
            RectF rect = new RectF(c.cx - r * 1.6f, c.cy - r * 0.8f,
                c.cx + r * 1.6f, c.cy + r * 0.8f);
            canvas.drawRoundRect(rect, r * 0.6f, r * 0.6f, fill);
            canvas.drawRoundRect(rect, r * 0.6f, r * 0.6f, stroke);
        } else {
            canvas.drawCircle(c.cx, c.cy, r, fill);
            canvas.drawCircle(c.cx, c.cy, r, stroke);
        }
        // Icono centrado (caja 24x24 del SVG) + letra debajo, más grande y con
        // sombra oscura (v2). Sin letra, el icono va centrado en el botón.
        boolean hasLabel = !c.key.startsWith("c_") && !c.key.equals("menu");
        float iconSize = c.wide ? r * 1.02f : r * 1.32f;
        float iconCy = hasLabel ? (c.wide ? c.cy - r * 0.14f : c.cy - r * 0.16f) : c.cy;
        drawIcon(canvas, c.key, c.cx, iconCy, iconSize);
        if (hasLabel) {
            text.setTextSize(r * 0.34f);
            text.setColor(0xF2FFFFFF);
            text.setShadowLayer(2 * density, 0, 1 * density, 0x80000000);
            drawCentered(canvas, c.label, c.cx, c.cy + (c.wide ? r * 0.55f : r * 0.62f));
            text.clearShadowLayer();
            text.setColor(Color.WHITE);
        }
    }

    // El stick: anillo orbital con marcas de dirección y planeta central que sigue
    // al dedo; con deadzone del 5% (moveStick) los empujones mínimos no mueven nada.
    // 1.0 FINAL (v2): anillo exterior y órbita más gruesos, marcas N/E/S/O DENTRO
    // del anillo (en la beta lo cruzaban y se salían del botón), pomo más grande
    // (0.52r) con outline oscuro.
    private void drawStick(Canvas canvas, Control c, float anim) {
        float r = c.radius * (1f + 0.05f * anim);
        fill.setColor((c.color & 0x00FFFFFF) | 0x80000000);
        canvas.drawCircle(c.cx, c.cy, r, fill);
        stroke.setColor(0xC0FFFFFF);
        stroke.setStrokeWidth(3 * density);
        canvas.drawCircle(c.cx, c.cy, r, stroke);
        stroke.setColor(LAVENDER);
        stroke.setStrokeWidth(2.6f * density);
        canvas.drawCircle(c.cx, c.cy, r * 0.68f, stroke);
        // Marcas N/E/S/O en rosa orbital, dentro del anillo (0.84r..0.99r).
        stroke.setColor(ACCENT);
        stroke.setStrokeWidth(3.5f * density);
        float tickIn = r * 0.84f, tickOut = r * 0.99f;
        canvas.drawLine(c.cx, c.cy - tickOut, c.cx, c.cy - tickIn, stroke);
        canvas.drawLine(c.cx, c.cy + tickIn, c.cx, c.cy + tickOut, stroke);
        canvas.drawLine(c.cx - tickOut, c.cy, c.cx - tickIn, c.cy, stroke);
        canvas.drawLine(c.cx + tickIn, c.cy, c.cx + tickOut, c.cy, stroke);
        // Planeta central (el pomo): blanco con outline oscuro, núcleo violeta y
        // halo al moverse.
        float knobX = c.cx + stickX * r, knobY = c.cy + stickY * r;
        float moving = (float) Math.sqrt(stickX * stickX + stickY * stickY);
        if (moving > STICK_DEADZONE) {
            fill.setColor((ACCENT & 0x00FFFFFF) | 0x66000000);
            canvas.drawCircle(knobX, knobY, r * 0.58f, fill);
        }
        stroke.setColor(0xFF1E0B33);
        stroke.setStrokeWidth(2 * density);
        canvas.drawCircle(knobX, knobY, r * 0.52f, stroke);
        fill.setColor(0xF2FFFFFF);
        canvas.drawCircle(knobX, knobY, r * 0.52f, fill);
        fill.setColor(VIOLET);
        canvas.drawCircle(knobX - r * 0.08f, knobY - r * 0.08f, r * 0.17f, fill);
        if (editing && c == selected) {
            stroke.setColor(SELECT);
            stroke.setStrokeWidth(2.5f * density);
            canvas.drawCircle(c.cx, c.cy, r * 1.08f, stroke);
        }
    }

    // Iconos originales 1.0 FINAL (v2) — mismos trazados que
    // svg-sources/v2/ic_sssv_*_v2.svg y res/drawable/ic_sssv_*.xml, dibujados en
    // una caja de 24x24 centrada en (cx, cy) con tamaño size (diámetro de la caja).
    // Cada forma principal lleva primero su outline oscuro grueso (iconOutline,
    // 1.6 en caja de 24) y encima su relleno claro; los trazos de acento (anillo
    // de B, estelas, franjas C) se dibujan primero con iconOutline más ancho y
    // encima con su color. Coordenadas Canvas = coordenadas SVG − 12.
    private void drawIcon(Canvas canvas, String key, float cx, float cy, float size) {
        canvas.save();
        canvas.translate(cx, cy);
        float k = size / 24f;
        canvas.scale(k, k);
        iconPaint.setStyle(Paint.Style.FILL);
        iconAccent.setStyle(Paint.Style.FILL);
        iconViolet.setStyle(Paint.Style.FILL);
        iconDeep.setStyle(Paint.Style.FILL);
        iconLavender.setStyle(Paint.Style.FILL);
        iconOutline.setStyle(Paint.Style.STROKE);
        iconOutline.setStrokeWidth(1.6f);
        iconOutline.setStrokeJoin(Paint.Join.ROUND);
        iconOutline.setStrokeCap(Paint.Cap.ROUND);
        iconAccentStroke.setStyle(Paint.Style.STROKE);
        iconAccentStroke.setStrokeWidth(2.8f);
        switch (key) {
            case "a": { // cohete despegando, grande y con outline
                iconPath.reset();
                iconPath.moveTo(0, -10);
                iconPath.cubicTo(3.2f, -7.4f, 4.4f, -3.8f, 4.4f, -0.4f);
                iconPath.lineTo(4.4f, 2.2f);
                iconPath.lineTo(-4.4f, 2.2f);
                iconPath.lineTo(-4.4f, -0.4f);
                iconPath.cubicTo(-4.4f, -3.8f, -3.2f, -7.4f, 0, -10);
                iconPath.close();
                canvas.drawPath(iconPath, iconOutline);
                canvas.drawPath(iconPath, iconPaint);
                canvas.drawCircle(0, -2.4f, 2.5f, iconDeep);
                iconPath.reset();
                iconPath.moveTo(-4.4f, 0.6f);
                iconPath.lineTo(-7.8f, 6.8f);
                iconPath.lineTo(-4.4f, 5.6f);
                iconPath.close();
                canvas.drawPath(iconPath, iconOutline);
                canvas.drawPath(iconPath, iconLavender);
                // Aleta derecha: mismo trazado con relleno lavanda.
                iconPath.reset();
                iconPath.moveTo(4.4f, 0.6f);
                iconPath.lineTo(7.8f, 6.8f);
                iconPath.lineTo(4.4f, 5.6f);
                iconPath.close();
                canvas.drawPath(iconPath, iconOutline);
                canvas.drawPath(iconPath, iconLavender);
                iconPath.reset();
                iconPath.moveTo(-2, 3.6f);
                iconPath.lineTo(2, 3.6f);
                iconPath.lineTo(1.3f, 7.6f);
                iconPath.lineTo(0, 10);
                iconPath.lineTo(-1.3f, 7.6f);
                iconPath.close();
                canvas.drawPath(iconPath, iconOutline);
                canvas.drawPath(iconPath, iconAccent);
                break;
            }
            case "b": { // planeta con anillo: arco trasero, planeta, arco delantero
                canvas.save();
                canvas.rotate(-18);
                iconPath.reset();
                iconPath.addArc(new RectF(-10.5f, -3.6f, 10.5f, 3.6f), 180, 180);
                iconOutline.setStrokeWidth(4.4f);
                canvas.drawPath(iconPath, iconOutline);
                canvas.drawPath(iconPath, iconAccentStroke);
                canvas.restore();
                iconOutline.setStrokeWidth(1.6f);
                canvas.drawCircle(0, 0, 7.2f, iconOutline);
                canvas.drawCircle(0, 0, 7.2f, iconPaint);
                canvas.drawCircle(-2.7f, -2.7f, 2.1f, iconViolet);
                canvas.drawCircle(2.6f, 2.2f, 1.5f, iconAccent);
                canvas.save();
                canvas.rotate(-18);
                iconPath.reset();
                iconPath.addArc(new RectF(-10.5f, -3.6f, 10.5f, 3.6f), 180, -180);
                iconOutline.setStrokeWidth(4.4f);
                canvas.drawPath(iconPath, iconOutline);
                canvas.drawPath(iconPath, iconAccentStroke);
                canvas.restore();
                iconOutline.setStrokeWidth(1.6f);
                break;
            }
            case "z": { // rayo en zigzag, grueso, con banda fucsia arriba
                iconPath.reset();
                iconPath.moveTo(3, -10);
                iconPath.lineTo(-5, -10);
                iconPath.lineTo(0, -2);
                iconPath.lineTo(-5.5f, -2);
                iconPath.lineTo(-1.5f, 10);
                iconPath.lineTo(-0.2f, 2.5f);
                iconPath.lineTo(5.5f, -3.5f);
                iconPath.lineTo(0.3f, -3.5f);
                iconPath.close();
                canvas.drawPath(iconPath, iconOutline);
                canvas.drawPath(iconPath, iconPaint);
                iconPath.reset();
                iconPath.moveTo(-5, -10);
                iconPath.lineTo(3, -10);
                iconPath.lineTo(1.5f, -6.5f);
                iconPath.lineTo(-2.8f, -6.5f);
                iconPath.close();
                canvas.drawPath(iconPath, iconAccent);
                break;
            }
            case "l": // swoosh orbital izquierdo (trazo grueso + estela)
            case "r": { // swoosh orbital derecho (espejo)
                float dir = key.equals("l") ? 1f : -1f;
                iconOutline.setStrokeWidth(7f);
                iconPath.reset();
                iconPath.moveTo(-8.5f * dir, 4);
                iconPath.cubicTo(-4 * dir, -1.5f, 1.5f * dir, -5.5f, 8.5f * dir, -7.5f);
                canvas.drawPath(iconPath, iconOutline);
                stroke.setColor(Color.WHITE);
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(4.6f);
                stroke.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawPath(iconPath, stroke);
                iconOutline.setStrokeWidth(5f);
                iconPath.reset();
                iconPath.moveTo(-6.5f * dir, 8.5f);
                iconPath.cubicTo(-2 * dir, 5.5f, 3 * dir, 3.5f, 7.5f * dir, 2.8f);
                canvas.drawPath(iconPath, iconOutline);
                canvas.drawPath(iconPath, iconAccentStroke);
                iconOutline.setStrokeWidth(1.6f);
                break;
            }
            case "start": { // play dentro de anillo orbital sólido y grueso
                iconOutline.setStrokeWidth(4.2f);
                canvas.drawCircle(0, 0, 9.3f, iconOutline);
                iconOutline.setStrokeWidth(1.6f);
                stroke.setColor(Color.WHITE);
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(2.6f);
                canvas.drawCircle(0, 0, 9.3f, stroke);
                iconPath.reset();
                iconPath.moveTo(-1.5f, -4.5f);
                iconPath.lineTo(-1.5f, 4.5f);
                iconPath.lineTo(6, 0);
                iconPath.close();
                canvas.drawPath(iconPath, iconOutline);
                canvas.drawPath(iconPath, iconPaint);
                break;
            }
            case "menu": { // tres barras de acoplamiento, gruesas
                RectF bar = new RectF(-8, -7.4f, 8, -4);
                canvas.drawRoundRect(bar, 1.7f, 1.7f, iconOutline);
                canvas.drawRoundRect(bar, 1.7f, 1.7f, iconPaint);
                bar.set(-5, -1.7f, 5, 1.7f);
                canvas.drawRoundRect(bar, 1.7f, 1.7f, iconOutline);
                canvas.drawRoundRect(bar, 1.7f, 1.7f, iconAccent);
                bar.set(-8, 4, 8, 7.4f);
                canvas.drawRoundRect(bar, 1.7f, 1.7f, iconOutline);
                canvas.drawRoundRect(bar, 1.7f, 1.7f, iconPaint);
                break;
            }
            case "c_up":
            case "c_down":
            case "c_left":
            case "c_right": { // flecha de nave grande con franja fucsia en la cola
                iconPath.reset();
                if (key.equals("c_up")) {
                    iconPath.moveTo(0, -9.5f);
                    iconPath.lineTo(9.5f, 2.5f);
                    iconPath.lineTo(4.5f, 2.5f);
                    iconPath.lineTo(4.5f, 9.5f);
                    iconPath.lineTo(-4.5f, 9.5f);
                    iconPath.lineTo(-4.5f, 2.5f);
                    iconPath.lineTo(-9.5f, 2.5f);
                } else if (key.equals("c_down")) {
                    iconPath.moveTo(0, 9.5f);
                    iconPath.lineTo(-9.5f, -2.5f);
                    iconPath.lineTo(-4.5f, -2.5f);
                    iconPath.lineTo(-4.5f, -9.5f);
                    iconPath.lineTo(4.5f, -9.5f);
                    iconPath.lineTo(4.5f, -2.5f);
                    iconPath.lineTo(9.5f, -2.5f);
                } else if (key.equals("c_left")) {
                    iconPath.moveTo(-9.5f, 0);
                    iconPath.lineTo(2.5f, -9.5f);
                    iconPath.lineTo(2.5f, -4.5f);
                    iconPath.lineTo(9.5f, -4.5f);
                    iconPath.lineTo(9.5f, 4.5f);
                    iconPath.lineTo(2.5f, 4.5f);
                    iconPath.lineTo(2.5f, 9.5f);
                } else {
                    iconPath.moveTo(9.5f, 0);
                    iconPath.lineTo(-2.5f, -9.5f);
                    iconPath.lineTo(-2.5f, -4.5f);
                    iconPath.lineTo(-9.5f, -4.5f);
                    iconPath.lineTo(-9.5f, 4.5f);
                    iconPath.lineTo(-2.5f, 4.5f);
                    iconPath.lineTo(-2.5f, 9.5f);
                }
                iconPath.close();
                canvas.drawPath(iconPath, iconOutline);
                canvas.drawPath(iconPath, iconPaint);
                iconOutline.setStrokeWidth(4.2f);
                iconPath.reset();
                if (key.equals("c_up")) {
                    iconPath.moveTo(-3.5f, 6.3f);
                    iconPath.lineTo(3.5f, 6.3f);
                } else if (key.equals("c_down")) {
                    iconPath.moveTo(-3.5f, -6.3f);
                    iconPath.lineTo(3.5f, -6.3f);
                } else if (key.equals("c_left")) {
                    iconPath.moveTo(6.3f, -3.5f);
                    iconPath.lineTo(6.3f, 3.5f);
                } else {
                    iconPath.moveTo(-6.3f, -3.5f);
                    iconPath.lineTo(-6.3f, 3.5f);
                }
                canvas.drawPath(iconPath, iconOutline);
                iconAccentStroke.setStrokeWidth(2.6f);
                canvas.drawPath(iconPath, iconAccentStroke);
                iconAccentStroke.setStrokeWidth(2.8f);
                iconOutline.setStrokeWidth(1.6f);
                break;
            }
            default:
                break;
        }
        canvas.restore();
    }

    // Lápiz (editor ✎) y disquete (copias 💾) como iconos dibujados, no emoji.
    // 1.0 FINAL (v2): lápiz y disquete más grandes, con outline oscuro, y el
    // disquete con su línea blanca en la etiqueta (en la beta el Canvas la omitía).
    private void drawPencilIcon(Canvas canvas, float cx, float cy, float size) {
        canvas.save();
        canvas.translate(cx, cy);
        canvas.scale(size / 24f, size / 24f);
        iconOutline.setStyle(Paint.Style.STROKE);
        iconOutline.setStrokeWidth(1.6f);
        iconPath.reset();
        iconPath.moveTo(4.8f, -9.2f);
        iconPath.lineTo(9.2f, -4.8f);
        iconPath.lineTo(-2.8f, 7.2f);
        iconPath.lineTo(-7.2f, 7.2f);
        iconPath.lineTo(-7.2f, 2.8f);
        iconPath.close();
        canvas.drawPath(iconPath, iconOutline);
        canvas.drawPath(iconPath, iconPaint);
        iconViolet.setStyle(Paint.Style.STROKE);
        iconViolet.setStrokeWidth(2.2f);
        iconViolet.setStrokeCap(Paint.Cap.ROUND);
        iconPath.reset();
        iconPath.moveTo(2.8f, -7.2f);
        iconPath.lineTo(7.2f, -2.8f);
        canvas.drawPath(iconPath, iconViolet);
        iconViolet.setStyle(Paint.Style.FILL);
        iconPath.reset();
        iconPath.moveTo(-7.2f, 7.2f);
        iconPath.lineTo(-4.4f, 4.4f);
        iconPath.lineTo(-2.8f, 6f);
        iconPath.lineTo(-5.6f, 8.8f);
        iconPath.close();
        canvas.drawPath(iconPath, iconAccent);
        canvas.restore();
    }

    private void drawFloppyIcon(Canvas canvas, float cx, float cy, float size) {
        canvas.save();
        canvas.translate(cx, cy);
        canvas.scale(size / 24f, size / 24f);
        iconOutline.setStyle(Paint.Style.STROKE);
        iconOutline.setStrokeWidth(1.6f);
        iconPath.reset();
        iconPath.moveTo(-7, -9.5f);
        iconPath.lineTo(4, -9.5f);
        iconPath.lineTo(7.5f, -6);
        iconPath.lineTo(7.5f, 9.5f);
        iconPath.lineTo(-7, 9.5f);
        iconPath.close();
        canvas.drawPath(iconPath, iconOutline);
        canvas.drawPath(iconPath, iconPaint);
        iconViolet.setStyle(Paint.Style.FILL);
        canvas.drawRect(new RectF(-4f, -9.5f, 3f, -4f), iconViolet);
        canvas.drawRect(new RectF(-4f, 1f, 4f, 7.5f), iconViolet);
        stroke.setColor(Color.WHITE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.8f);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(-2, 3.8f, 2, 3.8f, stroke);
        canvas.restore();
    }

    private void drawEditButton(Canvas canvas) {
        stroke.setColor(0x90FFFFFF);
        stroke.setStrokeWidth(2 * density);
        fill.setColor(editing ? 0xC08B5CF6 : 0x558B7BB8);
        canvas.drawRoundRect(editButton, 10 * density, 10 * density, fill);
        canvas.drawRoundRect(editButton, 10 * density, 10 * density, stroke);
        drawPencilIcon(canvas, editButton.centerX(), editButton.centerY(), editButton.height() * 0.78f);
        if (!editing) {
            fill.setColor(0x558B7BB8);
            canvas.drawRoundRect(saveButton, 10 * density, 10 * density, fill);
            canvas.drawRoundRect(saveButton, 10 * density, 10 * density, stroke);
            drawFloppyIcon(canvas, saveButton.centerX(), saveButton.centerY(), saveButton.height() * 0.78f);
        }
    }

    private void drawToolbar(Canvas canvas) {
        text.setTextSize(15 * density);
        String hint = selected == null
            ? "Arrastra un botón para moverlo. Tócalo para cambiar su tamaño."
            : "Tamaño: " + Math.round(selected.scale * 100) + "%";
        drawCentered(canvas, hint, getWidth() / 2f, toolRects[0].top - 16 * density);
        for (int i = 0; i < toolRects.length; i++) {
            boolean enabled = i >= 2 || selected != null;
            fill.setColor(i == 3 ? 0xD08B5CF6 : (enabled ? 0xB02A1650 : 0x602A1650));
            stroke.setColor(0xA0FFFFFF);
            stroke.setStrokeWidth(2 * density);
            canvas.drawRoundRect(toolRects[i], 10 * density, 10 * density, fill);
            canvas.drawRoundRect(toolRects[i], 10 * density, 10 * density, stroke);
            text.setTextSize((i < 2 ? 22 : 15) * density);
            drawCentered(canvas, toolLabels[i], toolRects[i].centerX(), toolRects[i].centerY());
        }
    }

    private void drawCentered(Canvas canvas, String label, float x, float y) {
        canvas.drawText(label, x, y - (text.descent() + text.ascent()) / 2, text);
    }

    /**
     * Marca de agua discreta "Cristhian Tey" (pedido SSSV v0.1; no existe en el donante).
     * Dónde: abajo en el centro de la pantalla (x = mitad del ancho, y = alto - 16dp),
     * letra de 12sp, blanca al ~35% de opacidad, sin fondo ni sombra. Cuándo: solo desde
     * onDraw() cuando los controles están ocultos, es decir, mientras un menú tiene el
     * input (launcher RmlUi, pantalla de título, menús del juego). Durante el gameplay
     * (controles visibles) no se dibuja nada de esto, así que nunca tapa el HUD ni el
     * gameplay. Caveat: si la pantalla de título resultara contar como gameplay (los
     * controles visibles, nativeGetState()[0] = 1), la marca no aparecería ahí; el
     * fallback es mover la llamada a drawWatermark() detrás del `if (hidden)` de
     * onDraw() para dibujarla siempre, con la misma posición y opacidad.
     */
    private void drawMenuAButton(Canvas canvas) {
        boolean lit = menuAPointerId >= 0;
        float r = menuARadius * (1f + 0.10f * menuPressAnim);
        if (menuPressAnim > 0.02f) {
            fill.setColor((ACCENT & 0x00FFFFFF) | ((int) (0x55 * menuPressAnim) << 24));
            canvas.drawCircle(menuACx, menuACy, r * 1.18f, fill);
        }
        fill.setColor((VIOLET & 0x00FFFFFF) | ((lit ? 0xE8 : 0xB8) << 24));
        stroke.setColor(0xE0FFFFFF);
        stroke.setStrokeWidth(2 * density);
        canvas.drawCircle(menuACx, menuACy, r, fill);
        canvas.drawCircle(menuACx, menuACy, r, stroke);
        // 1.0 FINAL (v2): mismo icono grande y letra grande con sombra que en el juego.
        drawIcon(canvas, "a", menuACx, menuACy - r * 0.16f, r * 1.32f);
        text.setTextSize(r * 0.34f);
        text.setColor(0xF2FFFFFF);
        text.setShadowLayer(2 * density, 0, 1 * density, 0x80000000);
        drawCentered(canvas, "A", menuACx, menuACy + r * 0.62f);
        text.clearShadowLayer();
        text.setColor(Color.WHITE);
    }

    private void drawMenuHint(Canvas canvas) {
        text.setTextSize(16 * density);
        float padX = 14 * density, padY = 8 * density;
        float textWidth = text.measureText(MENU_HINT);
        float cx = getWidth() / 2f;
        float top = 10 * density;
        RectF bg = new RectF(cx - textWidth / 2 - padX, top,
            cx + textWidth / 2 + padX, top + 16 * density + padY * 2);
        hintBg.setColor(0xCC202020);
        canvas.drawRoundRect(bg, 10 * density, 10 * density, hintBg);
        drawCentered(canvas, MENU_HINT, cx, bg.centerY());
    }

    private void drawWatermark(Canvas canvas) {
        watermark.setTextSize(12 * density);
        float y = getHeight() - 16 * density;
        canvas.drawText(WATERMARK_TEXT, getWidth() / 2f,
            y - (watermark.descent() + watermark.ascent()) / 2, watermark);
    }

    // Touch.

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (hidden) {
            // v0.4: while a menu owns the input, only the big A button is
            // ours; every other touch passes through to the menu (tap
            // "Start Game"). When no menu owns the input (controls hidden by
            // setting or a physical controller), nothing is ours either.
            if (!menuCapturing) {
                return false;
            }
            int action = event.getActionMasked();
            int index = event.getActionIndex();
            int pointerId = event.getPointerId(index);
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN: {
                    if (menuAPointerId < 0 && menuAHit(event.getX(index), event.getY(index))) {
                        menuAPointerId = pointerId;
                        try {
                            nativeSetButton(BUTTON_SOUTH, true);
                        } catch (UnsatisfiedLinkError e) {
                            // The game's library isn't there.
                        }
                        if (haptics) {
                            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        }
                        invalidate();
                        return true;
                    }
                    return false;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (pointerId == menuAPointerId) {
                        menuAPointerId = -1;
                        try {
                            nativeSetButton(BUTTON_SOUTH, false);
                        } catch (UnsatisfiedLinkError e) {
                            // The game's library isn't there.
                        }
                        invalidate();
                        return true;
                    }
                    return false;
                }
                default:
                    return false;
            }
        }
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        if (action == MotionEvent.ACTION_DOWN && !editing && saveButton.contains(event.getX(), event.getY())) {
            releaseAll();
            if (saveListener != null) {
                saveListener.run();
            }
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN && editButton.contains(event.getX(), event.getY())) {
            if (editing) {
                finishEditing();
            } else {
                startEditing();
            }
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            invalidate();
            return true;
        }
        if (editing) {
            onEditTouch(event, action, index);
            invalidate();
            return true;
        }
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                Control c = find(event.getX(index), event.getY(index));
                if (c == null) {
                    // Nothing here: the first touch goes to the game's window instead.
                    return action != MotionEvent.ACTION_DOWN;
                }
                // The menu button opens the pause menu rather than the game's desktop menu.
                if (c.kind == Kind.BUTTON && c.id == BUTTON_BACK && menuListener != null) {
                    releaseAll();
                    menuListener.run();
                    if (haptics) {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    }
                    return true;
                }
                pointers.put(event.getPointerId(index), c);
                press(c, true);
                if (c == stick) {
                    moveStick(event.getX(index), event.getY(index));
                }
                if (haptics) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < event.getPointerCount(); i++) {
                    if (pointers.get(event.getPointerId(i)) == stick) {
                        moveStick(event.getX(i), event.getY(i));
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                Control c = pointers.remove(event.getPointerId(index));
                if (c != null) {
                    release(c);
                }
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                releaseAll();
                break;
        }
        invalidate();
        return true;
    }

    private void onEditTouch(MotionEvent event, int action, int index) {
        float x = event.getX(index), y = event.getY(index);
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                for (int i = 0; i < toolRects.length; i++) {
                    if (toolRects[i].contains(x, y)) {
                        onTool(i);
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        return;
                    }
                }
                Control c = find(x, y);
                selected = c;
                if (c != null) {
                    dragPointer = event.getPointerId(index);
                    dragOffsetX = c.cx - x;
                    dragOffsetY = c.cy - y;
                }
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                if (selected == null || dragPointer < 0) {
                    break;
                }
                int i = event.findPointerIndex(dragPointer);
                if (i < 0) {
                    break;
                }
                float w = getWidth(), h = getHeight();
                selected.fx = clamp((event.getX(i) + dragOffsetX) / w, 0.02f, 0.98f);
                selected.fy = clamp((event.getY(i) + dragOffsetY) / h, 0.02f, 0.98f);
                place();
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragPointer = -1;
                break;
        }
    }

    private void onTool(int tool) {
        switch (tool) {
            case 0:
            case 1:
                if (selected != null) {
                    float delta = tool == 0 ? -SCALE_STEP : SCALE_STEP;
                    selected.scale = clamp(Math.round((selected.scale + delta) * 10) / 10f, MIN_SCALE, MAX_SCALE);
                    place();
                }
                break;
            case 2:
                for (Control c : controls) {
                    c.fx = c.defaultX;
                    c.fy = c.defaultY;
                    c.scale = 1;
                }
                place();
                break;
            case 3:
                finishEditing();
                break;
        }
    }

    void startEditing() {
        releaseAll();
        editing = true;
        selected = null;
    }

    /** The game's desktop menu (controller and keyboard remapping): a press of Back. */
    void pressMenuButton() {
        nativeSetButton(BUTTON_BACK, true);
        postDelayed(() -> nativeSetButton(BUTTON_BACK, false), 120);
    }

    private void finishEditing() {
        editing = false;
        selected = null;
        dragPointer = -1;
        saveLayout();
    }

    private boolean menuAHit(float x, float y) {
        float dx = x - menuACx, dy = y - menuACy;
        float r = menuARadius * 1.15f;
        return dx * dx + dy * dy <= r * r;
    }

    private Control find(float x, float y) {
        // The stick takes touches a little beyond its ring, the buttons a little beyond theirs.
        for (Control c : controls) {
            if (c != stick && c.hit(x, y, 1.25f)) {
                return c;
            }
        }
        return stick.hit(x, y, 1.5f) ? stick : null;
    }

    // The virtual controller.

    private void releaseAll() {
        for (Control c : pointers.values()) {
            release(c);
        }
        pointers.clear();
    }

    private void release(Control c) {
        press(c, false);
        if (c == stick) {
            stickX = stickY = 0;
            nativeSetAxis(AXIS_LEFTX, 0);
            nativeSetAxis(AXIS_LEFTY, 0);
        }
    }

    private void press(Control c, boolean pressed) {
        c.pressed = pressed;
        switch (c.kind) {
            case BUTTON:
                nativeSetButton(c.id, pressed);
                break;
            case TRIGGER:
                nativeSetAxis(c.id, pressed ? AXIS_MAX : 0);
                break;
            case C_BUTTON:
                updateCButtons();
                break;
            case STICK:
                break;
        }
    }

    /** The C buttons are the right stick's directions. */
    private void updateCButtons() {
        int x = 0, y = 0;
        for (Control c : controls) {
            if (c.kind == Kind.C_BUTTON && c.pressed) {
                switch (c.id) {
                    case 0: x -= AXIS_MAX; break;
                    case 1: x += AXIS_MAX; break;
                    case 2: y -= AXIS_MAX; break;
                    case 3: y += AXIS_MAX; break;
                }
            }
        }
        nativeSetAxis(AXIS_RIGHTX, (int) clamp(x, -AXIS_MAX, AXIS_MAX));
        nativeSetAxis(AXIS_RIGHTY, (int) clamp(y, -AXIS_MAX, AXIS_MAX));
    }

    private void moveStick(float x, float y) {
        float dx = (x - stick.cx) / stick.radius, dy = (y - stick.cy) / stick.radius;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length > 1) {
            dx /= length;
            dy /= length;
            length = 1;
        }
        if (length < STICK_DEADZONE) {
            // Deadzone del 5% (v0.4): empujones mínimos no mueven al personaje.
            dx = 0;
            dy = 0;
        }
        stickX = dx;
        stickY = dy;
        nativeSetAxis(AXIS_LEFTX, Math.round(dx * AXIS_MAX));
        nativeSetAxis(AXIS_LEFTY, Math.round(dy * AXIS_MAX));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    // touch_layout.json: { "a": { "x": 0.8, "y": 0.78, "scale": 1.0 }, ... }

    private static File layoutFile() {
        return new File(MainActivity.gameFolder(), "touch_layout.json");
    }

    private void loadLayout() {
        File file = layoutFile();
        if (!file.isFile()) {
            return;
        }
        try (InputStream in = new FileInputStream(file)) {
            JSONObject json = new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            for (Control c : controls) {
                JSONObject entry = json.optJSONObject(c.key);
                if (entry != null) {
                    c.fx = clamp((float) entry.optDouble("x", c.defaultX), 0.02f, 0.98f);
                    c.fy = clamp((float) entry.optDouble("y", c.defaultY), 0.02f, 0.98f);
                    c.scale = clamp((float) entry.optDouble("scale", 1), MIN_SCALE, MAX_SCALE);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Couldn't read " + file, e);
        }
    }

    private void saveLayout() {
        File file = layoutFile();
        try {
            JSONObject json = new JSONObject();
            for (Control c : controls) {
                JSONObject entry = new JSONObject();
                entry.put("x", c.fx);
                entry.put("y", c.fy);
                entry.put("scale", c.scale);
                json.put(c.key, entry);
            }
            try (OutputStream out = new FileOutputStream(file)) {
                out.write(json.toString(2).getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            Log.w(TAG, "Couldn't write " + file, e);
        }
    }
}
