// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote;

import android.inputmethodservice.InputMethodService;
import android.os.IBinder;
import android.text.InputType;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputBinding;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;

import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * The keyboard of the DD-Remote display. The engine selects it while a controller is connected; it draws nothing
 * there and types what the controller's own input method produces, composing text included, into the focused editor
 * through the connection Android gives every keyboard. When the owner types on the phone itself, it hands the phone
 * back to the owner's keyboard.
 */
public final class RemoteInputMethod extends InputMethodService {
    public static final int NO_TARGET = 0;
    public static final int COMMITTED = 1;
    public static final int REJECTED = 2;

    private static final class Target {
        final int displayId;
        final int uid;
        final String packageName;
        final InputConnection connection;
        private boolean hasComposition;

        Target(int displayId, int uid, String packageName, InputConnection connection) {
            this.displayId = displayId;
            this.uid = uid;
            this.packageName = packageName;
            this.connection = connection;
        }

        synchronized int commit(String text) {
            if (!connection.commitText(text, 1)) return REJECTED;
            hasComposition = false;
            return COMMITTED;
        }

        synchronized int compose(String text) {
            // An empty composition can replace a selection if this editor never received marked text.
            if (text.isEmpty() && !hasComposition) return COMMITTED;
            if (!connection.setComposingText(text, 1)) return REJECTED;
            hasComposition = !text.isEmpty();
            return COMMITTED;
        }
    }

    private static volatile Target target;
    private static final Set<ShowListener> showListeners = new CopyOnWriteArraySet<>();

    @Override
    @SuppressWarnings("deprecation")
    public AbstractInputMethodImpl onCreateInputMethodInterface() {
        return new InputMethodImpl() {
            @Override
            public void attachToken(IBinder token) {
                try {
                    super.attachToken(token);
                } catch (WindowManager.InvalidDisplayException removed) {
                    // An engine exit removes its display before Android finishes binding the IME.
                    // Discard this binding. The next display gets its own window and connection.
                    Log.w("RemoteInputMethod", "Display removed while attaching input method", removed);
                }
            }
        };
    }

    interface ShowListener {
        void onShow(int displayId, String packageName);
    }

    static void addShowListener(ShowListener listener) {
        showListeners.add(listener);
    }

    static void removeShowListener(ShowListener listener) {
        showListeners.remove(listener);
    }

    // Called from the Binder thread. The captured connection belongs to one input session; a stale
    // session is invalidated by Android and must never be retried against a newly focused editor.
    private static Target targetFor(int displayId, int uid, String packageName) {
        Target current = target;
        if (displayId <= Display.DEFAULT_DISPLAY || current == null || current.displayId != displayId
                || current.uid != uid || !packageName.equals(current.packageName)) return null;
        return current;
    }

    /** Commits finished text at the cursor, replacing any text still being composed. */
    static int commit(int displayId, int uid, String packageName, String text) {
        Target current = targetFor(displayId, uid, packageName);
        if (current == null) return NO_TARGET;
        return current.commit(text);
    }

    /** Shows the text the controller's input method is composing; empty text removes it. */
    static int compose(int displayId, int uid, String packageName, String text) {
        Target current = targetFor(displayId, uid, packageName);
        if (current == null) return NO_TARGET;
        return current.compose(text);
    }

    @Override
    public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        Display display = getDisplay();
        InputBinding binding = getCurrentInputBinding();
        InputConnection connection = getCurrentInputConnection();
        Target current = display != null && display.getDisplayId() > Display.DEFAULT_DISPLAY
                && binding != null && connection != null && info != null && info.packageName != null
                ? new Target(display.getDisplayId(), binding.getUid(), info.packageName, connection) : null;
        target = current;
        // Some editors establish an input connection without asking Android to show an input view.
        // A restart (for example after committing text) must not reopen a keyboard the user dismissed.
        if (current != null && !restarting && info.inputType != InputType.TYPE_NULL) requestKeyboard(current);
    }

    private static void requestKeyboard(Target current) {
        for (ShowListener listener : showListeners) listener.onShow(current.displayId, current.packageName);
    }

    @Override
    public void onFinishInput() {
        target = null;
        super.onFinishInput();
    }

    @Override
    public void onUnbindInput() {
        target = null;
        super.onUnbindInput();
    }

    @Override
    public void onDestroy() {
        target = null;
        super.onDestroy();
    }

    @Override
    public boolean onEvaluateInputViewShown() {
        Display display = getDisplay();
        return display != null && display.getDisplayId() == Display.DEFAULT_DISPLAY
                && super.onEvaluateInputViewShown();
    }

    @Override
    public boolean onShowInputRequested(int flags, boolean configChange) {
        Display display = getDisplay();
        if (display == null || display.getDisplayId() == Display.DEFAULT_DISPLAY) {
            // The owner is typing on the phone: give them their own keyboard back.
            if (!configChange && switchToPreviousInputMethod()) return false;
            return super.onShowInputRequested(flags, configChange);
        }
        Target current = target;
        if (!configChange && current != null && current.displayId == display.getDisplayId()) {
            requestKeyboard(current);
        }
        return false;
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        return false;
    }

    @Override
    public View onCreateInputView() {
        // Shown only when Android has no previous keyboard to return to.
        Button change = new Button(this);
        change.setText(R.string.remote_input_change_keyboard);
        change.setOnClickListener(v -> {
            if (!switchToPreviousInputMethod()) getSystemService(InputMethodManager.class).showInputMethodPicker();
        });
        return change;
    }
}
