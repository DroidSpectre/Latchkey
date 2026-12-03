package io.latchkey.bridge;

import android.content.Context;
import android.content.SharedPreferences;

final class ThemePalette {
    static final int[] COLORS = {
            android.graphics.Color.rgb(45, 212, 191),
            android.graphics.Color.rgb(155, 124, 255),
            android.graphics.Color.rgb(251, 191, 36),
            android.graphics.Color.rgb(96, 165, 250),
            android.graphics.Color.rgb(251, 113, 133)
    };
    static final int[] DEEP = {
            android.graphics.Color.rgb(13, 148, 136),
            android.graphics.Color.rgb(76, 53, 132),
            android.graphics.Color.rgb(180, 83, 9),
            android.graphics.Color.rgb(29, 78, 216),
            android.graphics.Color.rgb(190, 18, 60)
    };
    static final String[] NAMES = {"Teal", "Purple", "Amber", "Blue", "Rose"};

    private static final String PREFS = "latchkey_ui";
    private static final String KEY_PRIMARY = "primary_color";
    private static final String KEY_SECONDARY = "secondary_color";

    private ThemePalette() {
    }

    static int currentPrimary(Context context) {
        return clamp(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_PRIMARY, 0));
    }

    static int currentSecondary(Context context) {
        return clamp(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_SECONDARY, 1));
    }

    static void applySaved(Context context) {
        apply(context, currentPrimary(context), currentSecondary(context));
    }

    static void apply(Context context, int primary, int secondary) {
        Ui.TEAL = primary(primary);
        Ui.TEAL_DEEP = primaryDeep(primary);
        Ui.VIOLET = secondary(secondary);
        Ui.VIOLET_DEEP = secondaryDeep(secondary);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY_PRIMARY, primary).putInt(KEY_SECONDARY, secondary).apply();
    }

    static int primary(int index) {
        return COLORS[clamp(index)];
    }

    static int primaryDeep(int index) {
        return DEEP[clamp(index)];
    }

    static int secondary(int index) {
        return COLORS[clamp(index)];
    }

    static int secondaryDeep(int index) {
        return DEEP[clamp(index)];
    }

    static String label(int index) {
        return NAMES[clamp(index)];
    }

    private static int clamp(int index) {
        return index >= 0 && index < COLORS.length ? index : 0;
    }
}
