package com.hxq.adskip;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** IPv4/UDP for the local virtual DNS and emulator-injected fallback DNS addresses routed to TUN. */
final class DnsPacket {
    static final String LOCAL = "192.0.2.1";
    static final String DNS = "192.0.2.2";
    static final String DNS2 = "192.0.2.3";
    // Virtual DNS + pure public/emulator fallback DNS IPs (e.g. MuMu injects 119.29.29.29 into netd).
    static final String[] ROUTED_DNS = {
            DNS, DNS2,
            "119.29.29.29", "223.5.5.5", "223.6.6.6",
            "114.114.114.114", "114.114.115.115",
            "8.8.8.8", "8.8.4.4", "10.0.2.3"
    };
    private static final int[] ROUTED_IPS = {
            0xc0000202, 0xc0000203,
            0x771d1d1d, 0xdf050505, 0xdf060606,
            0x72727272, 0x72727373,
            0x08080808, 0x08080404, 0x0a000203
    };
    static final int MTU = 8192;
    // Only ad-specific zones. Never blanket-block shared video CDNs or app domains.
    private static final Set<String> ZONES = new HashSet<>(Arrays.asList(
            "pangolin-sdk-toutiao.com", "pangolin-sdk-toutiao-b.com", "pangolin-sdk-toutiao1.com",
            "pglstatp-toutiao.com", "pglstatp-toutiao-b.com", "pangolin.snssdk.com", "pangle.io",
            "gdt.qq.com", "e.qq.com", "ad.qq.com", "ugdtimg.com", "gdtimg.com", "gdt.gtimg.com",
            "adkwai.com", "adukwai.com", "ad.gifshow.com", "ad.gif.kuaishou.com", "e.kuaishou.com",
            "mobads.baidu.com", "mobads-logs.baidu.com", "cpro.baidu.com", "pos.baidu.com",
            "eclick.baidu.com", "cpro.baidustatic.com", "dup.baidustatic.com", "cbjs.baidu.com",
            "tanx.com", "adashx.ut.taobao.com", "ads.union.jd.com", "jads.jd.com", "jadserve.postrelease.com",
            "ads-marketing-vivofs.vivo.com.cn", "adsdk.vivo.com.cn", "st-ads-jssdk.vivo.com.cn",
            "ads-api.vivo.com", "ads-marketing-vivofs.vivo.com.cn.ctdns.cn",
            "adnet.vivo.com.cn", "adreq.vivo.com.cn", "sigmob.cn",
            "adashx.m.taobao.com", "adashx.ut.uc.cn", "pangle-b.io", "adnxs.com", "gdtadx.com",
            "domob.cn", "domob.org", "adsmogo.com", "adform.net", "ad-scope.com.cn", "beizi.biz",
            "anythinktech.com", "ad.bayescom.com", "admobile.top", "admarketplace.net",
            "adsame.com", "adview.cn", "adview.com", "adchina.com", "admaster.com.cn",
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
            "maplehaze.cn", "csjplatform.com", "e.kuaishou.cn", "ulog-sdk.gifshow.com",
            "ulog-sdk.ksapisrv.com", "kskwai.com", "gskwai.com", "zt.gifshow.com",
            "kuaishouzt.com", "kwaizt.com", "adprod.cn", "adfunlink.com",
            "jadyun.com", "dsp-x.jd.com", "janapi.jd.com", "adnyg.com",
            "atdplus.cn", "adintl.cn", "vlion.cn", "advlion.com",
            "shenshiads.com", "ubixioe.com", "aiclk.com", "qchannel01.cn",
            "qchannel03.cn", "yunxish.com", "ads-adnet-drcn.cloud.honor.com",
            "metrics-ad-drcn.dt.hihonorcloud.com", "miaozhen.com", "fancyapi.com",
            "domobcdn.com", "domob.com.cn", "ugdesk.com", "ugdesk.cn",
            "leadmoad.com", "mentamob.com", "ctjpqg.cn", "rjche.com", "buluken.com",
            "etoolads.cn", "1rtb.com", "1rtb.net", "kwd.inkuai.com", "g-api.kwai.com",
            "iggrowth.cn", "mergex.cn", "statisticslinks.com", "metricslinks.com",
            "dmrtb.com", "hc-ssp.sm.cn", "huichuan.sm.cn", "sdk-log.partner.sm.cn",
            "guanggao-prod.cn-shanghai.log.aliyuncs.com", "fancydsp.com", "ydmob.com",
            "funlinkads.com", "66mobi.com", "adwangmai.com", "zhangyuyidong.cn",
            "hubcloud.com.cn", "medproad.com", "analytics.oceanengine.com",
            "toblog.ctobsnssdk.com", "log.snssdk.com", "log.zijieapi.com",
            "xlog.jd.com", "gravity-engine.com", "smartdigimkt.com"));

    private static final Set<String> LABELS = new HashSet<>(Arrays.asList(
            "adsdk", "adserver", "adservice", "adreq", "ad-request", "ad-delivery", "adunion", "ad-api",
            "ads-api", "adnetwork", "mobileads", "adexchange", "adstatic", "adclick", "adx", "adslot"));

    static int ruleCount() { return ZONES.size() + LABELS.size(); }

    static boolean blocked(String host) {
        host = host.toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        int first = host.indexOf('.');
        if (first > 0 && host.indexOf('.', first + 1) > first && LABELS.contains(host.substring(0, first))) return true;
        while (!ZONES.contains(host)) {
            int dot = host.indexOf('.');
            if (dot < 0) return false;
            host = host.substring(dot + 1);
        }
        return true;
    }

    final byte[] request;
    final boolean block;
    private final byte[] addresses;
    private final int port, questionEnd;

