package com.hxq.adskip;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.DnsResolver;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** User-started split tunnel. Only the target app's virtual DNS endpoint is routed here. */
public final class FilterService extends VpnService {
    private static final String CHANNEL = "local_filter";
    static final String START = "com.hxq.adskip.START";
    static final String PAUSE = "com.hxq.adskip.PAUSE";
    static final String RESUME = "com.hxq.adskip.RESUME";
    private static final String STOP = "com.hxq.adskip.STOP";
    private static final long BYPASS_MS = 30_000L;
    static volatile boolean running;
    static volatile long bypassUntil;
    static volatile String status = "尚未开启";
    static final AtomicInteger denied = new AtomicInteger(), passed = new AtomicInteger(), failed = new AtomicInteger();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<CancellationSignal> pending = new HashSet<>();
    private final Runnable endBypass = () -> {
        bypassUntil = 0;
        if (running) { status = "本地过滤已开启"; refreshNotification(); }
    };
    private volatile ParcelFileDescriptor tunnel;
    private ConnectivityManager connectivity;

    static int bypassSecondsLeft() {
        long left = bypassUntil - SystemClock.uptimeMillis();
        return left > 0 ? (int)((left + 999) / 1000) : 0;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (PAUSE.equals(action)) {
            if (tunnel != null && running) {
                bypassUntil = SystemClock.uptimeMillis() + BYPASS_MS;
                status = "临时放行中（解锁 1080P）";
                main.removeCallbacks(endBypass);
                main.postDelayed(endBypass, BYPASS_MS);
                refreshNotification();
            }
            return START_NOT_STICKY;
        }
        if (RESUME.equals(action)) {
            if (tunnel != null && running) {
                main.removeCallbacks(endBypass);
                bypassUntil = 0;
                status = "本地过滤已开启";
                refreshNotification();
            }
            return START_NOT_STICKY;
        }
        if (!START.equals(action)) {
            shutdown("已停止");
            return START_NOT_STICKY;
        }
        if (tunnel != null) return START_NOT_STICKY;
        try {
            status = "正在建立本地连接";
            startForeground(45, notification());
            connectivity = getSystemService(ConnectivityManager.class);
            if (prepare(this) != null) {
                shutdown("请先确认 Android 的 VPN 连接请求");
                return START_NOT_STICKY;
            }
            Builder b = new Builder().setSession("韩小圈 · 本地广告过滤")
                    .addAllowedApplication(AdRules.APP)
                    .setMtu(DnsPacket.MTU).addAddress(DnsPacket.LOCAL, 32)
                    .addDnsServer(DnsPacket.DNS).addDnsServer(DnsPacket.DNS2)
                    .allowFamily(OsConstants.AF_INET6).setBlocking(false)
                    .setConfigureIntent(openIntent());
            for (String dnsIp : DnsPacket.ROUTED_DNS) b.addRoute(dnsIp, 32);
            ParcelFileDescriptor fd = b.establish();
            if (fd == null) {
                shutdown("连接未建立，请检查 VPN 设置");
                return START_NOT_STICKY;
            }
            tunnel = fd;
            bypassUntil = 0;
            denied.set(0); passed.set(0); failed.set(0);
            running = true;
            status = "本地过滤已开启";
            refreshNotification();
            new Thread(() -> readLoop(fd), "LocalDns").start();
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            shutdown("请先安装韩小圈");
        } catch (RuntimeException e) {
            shutdown("连接失败，请检查系统 VPN 设置或其他 VPN");
        }
        return START_NOT_STICKY;
    }

    private PendingIntent openIntent() {
        return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    private void refreshNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(45, notification());
    }

