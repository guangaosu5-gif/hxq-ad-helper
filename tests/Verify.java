package com.hxq.adskip;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

public class Verify {
    private static int tests;
    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
        tests++;
    }
    private static byte[] query(String domain, int type, boolean edns) {
        ByteBuffer b = ByteBuffer.allocate(2048);
        b.put((byte)0x45).position(8);
        b.put((byte)64).put((byte)17).putShort((short)0).putInt(0xc0000201).putInt(0xc0000202);
        b.putShort((short)51801).putShort((short)53).putInt(0);
        b.putShort((short)0xdef1).putShort((short)0x0100).putShort((short)1).putInt(0).putShort((short)(edns?1:0));
        for (String label : domain.split("\\.")) b.put((byte)label.length()).put(label.getBytes(StandardCharsets.US_ASCII));
        b.put((byte)0).putShort((short)type).putShort((short)1);
        if (edns) b.put((byte)0).putShort((short)41).putShort((short)1232).putInt(0).putShort((short)0);
        b.putShort(2,(short)b.position()).putShort(24,(short)(b.position()-20));
        return Arrays.copyOf(b.array(), b.position());
    }
    private static int sum(byte[] bytes, int a, int end) {
        int n = 0;
        for (int i = a; i < end; ++i) n += (bytes[i] & 255) << ((i%2 == 0) ? 8 : 0);
        return n;
    }
    private static void inspect(byte[] packet, int code) {
        ByteBuffer b = ByteBuffer.wrap(packet);
        check(b.getInt(12) == 0xc0000202 && b.getInt(16) == 0xc0000201, "address pair");
        check(b.getShort(2) == packet.length && b.getShort(24) == packet.length-20, "lengths");
        check(b.getShort(20) == 53 && b.getShort(22) == (short)51801, "source and destination ports");
        check(sum(packet,0,20) % 65535 == 0, "IPv4 checksum");
        check((sum(packet,12,packet.length)+17+packet.length-20) % 65535 == 0, "UDP checksum");
        check(b.getShort(28) == (short)0xdef1 && (b.get(30)&128)!=0 && (b.get(31)&15)==code, "transaction + rcode");
    }
    private static int button(String text, String desc, String id) {
        return AdRules.button(AdRules.compact(text), AdRules.compact(desc), AdRules.id(id));
    }
    public static void main(String[] args) {
        for (String host : new String[]{"GDT.QQ.COM.","v2.api.gdt.qq.com","api-access.pangolin-sdk-toutiao.com","mobads.baidu.com","adkwai.com",
                "adx.maplehaze.cn","api.csjplatform.com","open.e.kuaishou.cn","w1.kskwai.com","docs.adprod.cn","sdk.adfunlink.com",
                "api.jadyun.com","ms.adnyg.com","api.vlion.cn","api.shenshiads.com","api.ubixioe.com","api.aiclk.com",
                "ads-adnet-drcn.cloud.honor.com","g.cn.miaozhen.com","g.fancyapi.com","sm.domobcdn.com","api.ugdesk.com",
                "dmsdk-api.dmrtb.com","s.funlinkads.com","sdk.zhangyuyidong.cn","sdktmp.hubcloud.com.cn","hc-ssp.sm.cn",
                "huichuan.sm.cn","api-v3.mentamob.com","ads-bid.leadmoad.com","bid.buluken.com","sdk.1rtb.net","ya.rjche.com","dc.sigmob.cn"})
            check(DnsPacket.blocked(host),"exact + label-boundary subdomains");
        for (String host : new String[]{"wronggdt.qq.com","gdt.qq.com.video.example","qq.com","video.qq.com","www.baidu.com","cdn.example","api.hanxiaoquan.com","i.snssdk.com","gtimg.com","hanju.example",
                "hqres.51touxiang.com","maplehaze.com","jd.com","kuaishou.com","gifshow.com","honor.com","hxqapi.hiyun.tv","api.sm.cn","ali.pull.yximgs.com"})
            check(!DnsPacket.blocked(host),"non-ad host stays available");
        for (int type : new int[]{1,28,65}) for (boolean opt : new boolean[]{false,true}) {
            for (String host : new String[]{"API.GDT.QQ.COM","adkwai.com","video.example","film.example","adsdk.vivo.com.cn","adserver.media.example","adserver-login.media.example"}) {
                byte[] in = query(host,type,opt);
                DnsPacket q = DnsPacket.parse(in, in.length);
                check(q!=null && q.block == DnsPacket.blocked(host),"query routing");
                byte[] nx = q.error(3);
                inspect(nx,3);
                byte[] negative = q.blockedReply();
                inspect(negative,3);
                ByteBuffer neg = ByteBuffer.wrap(negative);
                check(neg.getShort(36)==1 && neg.getShort(38)==0 && negative.length==nx.length+34 && neg.getShort(nx.length+2)==6
                    && neg.getInt(nx.length+6)==1 && neg.getInt(negative.length-4)==1,"DNS negative-cache TTL");
                check(Arrays.equals(Arrays.copyOfRange(negative, 40, nx.length), Arrays.copyOfRange(nx, 40, nx.length)),"blockedReply preserves DNS question section");
                check(nx[39]==0 && nx.length == in.length - (opt?11:0),"remove EDNS on local answer");
                byte[] res = q.request.clone();
                res[0] = 0; res[1]=0; res[2]=(byte)0x81; res[3]=(byte)0x80;
                inspect(q.reply(res),0);
                res[13]='X';
                inspect(q.reply(res),2);
                inspect(q.reply(null),2);
                for(int i=0;i<in.length;i++) check(DnsPacket.parse(in,i)==null,"truncated packet");
            }
        }
        check(DnsPacket.blocked("adsdk.vivo.com.cn") && DnsPacket.blocked("adserver.media.example"), "ad service zones");
        check(!DnsPacket.blocked("adserver-login.media.example") && !DnsPacket.blocked("video.vivo.com.cn")
                && !DnsPacket.blocked("adserver.example") && !DnsPacket.blocked("cdn.adx.example"), "avoid partial labels");
        byte[] valid = query("ads.example",1,false);
        for (int dstIp : new int[]{0xc0000202, 0xc0000203, 0x771d1d1d, 0xdf050505, 0x72727272, 0x08080808, 0x0a000203}) {
            byte[] p = valid.clone();
            ByteBuffer.wrap(p).putInt(16, dstIp);
            DnsPacket q = DnsPacket.parse(p, p.length);
            check(q != null, "accept routed dns ip " + Integer.toHexString(dstIp));
            byte[] nx = q.blockedReply();
            check(ByteBuffer.wrap(nx).getInt(12) == dstIp, "reply preserves queried dns ip");
        }
        byte[] nonDns = valid.clone();
        ByteBuffer.wrap(nonDns).putInt(16, 0x01020304);
        check(DnsPacket.parse(nonDns, nonDns.length) == null, "reject non-routed ip");
        for(int i : new int[]{0,6,9,19,23,25,30,33,40}) {
            byte[] p = valid.clone(); p[i]=(byte)255;
            check(DnsPacket.parse(p,p.length)==null,"invalid IP/UDP/DNS field at " + i);
        }
        Random rand = new Random(47);
        for (int k=0;k<5000;k++) {
            byte[] p = valid.clone(); p[rand.nextInt(p.length)] = (byte)rand.nextInt(256);
            DnsPacket q = DnsPacket.parse(p, p.length);
            if (q != null) q.error(3);
        }
        System.out.println("DNS checks: " + tests + " + 5000 bounded input mutations");
        int n = tests;
        check(AdRules.target("com.babycloud.hanju") && !AdRules.target("com.hxq.adskip") && !AdRules.target(null),"foreground app");
        for(String s : new String[]{"跳过 5", "跳过", "5s 跳过", "跳过3秒", "跳过 >"}) {
            int kind=button(s,"","");
            check(kind == AdRules.SHORT,"countdown " + s);
            check(AdRules.canClick(kind,true,true,false),"splash");
            check(!AdRules.canClick(kind,false,true,false) && !AdRules.canClick(kind,true,false,false),"missing ad evidence or wrong area");
        }
        for (String s : new String[]{"广告", "开通会员跳过广告", "5秒后可跳过", "关闭", "我知道了", "跳过片头", "自动跳过开屏广告 / 关闭插屏弹窗", "×", "立即观看", "立即下载", "立即进入", "打开APP", "免费解锁1080P", "去支付", "跳过验证"})
            check(button(s,"","")==AdRules.NONE,"ignore " + s);
        check(button("跳过广告","跳过广告","")==AdRules.SKIP,"matching description");
        check(button("","关闭广告","")==AdRules.CLOSE,"ad close description");
        check(button("关闭","","pkg:id/iv_ad_close")==AdRules.CLOSE,"identified ad close");
        check(button("","","pkg:id/unified_ad_close")==AdRules.CLOSE,"unified ad close");
        check(button("","","pkg:id/iv_float_close")==AdRules.CLOSE,"floating red packet close");
        check(button("打开APP","跳过广告","pkg:id/iv_ad_close")==AdRules.NONE,"conflicting labels");
        check(AdRules.protectedPrompt("观看30s广告后播放剧集") && !AdRules.modalPrompt("观看30s广告后播放剧集") && !AdRules.canClick(AdRules.SKIP,true,true,true),"ignore reward prompt");
        check(AdRules.modalPrompt("放弃奖励") && AdRules.modalPrompt("确认支付"),"modal prompt");
        check(AdRules.isSlotCloseId("unified_ad_close") && AdRules.isSlotCloseId("iv_float_close") && !AdRules.isSlotCloseId("iv_close"),"slot close ids");
        check(AdRules.slot("","NativeVideoAdView") && AdRules.landing("点击到落地页或三方APP") && AdRules.landing("摇一摇跳转详情页或第三方应用"),"real splash sample");
        check(AdRules.badge("广告") && AdRules.badge("AM广告") && AdRules.badge("UGdesk广告") && !AdRules.badge("会员免广告") && !AdRules.badge("开通会员跳过广告"),"ad badges");
        check(AdRules.slot("rl_ad_root_view","") && AdRules.slot("gm_media_view","") && AdRules.slot("mh_video_group",""),"real series ad containers");
        check(!AdRules.slot("video_view","") && !AdRules.slot("container", ""),"leave player visible");
        check(AdRules.curtain(36,7,7,1,12000,true,true),"cover fresh welcome");
        check(!AdRules.curtain(36,7,7,12000,12000,true,true),"expire welcome");
        check(!AdRules.curtain(36,7,8,100,12000,true,true),"different window");
        check(!AdRules.curtain(36,7,7,100,12000,false,true),"protect prompt");
        check(!AdRules.curtain(36,7,7,100,12000,true,false),"toggle off");
        check(!AdRules.curtain(33,7,7,100,12000,true,true),"old Android");
        System.out.println("UI rule checks: " + (tests-n) + "; all passed");
        int u = tests;
        check(UpdateChecker.compareVersion("2.6", "2.5") > 0 && UpdateChecker.compareVersion("v2.10", "2.6") > 0, "version compare newer");
        check(UpdateChecker.compareVersion("v2.6", "2.6") == 0 && UpdateChecker.compareVersion("2.5", "2.6") < 0, "version compare equal/older");
        UpdateChecker.Info p = UpdateChecker.parsePagesJson("{\"versionCode\":9,\"versionName\":\"2.7\",\"downloadUrl\":\"https://guangaosu5-gif.github.io/hxq-ad-helper/downloads/hxq-ad-helper-2.7.apk\",\"pageUrl\":\"https://guangaosu5-gif.github.io/hxq-ad-helper/\",\"notes\":\"新增自动检查更新\\n修复若干问题\"}");
        check(p != null && p.code == 9 && p.version.equals("2.7") && UpdateChecker.isNewer(p, 8, "2.6") && !UpdateChecker.isNewer(p, 9, "2.7"), "pages json parse");
        UpdateChecker.Info g = UpdateChecker.parseGithubRelease("{\"tag_name\":\"v2.8\",\"html_url\":\"https://github.com/guangaosu5-gif/hxq-ad-helper/releases/tag/v2.8\",\"body\":\"## v2.8\\n- 优化拦截速度\",\"assets\":[{\"browser_download_url\":\"https://github.com/guangaosu5-gif/hxq-ad-helper/releases/download/v2.8/hxq-ad-helper-2.8.apk\"}]}");
        check(g != null && g.version.equals("2.8") && g.downloadUrl.endsWith(".apk") && UpdateChecker.isNewer(g, 8, "2.6"), "github release parse");
        check(UpdateChecker.safeUrl("https://evil.example/a.apk", UpdateChecker.SITE_URL).equals(UpdateChecker.SITE_URL), "reject untrusted update url");
        check(UpdateChecker.safeUrl("https://guangaosu5-gif.github.io/hxq-ad-helper/downloads/a.apk", UpdateChecker.SITE_URL).endsWith("a.apk"), "allow pages url");
        check(UpdateChecker.safeUrl("https://github.com/guangaosu5-gif/hxq-ad-helper/releases/tag/v2.6", UpdateChecker.SITE_URL).endsWith("v2.6"), "allow github url");
        System.out.println("Update checker checks: " + (tests-u) + "; all passed");
    }
}
