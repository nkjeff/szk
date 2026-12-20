package com.nkjeff.szk;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import io.github.muntashirakon.adb.AdbStream;

public final class AdbShell {
    private static final String END = "__SZK_COMMAND_FINISHED__";

    private AdbShell() {
    }

    public static String exec(Context context, String command) throws Exception {
        AdbStream stream = null;
        try {
            String wrapped = "(" + command + ") 2>&1; echo " + END;
            stream = AdbManager.getInstance(context).openStream("shell:" + wrapped);
            InputStream input = stream.openInputStream();
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                String current = output.toString("UTF-8");
                if (current.contains(END) || output.size() > 512 * 1024) break;
            }
            String result = output.toString(StandardCharsets.UTF_8.name());
            int marker = result.indexOf(END);
            if (marker >= 0) result = result.substring(0, marker);
            return result.trim();
        } finally {
            if (stream != null) {
                try {
                    stream.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
