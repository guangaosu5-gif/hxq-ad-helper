package com.hxq.adskip;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lightweight HTTPS update check against GitHub Pages manifest with GitHub Releases fallback. */
final class UpdateChecker {
    static final String SITE_URL = "https://guangaosu5-gif.github.io/hxq-ad-helper/";
    static final String PAGES_JSON = SITE_URL + "version.json";
    static final String GITHUB_API = "https://api.github.com/repos/guangaosu5-gif/hxq-ad-helper/releases/latest";
    private static final String GITHUB_PREFIX = "https://github.com/guangaosu5-gif/hxq-ad-helper/";
    private static final int MAX_BYTES = 65536;
    private static final Pattern NUM = Pattern.compile("[0-9]+");

    static final class Info {
        final int code;
        final String version, notes, downloadUrl, pageUrl;
        Info(int code, String version, String notes, String downloadUrl, String pageUrl) {
            this.code = code;
            this.version = version;
            this.notes = notes;
            this.downloadUrl = downloadUrl;
            this.pageUrl = pageUrl;
        }
    }

    static Info fetchLatest(int currentCode, String currentVersion) {
        Info pages = parsePagesJson(fetchText(PAGES_JSON));
        if (isNewer(pages, currentCode, currentVersion)) return pages;
        Info github = parseGithubRelease(fetchText(GITHUB_API));
        if (isNewer(github, currentCode, currentVersion)) return github;
        return pages != null ? pages : github;
    }

    static boolean isNewer(Info remote, int currentCode, String currentVersion) {
        if (remote == null) return false;
        if (remote.code > 0 && currentCode > 0 && remote.code != currentCode) return remote.code > currentCode;
        return compareVersion(remote.version, currentVersion) > 0;
    }

    static int compareVersion(String a, String b) {
        String[] pa = cleanVersion(a).split("\\.");
        String[] pb = cleanVersion(b).split("\\.");
        int max = Math.max(pa.length, pb.length);
        for (int i = 0; i < max; i++) {
            int va = i < pa.length ? leadingInt(pa[i]) : 0;
            int vb = i < pb.length ? leadingInt(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    static String cleanVersion(String v) {
        if (v == null) return "";
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1).trim();
        return s;
    }

    private static int leadingInt(String s) {
        Matcher m = NUM.matcher(s);
        if (!m.find()) return 0;
        try { return Integer.parseInt(m.group()); } catch (NumberFormatException e) { return 0; }
    }

    static String safeUrl(String url, String fallback) {
        if (url == null) return fallback;
        String s = url.trim();
        if (s.length() > 300) return fallback;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) <= 32) return fallback;
        if (s.startsWith(SITE_URL) || s.startsWith(GITHUB_PREFIX)) return s;
        return fallback;
    }

    static Info parsePagesJson(String json) {
        if (json == null || json.isEmpty()) return null;
        String version = cleanVersion(jsonString(json, "versionName"));
        if (version.isEmpty()) return null;
        int code = jsonInt(json, "versionCode");
        String notes = summarize(jsonString(json, "notes"));
        String pageUrl = safeUrl(jsonString(json, "pageUrl"), SITE_URL);
        String downloadUrl = safeUrl(jsonString(json, "downloadUrl"), pageUrl);
        return new Info(code, version, notes, downloadUrl, pageUrl);
    }

    static Info parseGithubRelease(String json) {
        if (json == null || json.isEmpty()) return null;
        String version = cleanVersion(jsonString(json, "tag_name"));
        if (version.isEmpty()) return null;
        String pageUrl = safeUrl(jsonString(json, "html_url"), SITE_URL);
        String apkUrl = findApkUrl(json);
        String downloadUrl = safeUrl(apkUrl, pageUrl);
        String notes = summarize(jsonString(json, "body"));
        return new Info(0, version, notes, downloadUrl, pageUrl);
    }

    private static String findApkUrl(String json) {
        Matcher m = Pattern.compile("\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.apk)\"").matcher(json);
        return m.find() ? unescape(m.group(1)) : null;
    }

    private static int jsonInt(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*([0-9]{1,9})").matcher(json);
        if (!m.find()) return 0;
        try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException e) { return 0; }
    }

    private static String jsonString(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        return m.find() ? unescape(m.group(1)) : "";
    }

    private static String unescape(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                if (next == 'n') out.append('\n');
                else if (next == 'r') { /* skip */ }
                else if (next == 't') out.append(' ');
                else if (next == 'u' && i + 4 < s.length()) {
                    try {
                        out.append((char)Integer.parseInt(s.substring(i + 1, i + 5), 16));
                        i += 4;
                    } catch (NumberFormatException e) { out.append(next); }
                } else out.append(next);
            } else out.append(c);
        }
        return out.toString();
    }

    private static String summarize(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "发现新版本，建议覆盖安装更新。";
        StringBuilder out = new StringBuilder();
        for (String line : raw.split("\n")) {
            String s = line.replaceAll("[#*`>]+", "").trim();
            if (s.startsWith("- ")) s = s.substring(2).trim();
            if (s.length() < 4 || s.startsWith("http")) continue;
            if (out.length() > 0) out.append('\n');
            out.append(s);
            if (out.length() >= 110) break;
        }
        String res = out.toString().trim();
        if (res.isEmpty()) return "发现新版本，建议覆盖安装更新。";
        return res.length() > 140 ? res.substring(0, 140) + "…" : res;
    }

    private static String fetchText(String target) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection)new URL(target).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "HXQAdHelper");
            if (conn.getResponseCode() != 200) return null;
            try (InputStream in = conn.getInputStream(); ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[4096];
                int n, total = 0;
                while ((n = in.read(chunk)) > 0) {
                    total += n;
                    if (total > MAX_BYTES) break;
                    buf.write(chunk, 0, n);
                }
                return new String(buf.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
