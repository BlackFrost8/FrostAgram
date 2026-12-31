package com.frostagram.extension;

import android.animation.ValueAnimator;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.Surface;
import android.view.View;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Listens to how the phone is held, moved and turned, for the cellar's {@link Sway}. Only while a cellar is being drawn:
 * a second after the last frame of it the sensors are let go of. Nothing of it is kept.
 */
final class PhoneMotion implements SensorEventListener {

    /** How many steps its strength has, and the one in which things move as they would. */
    static final int STRENGTHS = 19;
    private static final int NATURAL = 9;
    private static final String MOVES = "cellar_motion", STRENGTH = "cellar_motion_strength";
    private static final long GONE_MS = 1000L;

    private static final Sway SWAY = new Sway();
    /** Who draws it, and when they last did. */
    private static final Map<View, Long> VIEWS = new WeakHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static PhoneMotion sListening;
    /** This phone has nothing that could tell. */
    private static boolean sNothing;

    private final SensorManager sensors;
    private int rotation;
    private long felt;

    private PhoneMotion(SensorManager sensors) {
        this.sensors = sensors;
    }

    // --- The setting -----------------------------------------------------------------------------------

    static boolean isEnabled() {
        return Config.getBlocked(MOVES, true);
    }

    static void enable(boolean on) {
        Config.putBoolean(MOVES, on);
        CellarScene.redraw();
        if (!on) return;
        setStrength(strength(), false);
        nudge();
    }

    static int strength() {
        try {
            return Math.max(0, Math.min(STRENGTHS, Integer.parseInt(Config.getString(STRENGTH, ""))));
        } catch (NumberFormatException e) {
            return NATURAL;
        }
    }

    /** @param keep whether it is let go of there, or still on its way */
    static void setStrength(int strength, boolean keep) {
        SWAY.strength = (1 + strength) / 10f;
        if (keep) Config.putString(STRENGTH, String.valueOf(strength));
    }

    // --- For who draws it --------------------------------------------------------------------------------

    /** What moves the cellar, or null when nothing should. */
    static Sway sway() {
        return isEnabled() && ValueAnimator.areAnimatorsEnabled() ? SWAY : null;
    }

    /** This one draws it now. */
    static void keep(View view) {
        long now = SystemClock.uptimeMillis();
        VIEWS.put(view, now);
        if (sListening == null && !sNothing) listen(view.getContext());
        if (sListening != null) {
            Display display = view.getDisplay();
            sListening.rotation = display == null ? Surface.ROTATION_0 : display.getRotation();
        }
        SWAY.go(now);
        SWAY.drawn();
    }

    /** Whether the next frame would look the same. */
    static boolean isCalm() {
        return SWAY.isCalm();
    }

    static void nudge() {
        SWAY.nudge();
        for (View view : VIEWS.keySet()) if (view != null) view.invalidate();
    }

    // --- Listening ---------------------------------------------------------------------------------------

    private static void listen(Context context) {
        SensorManager sensors = (SensorManager) context.getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
        Sensor pull = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (pull == null) {
            sNothing = true;
            return;
        }
        setStrength(strength(), false);
        sListening = new PhoneMotion(sensors);
        sensors.registerListener(sListening, pull, SensorManager.SENSOR_DELAY_GAME, MAIN);
        Sensor turns = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if (turns != null) sensors.registerListener(sListening, turns, SensorManager.SENSOR_DELAY_GAME, MAIN);
        MAIN.postDelayed(PhoneMotion::check, GONE_MS);
    }

    /** Whether anybody still draws it. */
    private static void check() {
        if (sListening == null) return;
        long now = SystemClock.uptimeMillis();
        VIEWS.values().removeIf(last -> now - last > GONE_MS);
        if (!VIEWS.isEmpty()) {
            MAIN.postDelayed(PhoneMotion::check, GONE_MS);
            return;
        }
        sListening.sensors.unregisterListener(sListening);
        sListening = null;
        SWAY.still();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        float x = event.values[0], y = event.values[1];
        // The sensors go by the way the phone is made, not by the way it is held.
        float across = rotation == Surface.ROTATION_90 ? -y : rotation == Surface.ROTATION_180 ? -x : rotation == Surface.ROTATION_270 ? y : x;
        float up = rotation == Surface.ROTATION_90 ? x : rotation == Surface.ROTATION_180 ? -y : rotation == Surface.ROTATION_270 ? -x : y;
        if (event.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
            SWAY.turned(across, up, event.values[2]);
            return;
        }
        SWAY.felt(across, up, event.values[2], felt == 0 ? 0f : (event.timestamp - felt) / 1e9f);
        felt = event.timestamp;
        SWAY.go(SystemClock.uptimeMillis());
        if (SWAY.hasMoved()) for (View view : VIEWS.keySet()) if (view != null) view.invalidate();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
