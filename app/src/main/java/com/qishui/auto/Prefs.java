package com.qishui.auto;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    public static volatile boolean enableSkip = false;
    public static volatile boolean muteOnStart = true;
    public static volatile boolean useOcr = true;

    private static final String NAME = "qishui_cfg";
    private static final String KEY_SAVED_VOL = "saved_volume";

    public static synchronized void load(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
        enableSkip = sp.getBoolean("enable_skip", false);
        muteOnStart = sp.getBoolean("mute_on_start", true);
        useOcr = sp.getBoolean("use_ocr", true);
    }

    public static synchronized void save(Context ctx) {
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit()
                .putBoolean("enable_skip", enableSkip)
                .putBoolean("mute_on_start", muteOnStart)
                .putBoolean("use_ocr", useOcr)
                .apply();
    }

    public static void saveVolume(Context ctx, int v) {
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().putInt(KEY_SAVED_VOL, v).apply();
    }

    public static int getSavedVolume(Context ctx) {
        return ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).getInt(KEY_SAVED_VOL, -1);
    }

    public static void clearSavedVolume(Context ctx) {
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().remove(KEY_SAVED_VOL).apply();
    }
}
