package com.ashish.gallery;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.biometrics.BiometricPrompt;
import android.os.CancellationSignal;
import android.text.InputType;
import android.util.Base64;
import android.widget.EditText;

/** PIN (with optional fingerprint) gate for the private album and hidden folders. */
final class Lock {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("gallery", Context.MODE_PRIVATE); }
    static boolean hasPin(Context c) { return prefs(c).contains("pin"); }

    static void unlock(Activity a, Runnable ok, Runnable cancel) {
        if (!hasPin(a)) { create(a, ok, cancel); return; }
        if (!prefs(a).getBoolean("bio", true)) { ask(a, ok, cancel); return; }
        new BiometricPrompt.Builder(a).setTitle("Unlock")
                .setNegativeButton("Use PIN", a.getMainExecutor(), (d, w) -> ask(a, ok, cancel))
                .build().authenticate(new CancellationSignal(), a.getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { ok.run(); }
                    @Override public void onAuthenticationError(int code, CharSequence msg) { ask(a, ok, cancel); }
                });
    }

    private static EditText field(Activity a, String hint) {
        EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setHint(hint);
        return e;
    }

    private static void dialog(Activity a, String title, EditText e, Runnable next, Runnable cancel) {
        if (a.isFinishing()) return;
        new AlertDialog.Builder(a).setTitle(title).setView(e).setCancelable(false)
                .setPositiveButton("OK", (d, w) -> next.run())
                .setNegativeButton("Cancel", (d, w) -> cancel.run()).show();
    }

    private static void create(Activity a, Runnable ok, Runnable cancel) {
        EditText first = field(a, "4 to 8 digits");
        dialog(a, "Create a PIN", first, () -> {
            String p = first.getText().toString();
            if (p.length() < 4 || p.length() > 8) { Ui.toast(a, "Use 4 to 8 digits"); create(a, ok, cancel); return; }
            EditText second = field(a, "Same PIN again");
            dialog(a, "Confirm PIN", second, () -> {
                if (!p.equals(second.getText().toString())) { Ui.toast(a, "PINs did not match"); create(a, ok, cancel); return; }
                try {
                    byte[] salt = Pin.salt();
                    prefs(a).edit().putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                            .putString("pin", Base64.encodeToString(Pin.hash(p, salt), Base64.NO_WRAP)).apply();
                    ok.run();
                } catch (Exception ex) { Ui.toast(a, "Could not save PIN"); cancel.run(); }
            }, cancel);
        }, cancel);
    }

    private static void ask(Activity a, Runnable ok, Runnable cancel) {
        long wait = prefs(a).getLong("until", 0) - System.currentTimeMillis();
        if (wait > 0) { Ui.toast(a, "Too many tries. Wait " + (wait / 1000 + 1) + " s"); cancel.run(); return; }
        EditText e = field(a, "PIN");
        dialog(a, "Enter PIN", e, () -> {
            SharedPreferences p = prefs(a);
            boolean good = false;
            try {
                good = Pin.matches(e.getText().toString(), Base64.decode(p.getString("salt", ""), Base64.NO_WRAP),
                        Base64.decode(p.getString("pin", ""), Base64.NO_WRAP));
            } catch (Exception ignored) { }
            if (good) { p.edit().remove("fails").remove("until").apply(); ok.run(); return; }
            int fails = p.getInt("fails", 0) + 1;
            SharedPreferences.Editor ed = p.edit().putInt("fails", fails);
            if (fails % 5 == 0) ed.putLong("until", System.currentTimeMillis() + 30_000L * (fails / 5));
            ed.apply();
            Ui.toast(a, "Wrong PIN");
            ask(a, ok, cancel);
        }, cancel);
    }
}
