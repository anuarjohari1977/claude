package com.anuar.console;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private LinearLayout list;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(Accounts.BG);
        getWindow().setNavigationBarColor(Accounts.BG);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Accounts.BG);
        scroll.setFillViewport(true);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int p = Accounts.dp(this, 22);
        list.setPadding(p, Accounts.dp(this, 40), p, p);
        scroll.addView(list);
        setContentView(scroll);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        list.removeAllViews();

        TextView title = text("ANUAR API", 26, Accounts.TEXT, true);
        title.setLetterSpacing(0.08f);
        list.addView(title);

        TextView sub = text("platform.claude.com — pilih akaun", 14, Accounts.MUTED, false);
        sub.setPadding(0, Accounts.dp(this, 4), 0, Accounts.dp(this, 28));
        list.addView(sub);

        list.addView(card(1));
        list.addView(card(2));

        TextView paste = text("📋  Tampal link login dari clipboard", 15, Accounts.TEXT, false);
        paste.setGravity(Gravity.CENTER);
        paste.setPadding(0, Accounts.dp(this, 16), 0, Accounts.dp(this, 16));
        GradientDrawable pb = new GradientDrawable();
        pb.setCornerRadius(Accounts.dp(this, 14));
        pb.setStroke(Accounts.dp(this, 1), Accounts.MUTED);
        paste.setBackground(pb);
        paste.setOnClickListener(v -> pasteLink());
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Accounts.dp(this, 8);
        list.addView(paste, plp);

        TextView hint = text(
                "• Tekan kad untuk buka akaun.\n"
                        + "• Email login dikesan automatik selepas login. Tekan lama kad untuk tukar nama / email.\n"
                        + "• Tekan lama ikon app di home screen untuk shortcut terus ke Akaun 1 / Akaun 2.\n"
                        + "• Guna login EMAIL (login Google tak boleh dalam app).\n"
                        + "• Link login dari email: salin link, kemudian tekan butang tampal di atas.",
                13, Accounts.MUTED, false);
        hint.setLineSpacing(0, 1.3f);
        hint.setPadding(0, Accounts.dp(this, 24), 0, 0);
        list.addView(hint);
    }

    private LinearLayout card(int acc) {
        int color = Accounts.color(acc);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = Accounts.dp(this, 20);
        c.setPadding(p, p, p, p);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Accounts.CARD);
        bg.setCornerRadius(Accounts.dp(this, 18));
        bg.setStroke(Accounts.dp(this, 2), color);
        c.setBackground(bg);

        TextView tag = text("AKAUN " + acc, 12, color, true);
        tag.setLetterSpacing(0.15f);
        c.addView(tag);

        // Baris: nama akaun + email login
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Accounts.dp(this, 6), 0, Accounts.dp(this, 2));

        TextView name = text(Accounts.label(this, acc), 22, Accounts.TEXT, true);
        row.addView(name);

        String mail = Accounts.email(this, acc);
        TextView email = text(mail != null ? mail : "email belum dikesan — buka akaun & login",
                mail != null ? 15 : 13, mail != null ? color : Accounts.MUTED, mail != null);
        email.setSingleLine(true);
        email.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        elp.leftMargin = Accounts.dp(this, 18);
        row.addView(email, elp);

        c.addView(row);

        c.addView(text("Buka dashboard  →", 14, Accounts.MUTED, false));

        c.setOnClickListener(v -> Accounts.open(this, acc, null));
        c.setOnLongClickListener(v -> {
            rename(acc);
            return true;
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Accounts.dp(this, 14);
        c.setLayoutParams(lp);
        return c;
    }

    private void rename(int acc) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Accounts.dp(this, 20);
        box.setPadding(p, Accounts.dp(this, 8), p, 0);

        EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        in.setHint("Nama akaun");
        in.setText(Accounts.label(this, acc));
        in.setSelectAllOnFocus(true);
        box.addView(in);

        EditText mail = new EditText(this);
        mail.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        mail.setHint("Email login (auto dikesan, boleh ubah)");
        String cur = Accounts.email(this, acc);
        if (cur != null) mail.setText(cur);
        box.addView(mail);

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Akaun " + acc)
                .setView(box)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (d, w) -> {
                    String n = in.getText().toString().trim();
                    Accounts.setLabel(this, acc, n.isEmpty() ? "Akaun " + acc : n);
                    Accounts.setEmail(this, acc, mail.getText().toString());
                    render();
                })
                .show();
    }

    private void pasteLink() {
        ClipboardManager cb = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData clip = cb.getPrimaryClip();
        String url = null;
        if (clip != null && clip.getItemCount() > 0) {
            url = Accounts.findUrl(clip.getItemAt(0).coerceToText(this));
        }
        if (url == null) {
            Toast.makeText(this, "Tiada link dalam clipboard", Toast.LENGTH_SHORT).show();
            return;
        }
        LinkRouterActivity.chooseAccount(this, url, null);
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
}
