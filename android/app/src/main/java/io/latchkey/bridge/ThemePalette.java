package io.latchkey.bridge;

import android.content.Context;
import android.content.SharedPreferences;

final class ThemePalette {
    static final int TEAL = 0;
    static final int PURPLE = 1;
    static final int AMBER = 2;

    private static final String PREFS = "latchkey_ui";
    private static final String KEY = "theme";

    private ThemePalette() {
    }

    static int current(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int value = prefs.getInt(KEY, TEAL);
        return value == PURPLE || value == AMBER ? value : TEAL;
    }

    static void applySaved(Context context) {
        apply(context, current(context));
    }

    static void apply(Context context, int theme) {
        Ui.TEAL = primary(theme);
        Ui.TEAL_DEEP = primaryDeep(theme);
        Ui.VIOLET = secondary(theme);
        Ui.VIOLET_DEEP = secondaryDeep(theme);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, theme).apply();
    }

    static int primary(int theme) {
        if (theme == PURPLE) return android.graphics.Color.rgb(155, 124, 255);
        if (theme == AMBER) return android.graphics.Color.rgb(251, 191, 36);
        return android.graphics.Color.rgb(45, 212, 191);
    }

    static int primaryDeep(int theme) {
        if (theme == PURPLE) return android.graphics.Color.rgb(76, 53, 132);
        if (theme == AMBER) return android.graphics.Color.rgb(180, 83, 9);
        return android.graphics.Color.rgb(13, 148, 136);
    }

    static int secondary(int theme) {
        if (theme == PURPLE || theme == AMBER) {
            return android.graphics.Color.rgb(45, 212, 191);
        }
        return android.graphics.Color.rgb(155, 124, 255);
    }

    static int secondaryDeep(int theme) {
        if (theme == PURPLE || theme == AMBER) {
            return android.graphics.Color.rgb(13, 148, 136);
        }
        return android.graphics.Color.rgb(76, 53, 132);
    }

    static String label(int theme) {
        if (theme == PURPLE) return "Purple";
        if (theme == AMBER) return "Amber";
        return "Teal";
    }
}
