package com.anuar.console;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/** Terima link (dari email / share) dan tanya nak buka dalam akaun mana. */
public class LinkRouterActivity extends Activity {

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Intent in = getIntent();
        String url = null;
        if (Intent.ACTION_VIEW.equals(in.getAction())) {
            Uri d = in.getData();
            if (d != null) url = d.toString();
        } else if (Intent.ACTION_SEND.equals(in.getAction())) {
            url = Accounts.findUrl(in.getStringExtra(Intent.EXTRA_TEXT));
        }
        if (url == null) {
            Toast.makeText(this, "Tiada link dijumpai", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        chooseAccount(this, url, this::finish);
    }

    static void chooseAccount(Activity a, String url, Runnable done) {
        String[] items = {
                "●  " + Accounts.label(a, 1),
                "●  " + Accounts.label(a, 2)
        };
        AlertDialog dlg = new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Buka dalam akaun mana?")
                .setItems(items, (d, which) -> Accounts.open(a, which + 1, url))
                .setNegativeButton("Batal", null)
                .create();
        if (done != null) dlg.setOnDismissListener(d -> done.run());
        dlg.show();
    }
}
