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
    static final int STYLE_CLASSIC = 0;
    static final int STYLE_SOFT = 1;
    static final int STYLE_RETRO = 2;
    static final String[] STYLE_NAMES = {"Classic", "Textured / Soft", "MonoChrome / Retro"};

    private static final String PREFS = "latchkey_ui";
    private static final String KEY_PRIMARY = "primary_color";
    private static final String KEY_SECONDARY = "secondary_color";
    private static final String KEY_STYLE = "page_style";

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

    static int currentStyle(Context context) {
        int value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_STYLE, STYLE_CLASSIC);
        return value == STYLE_SOFT || value == STYLE_RETRO ? value : STYLE_CLASSIC;
    }

    static void applySaved(Context context) {
        apply(context, currentPrimary(context), currentSecondary(context), currentStyle(context));
    }

    static void apply(Context context, int primary, int secondary) {
        apply(context, primary, secondary, currentStyle(context));
    }

    static void apply(Context context, int primary, int secondary, int style) {
        boolean retro = style == STYLE_RETRO;
        Ui.TEAL = retro ? android.graphics.Color.rgb(214, 214, 214) : primary(primary);
        Ui.TEAL_DEEP = retro ? android.graphics.Color.rgb(120, 120, 120) : primaryDeep(primary);
        Ui.VIOLET = retro ? android.graphics.Color.rgb(158, 158, 158) : secondary(secondary);
        Ui.VIOLET_DEEP = retro ? android.graphics.Color.rgb(80, 80, 80) : secondaryDeep(secondary);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY_PRIMARY, primary).putInt(KEY_SECONDARY, secondary)
                .putInt(KEY_STYLE, style).apply();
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

    static String styleLabel(int index) {
        return STYLE_NAMES[index == STYLE_SOFT || index == STYLE_RETRO ? index : STYLE_CLASSIC];
    }

    private static int clamp(int index) {
        return index >= 0 && index < COLORS.length ? index : 0;
    }
}
