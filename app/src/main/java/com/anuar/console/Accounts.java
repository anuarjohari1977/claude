package com.anuar.console;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Accounts {
    public static final String HOME = "https://platform.claude.com/dashboard";
    public static final int COLOR_1 = Color.parseColor("#E07A4F");
    public static final int COLOR_2 = Color.parseColor("#4FB3B0");
    public static final int BG = Color.parseColor("#14120F");
    public static final int BAR = Color.parseColor("#1F1C18");
    public static final int CARD = Color.parseColor("#26221D");
    public static final int TEXT = Color.parseColor("#F2EDE6");
    public static final int MUTED = Color.parseColor("#A39C92");

    private Accounts() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("akaun", Context.MODE_PRIVATE);
    }

    public static String label(Context c, int acc) {
        return prefs(c).getString("label" + acc, "Akaun " + acc);
    }

    public static void setLabel(Context c, int acc, String name) {
        prefs(c).edit().putString("label" + acc, name).apply();
    }

    /** Email login akaun. Disimpan dalam fail supaya proses akaun & proses utama nampak nilai terkini. */
    public static String email(Context c, int acc) {
        java.io.File f = new java.io.File(c.getFilesDir(), "email" + acc + ".txt");
        if (!f.exists()) return null;
        try {
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            String e = new String(b, java.nio.charset.StandardCharsets.UTF_8).trim();
            return e.isEmpty() ? null : e;
        } catch (Exception ex) {
            return null;
        }
    }

    public static void setEmail(Context c, int acc, String email) {
        java.io.File f = new java.io.File(c.getFilesDir(), "email" + acc + ".txt");
        try {
            if (email == null || email.trim().isEmpty()) {
                f.delete();
            } else {
                java.nio.file.Files.write(f.toPath(), email.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    public static int color(int acc) {
        return acc == 1 ? COLOR_1 : COLOR_2;
    }

    public static void open(Context c, int acc, String url) {
        Class<?> cls = acc == 1 ? Acc1Activity.class : Acc2Activity.class;
        Intent i = new Intent(c, cls);
        if (url != null) i.putExtra("url", url);
        i.putExtra("label", label(c, acc));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    private static final Pattern URL = Pattern.compile("https?://[^\\s\"'<>]+");

    public static String findUrl(CharSequence text) {
        if (text == null) return null;
        Matcher m = URL.matcher(text);
        return m.find() ? m.group() : null;
    }

    public static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
