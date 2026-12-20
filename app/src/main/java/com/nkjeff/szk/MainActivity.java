package com.nkjeff.szk;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements AppAdapter.Listener {
    private static final int REQUEST_POST_NOTIFICATIONS = 10;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private TextView tvStatus;
    private TextView tvSummary;
    private ListView listApps;
    private EditText editSearch;
    private AppAdapter adapter;
    private String pendingAction;

    private final BroadcastReceiver connectedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            showConnected();
            loadApps();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        tvSummary = findViewById(R.id.tvSummary);
        listApps = findViewById(R.id.listApps);
        editSearch = findViewById(R.id.editSearch);

        Button btnPair = findViewById(R.id.btnPair);
        Button btnConnect = findViewById(R.id.btnConnect);
        Button btnRefresh = findViewById(R.id.btnRefresh);

        adapter = new AppAdapter(this, this);
        listApps.setAdapter(adapter);

        btnPair.setOnClickListener(v -> requestNotificationPermission(AdbPairingService.ACTION_START));
        btnConnect.setOnClickListener(v -> requestNotificationPermission(AdbPairingService.ACTION_CONNECT));
        btnRefresh.setOnClickListener(v -> {
            if (AdbManager.getInstance(this).isConnected()) {
                loadApps();
            } else {
                toast("ADB 尚未连接，请先配对或重连");
            }
        });

        editSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                adapter.filter(s.toString());
            }
            @Override public void afterTextChanged(Editable s) { }
        });

        if (AdbManager.getInstance(this).isConnected()) {
            showConnected();
        } else {
            showDisconnected();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(AdbPairingService.ACTION_CONNECTED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(connectedReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(connectedReceiver, filter);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (AdbManager.getInstance(this).isConnected()) {
            showConnected();
            if (adapter.getCount() == 0) loadApps();
        }
    }

    @Override
    protected void onStop() {
        try {
            unregisterReceiver(connectedReceiver);
        } catch (Exception ignored) {
        }
        super.onStop();
    }

    private void requestNotificationPermission(String action) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            pendingAction = action;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_POST_NOTIFICATIONS);
            return;
        }
        startPairingService(action);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_POST_NOTIFICATIONS) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startPairingService(pendingAction);
            } else {
                toast("需要允许通知权限，才能在通知中心输入六位配对码");
            }
            pendingAction = null;
        }
    }

    private void startPairingService(String action) {
        Intent intent = new Intent(this, AdbPairingService.class);
        intent.setAction(action);
        startForegroundService(intent);
        if (AdbPairingService.ACTION_START.equals(action)) {
            tvStatus.setText("正在等待无线调试配对码：打开系统「使用配对码配对设备」页面");
        } else {
            tvStatus.setText("正在寻找已配对的 ADB 连接端口…");
        }
        tvStatus.setTextColor(0xFF2563EB);
    }

    private void showConnected() {
        tvStatus.setText("ADB 已连接 · shell 权限");
        tvStatus.setTextColor(0xFF15803D);
        findViewById(R.id.tvGuide).setVisibility(View.GONE);
    }

    private void showDisconnected() {
        tvStatus.setText("ADB 未连接");
        tvStatus.setTextColor(0xFFB45309);
        findViewById(R.id.tvGuide).setVisibility(View.VISIBLE);
    }

    private void loadApps() {
        if (!AdbManager.getInstance(this).isConnected()) {
            showDisconnected();
            tvSummary.setText("连接后加载应用列表");
            return;
        }

        tvSummary.setText("正在读取应用列表…");
        worker.execute(() -> {
            try {
                String disabledOutput = AdbShell.exec(this, "pm list packages -d");
                Set<String> disabledPackages = parsePackages(disabledOutput);

                PackageManager pm = getPackageManager();
                List<ApplicationInfo> installed =
                        pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS);

                List<AppEntry> entries = new ArrayList<>();
                int frozenCount = 0;

                for (ApplicationInfo info : installed) {
                    String pkg = info.packageName;
                    if (pkg == null || pkg.equals(getPackageName())) continue;

                    boolean system = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    boolean frozen = disabledPackages.contains(pkg) || !info.enabled;
                    if (!frozen && Build.VERSION.SDK_INT >= 24) {
                        try {
                            frozen = pm.isPackageSuspended(pkg);
                        } catch (Exception ignored) {
                        }
                    }

                    // Hide normal system components; keep all user apps and every frozen package.
                    if (system && !frozen) continue;

                    String label;
                    try {
                        label = String.valueOf(pm.getApplicationLabel(info));
                    } catch (Exception e) {
                        label = pkg;
                    }

                    android.graphics.drawable.Drawable icon;
                    try {
                        icon = pm.getApplicationIcon(info);
                    } catch (Exception e) {
                        icon = getDrawable(android.R.drawable.sym_def_app_icon);
                    }

                    entries.add(new AppEntry(label, pkg, icon, frozen, system));
                    if (frozen) frozenCount++;
                }

                Collections.sort(entries, Comparator
                        .comparing((AppEntry item) -> !item.frozen)
                        .thenComparing(item -> item.label.toLowerCase(java.util.Locale.ROOT)));

                final int frozenTotal = frozenCount;
                runOnUiThread(() -> {
                    adapter.setItems(entries);
                    tvSummary.setText("显示 " + entries.size() + " 个应用 · 已冻结 " + frozenTotal + " 个");
                    showConnected();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    tvSummary.setText("读取失败：" + e.getMessage());
                    showDisconnected();
                });
            }
        });
    }

    private Set<String> parsePackages(String output) {
        Set<String> result = new HashSet<>();
        if (output == null) return result;
        for (String line : output.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("package:")) {
                result.add(trimmed.substring("package:".length()).trim());
            }
        }
        return result;
    }

    @Override
    public void onOpen(AppEntry entry) {
        String pkg = entry.packageName;
        if (!pkg.matches("[A-Za-z0-9._]+")) {
            toast("无效的应用包名");
            return;
        }
        if (!AdbManager.getInstance(this).isConnected()) {
            toast("ADB 已断开，请先连接");
            return;
        }

        tvSummary.setText((entry.frozen ? "正在解冻并启动：" : "正在启动：") + entry.label);
        worker.execute(() -> {
            try {
                String command =
                        "u=$(am get-current-user); "
                        + "cmd package unsuspend --user \"$u\" " + pkg + " >/dev/null 2>&1 || true; "
                        + "pm unsuspend --user \"$u\" " + pkg + " >/dev/null 2>&1 || true; "
                        + "pm enable --user \"$u\" " + pkg + " 2>&1; "
                        + "monkey -p " + pkg + " 1 2>&1";
                String output = AdbShell.exec(this, command);
                runOnUiThread(() -> {
                    if (output.toLowerCase(java.util.Locale.ROOT).contains("no activities found")
                            || output.toLowerCase(java.util.Locale.ROOT).contains("monkey aborted")) {
                        toast("已尝试解冻，但该应用没有可启动的桌面入口");
                    } else {
                        toast(entry.frozen ? "已执行解冻并启动" : "已发送启动命令");
                    }
                    loadApps();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    tvSummary.setText("操作失败：" + e.getMessage());
                    toast("操作失败：" + e.getMessage());
                });
            }
        });
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        worker.shutdownNow();
    }
}
