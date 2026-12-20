package com.nkjeff.szk;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.Service;
import android.content.Intent;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.util.Collections;
import java.util.Enumeration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AdbPairingService extends Service {
    private static final String PAIR_TYPE = "_adb-tls-pairing._tcp.";
    private static final String CONNECT_TYPE = "_adb-tls-connect._tcp.";
    private static final int NOTIFICATION_ID = 71;

    public static final String CHANNEL_ID = "szk_adb_pairing";
    public static final String ACTION_START = "com.nkjeff.szk.START_PAIRING";
    public static final String ACTION_CONNECT = "com.nkjeff.szk.CONNECT";
    public static final String ACTION_REPLY = "com.nkjeff.szk.REPLY";
    public static final String ACTION_STOP = "com.nkjeff.szk.STOP";
    public static final String ACTION_CONNECTED = "com.nkjeff.szk.CONNECTED";

    private static final String REMOTE_INPUT_KEY = "szk_pairing_pin";
    private static final String EXTRA_PAIRING_PORT = "szk_pairing_port";

    private NsdManager nsd;
    private NsdManager.DiscoveryListener pairingListener;
    private NsdManager.DiscoveryListener connectListener;
    private ExecutorService executor;
    private WifiManager.MulticastLock multicastLock;
    private volatile int pairingPort = -1;

    @Override
    public void onCreate() {
        super.onCreate();
        nsd = (NsdManager) getSystemService(NSD_SERVICE);
        executor = Executors.newSingleThreadExecutor();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? "" : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopPairingDiscovery();
            stopConnectDiscovery();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_REPLY.equals(action)) {
            Bundle results = RemoteInput.getResultsFromIntent(intent);
            CharSequence value = results == null ? null : results.getCharSequence(REMOTE_INPUT_KEY);
            String code = value == null ? "" : value.toString().trim();
            int port = intent.getIntExtra(EXTRA_PAIRING_PORT, pairingPort);

            if (!code.matches("[0-9]{6}") || port <= 0) {
                updateNotification(codeInputNotification(Math.max(port, 0)));
                return START_NOT_STICKY;
            }

            stopPairingDiscovery();
            updateNotification(infoNotification("正在使用六位配对码建立 ADB 授权…"));
            executor.submit(() -> doPair(port, code));
            return START_NOT_STICKY;
        }

        startForeground(NOTIFICATION_ID,
                waitingNotification(ACTION_START.equals(action)
                        ? "等待无线调试配对服务…" : "寻找已配对的 ADB 连接服务…"));

        acquireMulticastLock();

        if (ACTION_START.equals(action)) {
            stopConnectDiscovery();
            pairingPort = -1;
            startPairingDiscovery();
        } else {
            stopPairingDiscovery();
            startConnectDiscovery();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        stopPairingDiscovery();
        stopConnectDiscovery();
        releaseMulticastLock();
        if (executor != null) executor.shutdownNow();
        super.onDestroy();
    }

    private void acquireMulticastLock() {
        try {
            WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wifi != null && (multicastLock == null || !multicastLock.isHeld())) {
                multicastLock = wifi.createMulticastLock("SZK-mDNS");
                multicastLock.setReferenceCounted(false);
                multicastLock.acquire();
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseMulticastLock() {
        try {
            if (multicastLock != null && multicastLock.isHeld()) multicastLock.release();
        } catch (Exception ignored) {
        }
        multicastLock = null;
    }

    private void startPairingDiscovery() {
        if (pairingListener != null) return;
        pairingListener = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String type) { }
            @Override public void onDiscoveryStopped(String type) { }
            @Override public void onStartDiscoveryFailed(String type, int error) {
                updateNotification(errorNotification("无法搜索配对服务，检查无线调试和 Wi-Fi。"));
                stopPairingDiscovery();
            }
            @Override public void onStopDiscoveryFailed(String type, int error) { }
            @Override public void onServiceFound(NsdServiceInfo service) {
                nsd.resolveService(service, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo info, int error) { }
                    @Override public void onServiceResolved(NsdServiceInfo info) {
                        int port = info.getPort();
                        if (isLocalDevice(info) && isPortOccupiedLocally(port)) {
                            pairingPort = port;
                            updateNotification(codeInputNotification(port));
                        }
                    }
                });
            }
            @Override public void onServiceLost(NsdServiceInfo service) { }
        };
        try {
            nsd.discoverServices(PAIR_TYPE, NsdManager.PROTOCOL_DNS_SD, pairingListener);
        } catch (Exception e) {
            updateNotification(errorNotification("搜索配对服务失败：" + e.getMessage()));
        }
    }

    private void stopPairingDiscovery() {
        if (pairingListener != null) {
            try {
                nsd.stopServiceDiscovery(pairingListener);
            } catch (Exception ignored) {
            }
            pairingListener = null;
        }
    }

    private void startConnectDiscovery() {
        if (connectListener != null) return;
        connectListener = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String type) { }
            @Override public void onDiscoveryStopped(String type) { }
            @Override public void onStartDiscoveryFailed(String type, int error) {
                updateNotification(errorNotification("无法搜索 ADB 连接端口，请重新开启无线调试。"));
            }
            @Override public void onStopDiscoveryFailed(String type, int error) { }
            @Override public void onServiceFound(NsdServiceInfo service) {
                nsd.resolveService(service, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo info, int error) { }
                    @Override public void onServiceResolved(NsdServiceInfo info) {
                        int port = info.getPort();
                        if (!isLocalDevice(info) || !isPortOccupiedLocally(port)) return;
                        stopConnectDiscovery();
                        executor.submit(() -> doConnect(port));
                    }
                });
            }
            @Override public void onServiceLost(NsdServiceInfo service) { }
        };
        try {
            nsd.discoverServices(CONNECT_TYPE, NsdManager.PROTOCOL_DNS_SD, connectListener);
        } catch (Exception e) {
            updateNotification(errorNotification("搜索连接服务失败：" + e.getMessage()));
        }
    }

    private void stopConnectDiscovery() {
        if (connectListener != null) {
            try {
                nsd.stopServiceDiscovery(connectListener);
            } catch (Exception ignored) {
            }
            connectListener = null;
        }
    }

    private boolean isLocalDevice(NsdServiceInfo service) {
        InetAddress host = service.getHost();
        if (host == null) return false;
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface network = interfaces.nextElement();
                Enumeration<InetAddress> addresses = network.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    if (host.equals(addresses.nextElement())) return true;
                }
            }
        } catch (Exception ignored) {
        }
        return host.isLoopbackAddress();
    }

    private boolean isPortOccupiedLocally(int port) {
        if (port <= 0 || port > 65535) return false;
        try (ServerSocket socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress("127.0.0.1", port), 1);
            return false;
        } catch (Exception e) {
            return true;
        }
    }

    private void doPair(int port, String code) {
        try {
            AdbManager.getInstance(this).pair(port, code);
            updateNotification(infoNotification(
                    "配对成功。正在寻找连接端口；若没有自动连接，请关闭再打开无线调试。"));
            startConnectDiscovery();
        } catch (Exception e) {
            updateNotification(errorNotification("配对失败：" + e.getMessage()
                    + "。请重新打开系统配对码页面再试。"));
            startPairingDiscovery();
        }
    }

    private void doConnect(int port) {
        try {
            AdbManager.getInstance(this).connect(port);
            Intent connected = new Intent(ACTION_CONNECTED);
            connected.setPackage(getPackageName());
            sendBroadcast(connected);
            updateNotification(infoNotification("ADB 已连接，可以返回应用刷新列表。"));
            stopForeground(false);
            stopSelf();
        } catch (Exception e) {
            updateNotification(errorNotification("ADB 连接失败：" + e.getMessage()
                    + "。请重新开关无线调试后点「连接/重连」。"));
            stopForeground(false);
            stopSelf();
        }
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "无线 ADB 配对", NotificationManager.IMPORTANCE_HIGH);
        channel.setSound(null, null);
        channel.enableVibration(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private Notification waitingNotification(String text) {
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("解冻助手 · 无线 ADB")
                .setContentText(text)
                .addAction(stopAction())
                .setOngoing(true)
                .build();
    }

    private Notification codeInputNotification(int port) {
        RemoteInput input = new RemoteInput.Builder(REMOTE_INPUT_KEY)
                .setLabel("输入系统显示的 6 位配对码")
                .build();

        Intent reply = new Intent(this, AdbPairingService.class);
        reply.setAction(ACTION_REPLY);
        reply.putExtra(EXTRA_PAIRING_PORT, port);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent pending = PendingIntent.getForegroundService(this, 71, reply, flags);

        Notification.Action action = new Notification.Action.Builder(
                null, "输入六位码", pending)
                .addRemoteInput(input)
                .build();

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("已发现无线调试配对服务")
                .setContentText("展开通知，点「输入六位码」，填入系统配对码")
                .addAction(action)
                .addAction(stopAction())
                .setOngoing(true)
                .build();
    }

    private Notification infoNotification(String text) {
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("解冻助手 · 无线 ADB")
                .setContentText(text)
                .setAutoCancel(false)
                .build();
    }

    private Notification errorNotification(String text) {
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("无线 ADB")
                .setContentText(text)
                .addAction(stopAction())
                .setAutoCancel(false)
                .build();
    }

    private Notification.Action stopAction() {
        Intent stop = new Intent(this, AdbPairingService.class);
        stop.setAction(ACTION_STOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getService(this, 72, stop, flags);
        return new Notification.Action.Builder(null, "取消", pending).build();
    }

    private void updateNotification(Notification notification) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.notify(NOTIFICATION_ID, notification);
    }
}
