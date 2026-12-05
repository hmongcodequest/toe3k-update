package com.buddyapps.adoff.gamepad;

import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.List;

/**
 * Lightweight InputMethodService that captures hardware gamepad key events globally while
 * playing Truckers of Europe 3 and forwards them to GamepadEngine.
 */
public class Toe3kGamepadIme extends InputMethodService {

    @Override
    public View onCreateInputView() {
        // Minimal 1px view so the IME never covers the driving screen when active.
        View v = new View(this);
        v.setLayoutParams(new android.view.ViewGroup.LayoutParams(1, 1));
        return v;
    }

    @Override
    public boolean onEvaluateInputViewShown() {
        return false;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (event.getRepeatCount() == 0 && GamepadEngine.handleImeKey(this, keyCode, true)) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (GamepadEngine.handleImeKey(this, keyCode, false)) {
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    public static boolean isImeEnabled(Context c) {
        try {
            InputMethodManager imm = (InputMethodManager) c.getSystemService(INPUT_METHOD_SERVICE);
            if (imm == null) return false;
            List<InputMethodInfo> list = imm.getEnabledInputMethodList();
            for (InputMethodInfo info : list) {
                if (c.getPackageName().equals(info.getPackageName())) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean isImeSelected(Context c) {
        try {
            String cur = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            return cur != null && cur.startsWith(c.getPackageName() + "/");
        } catch (Throwable ignored) {
            return false;
        }
    }
}