    private Notification notification() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "过滤状态", NotificationManager.IMPORTANCE_LOW));
        boolean paused = bypassSecondsLeft() > 0;
        PendingIntent toggle = PendingIntent.getService(this, 2,
                new Intent(this, FilterService.class).setAction(paused ? RESUME : PAUSE),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, FilterService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_status)
                .setContentTitle("韩小圈广告助手")
                .setContentText(paused ? "临时放行 30 秒（可解锁 1080P），到期自动恢复" : "仅过滤韩小圈的 DNS 查询")
                .setOngoing(true).setContentIntent(openIntent())
                .addAction(new Notification.Action.Builder(null, paused ? "立即恢复拦截" : "放行30秒解锁1080P", toggle).build())
                .addAction(new Notification.Action.Builder(null, "停止过滤", stop).build()).build();
    }

    private void readLoop(ParcelFileDescriptor fd) {
        StructPollfd poll = new StructPollfd();
        poll.fd = fd.getFileDescriptor(); poll.events = (short)OsConstants.POLLIN;
        StructPollfd[] items = { poll };
        byte[] buf = new byte[DnsPacket.MTU];
        try {
            while (tunnel == fd) {
                try {
                    if (Os.poll(items, 1500) == 0) continue;
                    if (tunnel != fd || (poll.revents & OsConstants.POLLIN) == 0) break;
                    int n = Os.read(poll.fd, buf, 0, buf.length);
                    if (n <= 0) break;
                    DnsPacket packet = DnsPacket.parse(buf, n);
                    if (packet == null) continue;
                    boolean bypassing = bypassUntil > 0 && SystemClock.uptimeMillis() < bypassUntil;
                    if (packet.block && !bypassing) {
                        if (send(fd, packet.blockedReply())) denied.incrementAndGet();
                    } else {
                        main.post(() -> resolve(fd, packet));
                    }
                } catch (ErrnoException e) {
                    if (e.errno != OsConstants.EINTR && e.errno != OsConstants.EAGAIN) break;
                }
            }
        } catch (IOException | RuntimeException e) {
            // Closing the descriptor interrupts an in-progress poll or read.
        } finally {
            main.post(() -> { if (tunnel == fd) shutdown("本地连接已断开，请重新开启"); });
        }
    }

    private Network physicalNetwork() {
        Network net = connectivity.getActiveNetwork();
        NetworkCapabilities caps = net == null ? null : connectivity.getNetworkCapabilities(net);
        if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return net;
        Network fallback = null;
        for (Network candidate : connectivity.getAllNetworks()) {
            NetworkCapabilities c = connectivity.getNetworkCapabilities(candidate);
            if (c == null || c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    || !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
            if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return candidate;
            if (fallback == null) fallback = candidate;
        }
        return fallback;
    }

    private void resolve(ParcelFileDescriptor fd, DnsPacket packet) {
        if (tunnel != fd) return;
        // This UID is outside the allowlist. Bind each query to the current physical network.
        Network net = physicalNetwork();
        if (net == null || pending.size() >= 128) {
            fail(fd, packet);
            return;
        }
        CancellationSignal signal = new CancellationSignal();
        pending.add(signal);
        Runnable timeout = () -> {
            if (pending.remove(signal)) {
                signal.cancel();
                fail(fd, packet);
            }
        };
        main.postDelayed(timeout, 5000);
        try {
            DnsResolver.getInstance().rawQuery(net, packet.request.clone(), DnsResolver.FLAG_EMPTY,
                    getMainExecutor(), signal, new DnsResolver.Callback<byte[]>() {
                @Override public void onAnswer(byte[] answer, int rcode) {
                    main.removeCallbacks(timeout);
                    if (!pending.remove(signal) || tunnel != fd) return;
                    byte[] response = packet.reply(answer);
                    if (send(fd, response)) {
                        if ((response[31] & 15) == 2) failed.incrementAndGet();
                        else passed.incrementAndGet();
                    }
                }
                @Override public void onError(DnsResolver.DnsException e) {
                    main.removeCallbacks(timeout);
                    if (pending.remove(signal)) fail(fd, packet);
                }
            });
        } catch (RuntimeException e) {
            main.removeCallbacks(timeout);
            timeout.run();
        }
    }

    private void fail(ParcelFileDescriptor fd, DnsPacket p) {
        if (tunnel == fd) { failed.incrementAndGet(); send(fd, p.error(2)); }
    }

    private boolean send(ParcelFileDescriptor fd, byte[] bytes) {
        if (tunnel != fd) return false;
        try {
            if (Os.write(fd.getFileDescriptor(), bytes, 0, bytes.length) == bytes.length) return true;
        } catch (ErrnoException | IOException e) { /* Stopped or backpressure. */ }
        if (tunnel == fd) failed.incrementAndGet();
        return false;
    }

    private void closeTunnel() {
        ParcelFileDescriptor old = tunnel;
        tunnel = null; running = false; bypassUntil = 0;
        if (old != null) try { old.close(); } catch (IOException ignored) { }
        for (CancellationSignal signal : pending) signal.cancel();
        pending.clear();
        main.removeCallbacksAndMessages(null);
    }

    private void shutdown(String reason) {
        status = reason;
        closeTunnel();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onRevoke() { main.post(() -> shutdown("系统已断开 VPN")); }
    @Override public void onDestroy() {
        if (running) status = "已停止";
        closeTunnel();
        super.onDestroy();
    }
}