    private DnsPacket(byte[] packet, int n, int offset, int end, String host) {
        addresses = Arrays.copyOfRange(packet, 12, 20);
        port = u16(packet, offset - 8);
        request = Arrays.copyOfRange(packet, offset, n);
        questionEnd = end - offset;
        block = blocked(host);
    }

    private static boolean routedDnsIp(int ip) {
        for (int target : ROUTED_IPS) if (ip == target) return true;
        return false;
    }

    static DnsPacket parse(byte[] p, int n) {
        if (n < 45 || n > p.length || n > MTU || (p[0] & 0xf0) != 0x40 || p[9] != 17) return null;
        int ip = (p[0] & 15) * 4;
        int dstIp = (u16(p, 16) << 16) | u16(p, 18);
        if (ip < 20 || ip + 25 > n || u16(p, 2) != n || (u16(p, 6) & 0x3fff) != 0
                || !routedDnsIp(dstIp) || u16(p, ip + 2) != 53
                || u16(p, ip + 4) != n - ip || u16(p, ip) == 0) return null;
        int dns = ip + 8;
        // Accept a single ordinary question, with or without EDNS. Reject compressed or malformed names.
        if ((p[dns + 2] & 0xf8) != 0 || u16(p, dns + 4) != 1 || u16(p, dns + 6) != 0
                || u16(p, dns + 8) != 0 || u16(p, dns + 10) > 1) return null;
        int i = dns + 12;
        StringBuilder name = new StringBuilder();
        while (i < n && p[i] != 0) {
            int size = p[i++] & 255;
            if (size > 63 || i + size > n) return null;
            if (name.length() > 0) name.append('.');
            for (int j = 0; j < size; j++) {
                int c = p[i++] & 255;
                if (c <= 32 || c >= 127 || c == '.') return null;
                name.append((char)c);
            }
            if (name.length() > 253) return null;
        }
        if (i + 5 > n || u16(p, i + 3) != 1) return null;
        int end = i + 5;
        if (u16(p, dns + 10) == 0) {
            if (n != end) return null;
        } else if (end + 11 > n || p[end] != 0 || u16(p, end + 1) != 41
                || end + 11 + u16(p, end + 9) != n) return null;
        return new DnsPacket(p, n, dns, end, name.toString());
    }

    byte[] error(int rcode) {
        byte[] result = Arrays.copyOf(request, questionEnd);
        result[2] = (byte)(0x80 | (request[2] & 1));
        result[3] = (byte)(0x80 | (request[3] & 16) | rcode);
        Arrays.fill(result, 6, 12, (byte)0);
        return wrap(result);
    }

    byte[] blockedReply() {
        // 1-second negative SOA TTL: absorbs sub-second retry bursts while recovering immediately on bypass.
        byte[] data = Arrays.copyOf(request, questionEnd + 34);
        data[2] = (byte)(0x80 | (request[2] & 1));
        data[3] = (byte)(0x83 | (request[3] & 16));
        Arrays.fill(data, 6, 12, (byte)0);
        Arrays.fill(data, questionEnd, data.length, (byte)0);
        put16(data, 8, 1);
        int i = questionEnd;
        put16(data, i, 0xc00c); put16(data, i + 2, 6); put16(data, i + 4, 1);
        put16(data, i + 8, 1); put16(data, i + 10, 22);
        // Two root labels then serial, refresh, retry, expire, minimum (32-bit fields).
        put16(data, i + 16, 1); put16(data, i + 20, 60); put16(data, i + 24, 30);
        put16(data, i + 28, 120); put16(data, i + 32, 1);
        return wrap(data);
    }

    byte[] reply(byte[] answer) {
        if (answer == null || answer.length < questionEnd || answer.length > MTU - 28
                || (answer[2] & 0x80) == 0 || u16(answer, 4) != 1) return error(2);
        // Android's resolver can rewrite the transaction ID and randomize label case.
        for (int i = 12; i < questionEnd; ++i) {
            if (answer[i] != request[i] && (i >= questionEnd - 4 || lower(answer[i]) != lower(request[i]))) return error(2);
        }
        byte[] copy = answer.clone();
        copy[0] = request[0]; copy[1] = request[1];
        System.arraycopy(request, 12, copy, 12, questionEnd - 12);
        return wrap(copy);
    }

    private static int lower(byte b) { return (b >= 'A' && b <= 'Z') ? b + 32 : b; }

    private byte[] wrap(byte[] data) {
        byte[] out = new byte[28 + data.length];
        out[0] = 0x45; out[8] = 64; out[9] = 17;
        put16(out, 2, out.length);
        System.arraycopy(addresses, 4, out, 12, 4);
        System.arraycopy(addresses, 0, out, 16, 4);
        put16(out, 10, checksum(out, 0, 20, 0));
        put16(out, 20, 53); put16(out, 22, port); put16(out, 24, data.length + 8);
        System.arraycopy(data, 0, out, 28, data.length);
        int sum = checksum(out, 12, out.length, 17 + data.length + 8);
        put16(out, 26, sum == 0 ? 65535 : sum);
        return out;
    }

    private static int u16(byte[] p, int i) { return ((p[i] & 255) << 8) | (p[i + 1] & 255); }
    private static void put16(byte[] p, int i, int n) { p[i] = (byte)(n >>> 8); p[i + 1] = (byte)n; }
    private static int checksum(byte[] p, int start, int end, int sum) {
        int i = start;
        for (; i + 1 < end; i += 2) sum += u16(p, i);
        if (i < end) sum += (p[i] & 255) << 8;
        while (sum > 65535) sum = (sum & 65535) + (sum >>> 16);
        return (~sum) & 65535;
    }
}
