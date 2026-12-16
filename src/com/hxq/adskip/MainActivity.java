package com.hxq.adskip;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private static final int VPN_REQUEST = 91;
    private TextView filterState, stats, serviceState, actions, message, restrictedHint;
    private Button vpn, bypass, launch, appInfo;
    private SharedPreferences prefs;
    private boolean waiting, available, configured;
    private final Runnable tick = new Runnable() {
        public void run() { render(); filterState.postDelayed(this, 1000); }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("cfg", MODE_PRIVATE);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(dp(20), dp(24), dp(20), dp(32));
        scroll.addView(page);
        text(page, "韩小圈广告助手", 25, R.color.ink, true);
        text(page, "仅作用于韩小圈  ·  2.5", 14, R.color.subtle, false);

        LinearLayout dns = card(page);
        filterState = text(dns, "本地过滤", 19, R.color.ink, true);
        text(dns, "在广告加载前拦截已知域名。使用系统 VPN 通道，只处理韩小圈的 DNS 查询。普通查询交给当前网络，视频直连。", 14, R.color.subtle, false);
        stats = text(dns, "", 14, R.color.accent, true);
        vpn = button(dns, "开启本地过滤", true, v -> toggleVpn());
        bypass = button(dns, "放行 30 秒（解锁 1080P）", false, v -> toggleBypass());
        bypass.setVisibility(View.GONE);
        message = text(dns, "", 14, R.color.danger, false);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        message.setVisibility(View.GONE);
        text(dns, "与其他 VPN 二选一。看剧时也可下拉通知栏一键放行 30 秒解锁 1080P。", 13, R.color.subtle, false);

        LinearLayout ui = card(page);
        text(ui, "页面辅助", 19, R.color.ink, true);
        serviceState = text(ui, "", 14, R.color.subtle, false);
        text(ui, "可选。读取韩小圈前台控件，只点明确的广告跳过或关闭按钮。页面文字仅在本机即时处理。", 14, R.color.subtle, false);
        setting(ui, "启用页面辅助", "enabled");
        if (Build.VERSION.SDK_INT >= 34) {
            setting(ui, "遮挡启动画面", "welcome");
            setting(ui, "遮挡已识别的广告区域", "mask");
            text(ui, "启动遮挡最多 12 秒，进入首页自动消失。轻触遮挡层可显示原内容。", 13, R.color.subtle, false);
        }
        actions = text(ui, "", 13, R.color.subtle, false);
        if (Build.VERSION.SDK_INT >= 33) {
            restrictedHint = text(ui, "若无障碍设置提示「受限设置」，请先打开应用信息，点右上角「⋮」允许受限设置，再回到无障碍开启。", 13, R.color.subtle, false);
            appInfo = button(ui, "打开应用信息（允许受限设置）", false, v -> {
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null)));
                } catch (RuntimeException e) { toast("请在系统设置中打开本应用信息"); }
            });
        }
        button(ui, "打开无障碍设置", false, v -> {
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
            catch (RuntimeException e) { toast("请到手机设置中搜索无障碍"); }
        });
        launch = button(page, "打开韩小圈", true, v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage(AdRules.APP);
            try { if (i != null) startActivity(i); else toast("未找到韩小圈"); }
            catch (RuntimeException e) { toast("请从桌面打开韩小圈"); }
        });
        text(page, "部分内置推广仍可能显示。若视频卡在加载页，可先停止过滤。1080P 与会员权益以韩小圈实际提供为准。", 13, R.color.subtle, false);
        setContentView(scroll);
    }

    private boolean serviceSelected() {
        String list = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (list == null) return false;
        ComponentName name = new ComponentName(this, AdSkipService.class);
        for (String s : list.split(":")) if (name.equals(ComponentName.unflattenFromString(s))) return true;
        return false;
    }

    @Override protected void onResume() {
        super.onResume();
        available = getPackageManager().getLaunchIntentForPackage(AdRules.APP) != null;
        launch.setEnabled(available);
        launch.setText(available ? "打开韩小圈" : "请先安装韩小圈");
        configured = serviceSelected();
        filterState.removeCallbacks(tick);
        tick.run();
    }
    @Override protected void onPause() { filterState.removeCallbacks(tick); super.onPause(); }

    private void render() {
        boolean up = FilterService.running;
        int left = up ? FilterService.bypassSecondsLeft() : 0;
        filterState.setText(!up ? "本地过滤 · " + FilterService.status : left > 0 ? "临时放行中 · 剩余 " + left + " 秒" : "本地过滤已开启");
        filterState.setTextColor(getColor(!up ? R.color.ink : left > 0 ? R.color.danger : R.color.accent));
        vpn.setEnabled(!waiting && (available || up));
        String label = up ? "停止过滤" : "开启本地过滤";
        if (!label.contentEquals(vpn.getText())) vpn.setText(label);
        bypass.setVisibility(up ? View.VISIBLE : View.GONE);
        String bLabel = left > 0 ? "立即恢复拦截（剩余 " + left + " 秒）" : "放行 30 秒（解锁 1080P）";
        if (!bLabel.contentEquals(bypass.getText())) bypass.setText(bLabel);
        int bad = FilterService.failed.get();
        stats.setText(up ? "已拦 " + FilterService.denied.get() + " 次  ·  放行 " + FilterService.passed.get() + " 次  ·  异常 " + bad + " 次"
                : "内置 " + DnsPacket.ruleCount() + " 条广告域名规则");
        boolean on = prefs.getBoolean("enabled", true);
        boolean connected = AdSkipService.connected;
        serviceState.setText(!on ? "已暂停" : connected ? "已连接" : configured ? "等待系统连接" : "请在无障碍设置中开启「韩小圈广告跳过服务」");
        serviceState.setTextColor(getColor(connected && on ? R.color.accent : R.color.subtle));
        actions.setVisibility(on && connected ? View.VISIBLE : View.GONE);
        actions.setText("本次运行  ·  点击请求 " + AdSkipService.clicks + " 次  ·  遮挡请求 " + AdSkipService.covers + " 次\n" + AdSkipService.last);
        if (restrictedHint != null && appInfo != null) {
            int vis = (!connected && !configured) ? View.VISIBLE : View.GONE;
            restrictedHint.setVisibility(vis);
            appInfo.setVisibility(vis);
        }
    }

    private void toggleVpn() {
        message.setVisibility(View.GONE);
        if (FilterService.running) {
            stopService(new Intent(this, FilterService.class));
            return;
        }
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            NetworkCapabilities active = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (active != null && active.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                error("当前有其他 VPN 连接。请先断开该连接，或只用页面辅助。");
                return;
            }
            Intent permission = VpnService.prepare(this);
            if (permission == null) startFilter();
            else { waiting = true; startActivityForResult(permission, VPN_REQUEST); }
        } catch (RuntimeException e) { waiting = false; error("请检查系统 VPN 设置"); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != VPN_REQUEST) return;
        waiting = false;
        if (result == RESULT_OK) startFilter();
        else error("连接请求已取消，域名过滤保持关闭。");
    }

    private void toggleBypass() {
        if (!FilterService.running) return;
        String action = FilterService.bypassSecondsLeft() > 0 ? FilterService.RESUME : FilterService.PAUSE;
        try {
            startService(new Intent(this, FilterService.class).setAction(action));
            filterState.postDelayed(this::render, 120);
        } catch (RuntimeException e) { toast("操作失败，请重试"); }
    }

    private void startFilter() {
        try { startForegroundService(new Intent(this, FilterService.class).setAction(FilterService.START)); }
        catch (RuntimeException e) { error("本地过滤启动失败，请检查 VPN 设置"); }
    }
    private void error(String s) { message.setText(s); message.setVisibility(View.VISIBLE); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout card(LinearLayout page) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(getColor(R.color.card));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(16);
        page.addView(card, lp);
        return card;
    }
    private TextView text(LinearLayout parent, String copy, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(copy); t.setTextSize(sp); t.setTextColor(getColor(color));
        t.setLineSpacing(0, 1.14f); t.setPadding(0, dp(4), 0, dp(4));
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        parent.addView(t, -1, -2);
        return t;
    }
    private Button button(LinearLayout parent, String label, boolean primary, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(label); b.setTextSize(16); b.setAllCaps(false); b.setMinHeight(dp(56));
        b.setBackgroundTintList(ColorStateList.valueOf(getColor(primary ? R.color.accent : R.color.wash)));
        b.setTextColor(getColor(primary ? R.color.onaccent : R.color.accent));
        b.setOnClickListener(action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8); parent.addView(b, lp);
        return b;
    }
    private void setting(LinearLayout parent, String label, String key) {
        Switch s = new Switch(this);
        s.setMinHeight(dp(52)); s.setText(label); s.setTextSize(15); s.setSwitchPadding(dp(12));
        s.setTextColor(getColor(R.color.ink)); s.setChecked(prefs.getBoolean(key, true));
        s.setOnCheckedChangeListener((v, checked) -> { prefs.edit().putBoolean(key, checked).apply(); render(); });
        parent.addView(s, -1, -2);
    }
}
