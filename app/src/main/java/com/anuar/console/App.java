package com.anuar.console;

import android.app.Application;
import android.webkit.WebView;

public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        // Setiap akaun jalan dalam proses sendiri (":acc1" / ":acc2").
        // Folder data WebView diasingkan supaya cookie & login tak bercampur.
        String proc = Application.getProcessName();
        if (proc != null) {
            int i = proc.lastIndexOf(':');
            if (i >= 0) {
                WebView.setDataDirectorySuffix(proc.substring(i + 1));
            }
        }
    }
}
