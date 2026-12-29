// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.engine;

import android.content.ComponentName;
import android.provider.Settings;
import android.util.Log;

import com.ybblab.ddremote.BoundedInput;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

/**
 * Makes the DD-Remote keyboard the phone's input method while a controller is connected, and gives the owner's own
 * keyboard back afterwards. Android binds one input method at a time; with the DD-Remote keyboard bound, an editor on
 * the virtual display receives the controller's text exactly as a keyboard would type it, and no other keyboard
 * appears in the picture. The keyboard itself also hands the phone back as soon as the owner types on it.
 */
final class RemoteKeyboard {
    private static final String TAG = "RemoteKeyboard";
    private static final String DEFAULT_DEVICE_INPUT_METHOD = "default_device_input_method";

    private final String id;
    private final ComponentName component;
    /** The owner's keyboard, kept in the engine's private folder so an engine started after a crash gives it back. */
    private final File saved;
    private String previous;

    RemoteKeyboard(String packageName, File saved) {
        component = new ComponentName(packageName, packageName + ".RemoteInputMethod");
        id = component.flattenToShortString();
        this.saved = saved;
    }

    /** Selects the DD-Remote keyboard; true when it is the phone's input method afterwards. */
    synchronized boolean select() {
        String current = current();
        if (isOurs(current)) return true;
        String owner = ownersOnPhone();
        if (owner != null && !isOurs(owner)) {
            previous = owner;
            save(owner);
        }
        run("ime", "enable", id);
        run("ime", "set", id);
        boolean selected = isOurs(current());
        if (!selected) Log.w(TAG, "Android kept " + current + " as the input method");
        return selected;
    }

    /** Whether the DD-Remote keyboard is the phone's input method now. */
    boolean selected() {
        return isOurs(current());
    }

    /** Gives the owner's keyboard back when the DD-Remote keyboard is still selected. */
    synchronized void restore() {
        String owner = previous != null ? previous : load();
        previous = null;
        forget();
        if (!isOurs(current())) {
            // The owner already chose another keyboard; leave theirs and take ours out of the list.
            if (owner != null) run("ime", "disable", id);
            return;
        }
        if (owner != null) run("ime", "set", owner);
        // Disabling it also makes Android choose another keyboard when the owner's could not be set.
        run("ime", "disable", id);
    }

    private void save(String owner) {
        try {
            Files.write(saved.toPath(), owner.getBytes(StandardCharsets.UTF_8));
        } catch (Exception error) {
            Log.w(TAG, "Could not remember the owner's keyboard", error);
        }
    }

    private String load() {
        try {
            if (!saved.isFile() || saved.length() > 512) return null;
            String value = new String(Files.readAllBytes(saved.toPath()), StandardCharsets.UTF_8).trim();
            ComponentName owner = ComponentName.unflattenFromString(value);
            return owner == null || component.equals(owner) ? null : owner.flattenToShortString();
        } catch (Exception error) {
            return null;
        }
    }

    private void forget() {
        if (saved.exists() && !saved.delete()) Log.w(TAG, "Could not forget the owner's keyboard");
    }

    private boolean isOurs(String value) {
        ComponentName selected = value == null ? null : ComponentName.unflattenFromString(value);
        return component.equals(selected);
    }

    /** The selected input method. Read through the settings command: the engine's context is not shell's package. */
    private static String current() {
        return setting(Settings.Secure.DEFAULT_INPUT_METHOD);
    }

    /**
     * The owner's keyboard for the phone itself. While a virtual device's display has the focus, Android 15 and later
     * keep it apart from the current one and switch back to it when the phone's own screen has the focus again.
     */
    private static String ownersOnPhone() {
        String phone = setting(DEFAULT_DEVICE_INPUT_METHOD);
        return phone != null ? phone : current();
    }

    private static String setting(String name) {
        String value = command("settings", "get", "secure", name);
        return value == null || value.isEmpty() || "null".equals(value) ? null : value;
    }

    private static void run(String... args) {
        String[] command = new String[args.length + 1];
        command[0] = "input_method";
        System.arraycopy(args, 0, command, 1, args.length);
        command(command);
    }

    private static String command(String... args) {
        String[] command = new String[args.length + 1];
        command[0] = "/system/bin/cmd";
        System.arraycopy(args, 0, command, 1, args.length);
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                Log.w(TAG, String.join(" ", args) + " timed out");
                return null;
            }
            try (InputStream output = process.getInputStream()) {
                String text = new String(BoundedInput.readAtMost(output, 4096), StandardCharsets.UTF_8).trim();
                if (process.exitValue() == 0) return text;
                Log.w(TAG, String.join(" ", args) + ": " + text);
            }
        } catch (Exception error) {
            Log.w(TAG, "Could not run " + args[0], error);
        }
        return null;
    }
}
