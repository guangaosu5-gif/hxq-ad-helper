package com.hxq.adskip;

import java.util.Locale;
import java.util.regex.Pattern;

/** Shared, testable allowlist. Avoid loose substring matches on arbitrary UI text. */
final class AdRules {
    static final String APP = "com.babycloud.hanju";
    static final int NONE = 0, SKIP = 1, CLOSE = 2, SHORT = 3;
    private static final Pattern SPACE = Pattern.compile("[\\s\\u00a0\\u3000]+|[>›»]+$");
    private static final Pattern AD_SKIP = Pattern.compile("(?:跳过广告|广告跳过)(?:[0-9]{1,2}[sS秒]?)?");
    private static final Pattern SHORT_SKIP = Pattern.compile("跳过(?:[0-9]{1,2}[sS秒]?)?|[0-9]{1,2}[sS秒]?跳过");
    private static final Pattern ID_BUTTON = Pattern.compile("(?:(?:iv|tv|img|btn|layout)_)?(?:splash|ad|ads|advert|advertise|pause_ad|banner_ad|splash_ad|ad_splash|native_ad|unified_ad|float|tt|tt_ad|gdt|ksad)_(?:skip|close|dismiss)(?:_btn|_button|_view|_text|_iv|_tv|_icon)?|(?:skip|close)_(?:ad|ads|splash|advert)(?:_btn|_button)?");
    private static final Pattern ID_AREA = Pattern.compile("(?:(?:rl|ll|fl|iv|layout|view)_)?(?:(?:banner|native|pause|splash|feed|video_pause)_ad|ad_(?:banner|splash|pause|native|feed|root)|ad_container|advertisement)(?:_view|_layout|_container|_frame|_group)?|gm_media_view|mh_video_group");

    static boolean target(CharSequence pkg) { return pkg != null && APP.contentEquals(pkg); }
    static String id(String full) {
        if (full == null || full.length() > 160) return "";
        return full.substring(full.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
    }
    static String compact(CharSequence text) {
        if (text == null || text.length() == 0) return "";
        if (text.length() > 48) return "#";
        return SPACE.matcher(text.toString().trim()).replaceAll("");
    }
    private static int label(String s) {
        if (AD_SKIP.matcher(s).matches()) return SKIP;
        if (s.equals("关闭广告") || s.equals("广告关闭")) return CLOSE;
        return SHORT_SKIP.matcher(s).matches() ? SHORT : NONE;
    }
    private static boolean neutral(String s) {
        return s.isEmpty() || s.equals("关闭") || s.equals("×") || s.equalsIgnoreCase("X") || s.equals("✕");
    }
    static boolean curtain(int sdk, int welcomeId, int activeId, long now, long until, boolean safe, boolean allowed) {
        return sdk >= 34 && welcomeId >= 0 && welcomeId == activeId && now < until && safe && allowed;
    }
    static int button(String text, String desc, String id) {
        int a = label(text), b = label(desc);
        if ((a == NONE && !neutral(text)) || (b == NONE && !neutral(desc))) return NONE;
        boolean known = ID_BUTTON.matcher(id).matches();
        if (a == SKIP || b == SKIP) return SKIP;
        if (a == CLOSE || b == CLOSE) return CLOSE;
        if (known) return id.contains("skip") ? SKIP : CLOSE;
        return a == SHORT || b == SHORT ? SHORT : NONE;
    }
    static boolean badge(String s) {
        return s.equals("广告") || s.equalsIgnoreCase("UGdesk广告")
                || (s.endsWith("广告") && s.length() <= 6 && !s.contains("免")
                && !s.contains("跳过") && !s.contains("关闭") && !s.contains("看"));
    }
    static boolean slot(String id, String desc) {
        return desc.equals("NativeVideoAdView") || ID_AREA.matcher(id).matches();
    }
    static boolean landing(String s) {
        return s.contains("点击到落地页") || s.contains("点击跳转至网页") || s.contains("摇一摇或点击了解详情")
                || s.contains("跳转详情页或第三方应用") || s.contains("跳转到详情页或第三方应用") || s.contains("跳转至详情页或第三方应用");
    }
    static boolean modalPrompt(String s) {
        return s.equals("确认支付") || s.contains("后可领取") || s.contains("同意并继续")
                || s.contains("放弃奖励") || s.contains("继续观看广告") || s.contains("奖励将在") || s.contains("秒后获得奖励");
    }
    static boolean protectedPrompt(String s) {
        return modalPrompt(s) || s.equals("立即观看") || s.equals("会员免广告")
                || s.contains("观看广告解锁") || s.contains("广告后播放剧集");
    }
    static boolean isSlotCloseId(String id) {
        return id.equals("unified_ad_close") || id.equals("iv_float_close");
    }
    static boolean canClick(int kind, boolean adContext, boolean topRight, boolean protectedPrompt) {
        return !protectedPrompt && (kind == SKIP || kind == CLOSE || (kind == SHORT && adContext && topRight));
    }
}
