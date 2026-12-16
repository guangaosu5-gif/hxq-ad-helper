package com.hxq.adskip;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.IBinder;
import android.view.Display;
import android.view.Gravity;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost;
import android.view.WindowManager;
import android.widget.TextView;

/** Android 14+. The surface follows one app window and cannot float over other apps. */
final class AdCover {
    private SurfaceControlViewHost host;
    private SurfaceControlViewHost.SurfacePackage surface;
    private final Rect area = new Rect();
    private int parentId = -1;

    boolean show(AccessibilityService service, int windowId, Rect box, boolean welcome, Runnable reveal) {
        if (parentId == windowId && host != null && area.equals(box)) return false;
        close();
        try {
            Display screen = service.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            if (screen == null || box.isEmpty()) return false;
            Context ui = service.createWindowContext(screen, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null);
            host = new SurfaceControlViewHost(ui, screen, new android.os.Binder());
            TextView label = new TextView(ui);
            label.setText(welcome ? "等待韩小圈首页\n\n轻触显示启动画面" : "已隐藏广告  ·  轻触显示");
            label.setContentDescription(welcome ? "已遮挡启动画面，点按恢复显示" : "广告区域已遮挡，点按恢复显示");
            label.setTextSize(14);
            label.setGravity(Gravity.CENTER);
            label.setTextColor(Color.WHITE);
            label.setBackgroundColor(0xff192535);
            label.setOnClickListener(v -> v.post(reveal));
            host.setView(label, box.width(), box.height());
            surface = host.getSurfacePackage();
            if (surface == null) { close(); return false; }
            SurfaceControl sc = surface.getSurfaceControl();
            service.attachAccessibilityOverlayToWindow(windowId, sc);
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                tx.setPosition(sc, box.left, box.top).setLayer(sc, 1).setVisibility(sc, true).apply();
            }
            area.set(box);
            parentId = windowId;
            return true;
        } catch (RuntimeException e) {
            close();
            android.util.Log.w("HXQ_SKIP", "cover error: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            AdSkipService.note("此系统未能显示遮挡层");
            return false;
        }
    }

    void close() {
        parentId = -1;
        if (surface != null) {
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                SurfaceControl sc = surface.getSurfaceControl();
                if (sc.isValid()) tx.setVisibility(sc, false).reparent(sc, null).apply();
            } catch (RuntimeException ignored) { /* window already gone */ }
            surface.release();
            surface = null;
        }
        if (host != null) { host.release(); host = null; }
    }
}
