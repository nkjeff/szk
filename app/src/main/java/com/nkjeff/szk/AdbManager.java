package com.nkjeff.szk;

import android.content.Context;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;

public final class AdbManager {
    private static volatile AdbManager instance;
    private final Context app;

    private AdbManager(Context context) {
        app = context.getApplicationContext();
    }

    public static synchronized AdbManager getInstance(Context context) {
        if (instance == null) instance = new AdbManager(context);
        return instance;
    }

    private AbsAdbConnectionManager manager() throws Exception {
        return MyAdbConnectionManager.getInstance(app);
    }

    public void pair(int port, String code) throws Exception {
        manager().pair("127.0.0.1", port, code);
    }

    public void connect(int port) throws Exception {
        manager().connect("127.0.0.1", port);
    }

    public AdbStream openStream(String service) throws Exception {
        return manager().openStream(service);
    }

    public boolean isConnected() {
        try {
            return manager().isConnected();
        } catch (Exception e) {
            return false;
        }
    }

    public void disconnect() {
        try {
            manager().disconnect();
        } catch (Exception ignored) {
        }
    }
}
