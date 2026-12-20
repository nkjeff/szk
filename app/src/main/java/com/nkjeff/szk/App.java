package com.nkjeff.szk;

import android.app.Application;
import android.content.Context;
import android.os.Build;

import org.conscrypt.Conscrypt;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.security.Security;

import io.github.muntashirakon.adb.PRNGFixes;

public class App extends Application {
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            HiddenApiBypass.addHiddenApiExemptions("L");
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        PRNGFixes.apply();
        Security.insertProviderAt(Conscrypt.newProvider(), 1);
    }
}
