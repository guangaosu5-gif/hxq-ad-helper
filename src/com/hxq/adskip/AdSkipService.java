package com.hxq.adskip;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;

public final class AdSkipService extends AccessibilityService {
    static boolean connected;
    static int clicks, covers;
    static String last = "等待可识别的广告";
    private SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable work = this::scan;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (p, key) -> reset();
    private int splash = -1, revealWindow = -1;
    private long watchUntil, clickAfter, showAfter, welcomeUntil;
    private int lastWelcome = -1;
    private AdCover cover;
    private boolean scheduled;

    static void note(String action) { last = action; android.util.Log.i("HXQ_SKIP", action); }

    @Override protected void onServiceConnected() {
        prefs = getSharedPreferences("cfg", MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(listener);
        connected = true;
        note("页面辅助已连接");
    }

    private boolean enabled() { return prefs != null && prefs.getBoolean("enabled", true) && FilterService.bypassSecondsLeft() == 0; }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || !AdRules.target(event.getPackageName()) || !enabled()) { reset(); return; }
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            String cls = String.valueOf(event.getClassName());
            if (cls.endsWith("Activity")) {
                splash = cls.equals(AdRules.APP + ".ui.activity.WelcomeActivity") ? event.getWindowId() : -1;
                if (splash != lastWelcome) {
                    hide();
                    lastWelcome = splash;
                    welcomeUntil = splash >= 0 ? SystemClock.uptimeMillis() + 12000 : 0;
                }
            }
            watchUntil = SystemClock.uptimeMillis() + 7500;
        }
        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_SCROLLED) hide();
        if (!scheduled) schedule(60);
    }

    private void schedule(long ms) {
        scheduled = true;
        handler.postDelayed(work, ms);
    }

    private static boolean valid(AccessibilityNodeInfo n, int window) {
        return n != null && n.getWindowId() == window && AdRules.target(n.getPackageName());
    }

    private static Rect bounds(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        if (Build.VERSION.SDK_INT >= 34) n.getBoundsInWindow(r);
        else n.getBoundsInScreen(r);
        return r;
    }

    private void scan() {
        scheduled = false;
        if (!enabled()) { reset(); return; }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) { hide(); return; }
        try {
            if (!AdRules.target(root.getPackageName()) || !root.isVisibleToUser()) { reset(); return; }
            Page page = new Page(root);
            if (page.frame.isEmpty()) { hide(); return; }
            page.inspect(root, 0);
            long now = SystemClock.uptimeMillis();
            if (page.modal || page.truncated || !enabled()) { hide(); return; }
            boolean isSplash = page.id == splash;
            boolean clicked = false;
            if (now >= clickAfter) {
                for (AccessibilityNodeInfo n : page.buttons) {
                    if (tryButton(n, page, isSplash)) {
                        clicked = true;
                        clickAfter = now + 1800;
                        clicks++;
                        note("已请求点击明确的广告按钮");
                        break;
                    }
                }
            }
            boolean welcome = AdRules.curtain(Build.VERSION.SDK_INT, splash, page.id, now, welcomeUntil,
                    !page.prompt && !page.truncated, prefs.getBoolean("welcome", true));
            Rect area = welcome ? page.frame : (prefs.getBoolean("mask", true) ? page.ad : null);
            if ((welcome || !clicked) && Build.VERSION.SDK_INT >= 34 && area != null
                    && (revealWindow != page.id || now >= showAfter) && foreground(page.id)) {
                if (cover == null) cover = new AdCover();
                int id = page.id;
                if (cover.show(this, id, area, welcome, () -> {
                    revealWindow = id; showAfter = SystemClock.uptimeMillis() + 60000;
                    hide(); note("本窗口暂停遮挡 60 秒");
                })) { covers++; note("已请求遮挡识别到的广告区域"); }
            } else hide();
            if (clicked || cover != null || now < watchUntil) schedule(clicked ? 210 : (cover != null ? 500 : 320));
        } catch (RuntimeException e) {
            hide();
            note("页面已切换，等待下一次窗口更新");
        } finally { root.recycle(); }
    }

    private boolean foreground(int window) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        try { return enabled() && valid(root, window) && root.isVisibleToUser(); }
        finally { if (root != null) root.recycle(); }
    }

    private static int buttonKind(AccessibilityNodeInfo n) {
        return AdRules.button(AdRules.compact(n.getText()), AdRules.compact(n.getContentDescription()), AdRules.id(n.getViewIdResourceName()));
    }

    private boolean tryButton(AccessibilityNodeInfo n, Page p, boolean launch) {
        if (!n.refresh() || !valid(n, p.id) || !n.isVisibleToUser() || !n.isEnabled() || n.isEditable() || n.isPassword()) return false;
        Rect r = bounds(n);
        Rect f = p.frame;
        if (r.isEmpty() || !f.contains(r) || r.width() > f.width() * 0.5 || r.height() > f.height() * 0.22) return false;
        boolean corner = r.centerX() > f.left + f.width() * 0.60 && r.centerY() < f.top + f.height() * 0.30;
        int kind = buttonKind(n);
        String viewId = AdRules.id(n.getViewIdResourceName());
        boolean allow = AdRules.canClick(kind, launch || p.landing || p.badge || p.ad != null, corner, p.prompt)
                || (!p.modal && kind == AdRules.CLOSE && AdRules.isSlotCloseId(viewId));
        if (!allow) return false;
        // A large parent or an adjacent 'open' button can be the ad's landing page.
        if (!n.isClickable()) {
            AccessibilityNodeInfo parent = n.getParent();
            if (!valid(parent, p.id) || !parent.isClickable() || !parent.isEnabled() || !parent.isVisibleToUser()
                    || parent.getChildCount() != 1 || parent.isEditable() || parent.isPassword()) return false;
            Rect outer = bounds(parent);
            if (!f.contains(outer) || !outer.contains(r) || outer.width() > 2 * r.width() || outer.height() > 3 * r.height()
                    || outer.width() > f.width() / 2 || outer.height() > f.height() / 5) return false;
            if (buttonKind(parent) == AdRules.NONE && (!AdRules.compact(parent.getText()).isEmpty()
                    || !AdRules.compact(parent.getContentDescription()).isEmpty())) return false;
            n = parent;
        }
        return foreground(p.id) && n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    private static final class Page {
        final int id;
        final Rect frame;
        final ArrayList<AccessibilityNodeInfo> buttons = new ArrayList<>();
        int visits;
        boolean badge, landing, prompt, modal, truncated;
        Rect ad;
        Page(AccessibilityNodeInfo root) { id = root.getWindowId(); frame = bounds(root); }

        void inspect(AccessibilityNodeInfo n, int depth) {
            if (modal || truncated || !valid(n, id)) return;
            if (depth > 48 || ++visits > 400) { truncated = true; return; }
            if (n.isPassword() || n.isEditable()) return;
            if (n.isVisibleToUser()) {
                String text = AdRules.compact(n.getText()), desc = AdRules.compact(n.getContentDescription());
                String view = AdRules.id(n.getViewIdResourceName());
                if (AdRules.modalPrompt(text) || AdRules.modalPrompt(desc)) { modal = true; prompt = true; return; }
                if (AdRules.protectedPrompt(text) || AdRules.protectedPrompt(desc)) prompt = true;
                boolean logo = AdRules.badge(text) || AdRules.badge(desc);
                badge |= logo;
                landing |= AdRules.landing(text) || AdRules.landing(desc);
                if (AdRules.button(text, desc, view) != AdRules.NONE && buttons.size() < 8) buttons.add(n);
                if (AdRules.slot(view, desc)) mark(bounds(n));
                else if (logo && (text.toLowerCase(java.util.Locale.ROOT).contains("ugdesk")
                        || desc.toLowerCase(java.util.Locale.ROOT).contains("ugdesk"))) {
                    AccessibilityNodeInfo parent = n;
                    for (int i = 0; i < 3; ++i) {
                        parent = parent.getParent();
                        if (!valid(parent, id) || parent.isScrollable()) break;
                        if (mark(bounds(parent))) break;
                    }
                }
            }
            int count = n.getChildCount();
            if (count > 400) { truncated = true; return; }
            for (int i = 0; i < count && !modal && !truncated; ++i) inspect(n.getChild(i), depth + 1);
        }

        boolean mark(Rect r) {
            if (r.isEmpty() || !frame.contains(r) || r.width() < frame.width() * 0.36 || r.height() < 60
                    || r.height() > frame.height() * 0.52) return false;
            if (ad == null || r.top < ad.top) ad = r;
            return true;
        }
    }

    private void hide() { if (cover != null) { cover.close(); cover = null; } }
    private void reset() {
        handler.removeCallbacks(work); scheduled = false; watchUntil = 0; splash = lastWelcome = -1; welcomeUntil = 0;
        hide();
    }
    @Override public void onInterrupt() { reset(); }
    private void disconnect() {
        reset(); connected = false;
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(listener);
        prefs = null;
    }
    @Override public boolean onUnbind(Intent intent) { disconnect(); return super.onUnbind(intent); }
    @Override public void onDestroy() { disconnect(); super.onDestroy(); }
}
