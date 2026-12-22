package com.videodownloader.mobile;

import android.net.Uri;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PlatformLinks {
    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\\\"\\u4e00-\\u9fff]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOUYIN_ID = Pattern.compile("(?:/(?:video|note)/|[?&]modal_id=)([0-9]{15,25})", Pattern.CASE_INSENSITIVE);
    static String extract(String text) {
        Matcher m=URL.matcher(text.trim());
        if(!m.find()) return "";
        return m.group().replaceFirst("[，。！、）)\\]}>.,!]+$", "");
    }
    static boolean hostIs(String url,String domain) {
        String h=Uri.parse(url).getHost(); if(h==null) return false;
        h=h.toLowerCase(Locale.ROOT); return h.equals(domain) || h.endsWith("."+domain);
    }
    static boolean douyin(String url) { return hostIs(url,"douyin.com") || hostIs(url,"iesdouyin.com"); }
    static boolean xiaohongshu(String url) { return hostIs(url,"xiaohongshu.com") || hostIs(url,"xhslink.com"); }
    static boolean twitter(String url) {
        Uri uri=Uri.parse(url);String host=uri.getHost();if(host==null)return false;
        host=host.toLowerCase(Locale.ROOT);
        return host.equals("x.com") || host.equals("www.x.com") || host.equals("m.x.com") || host.equals("mobile.x.com")
            || host.equals("twitter.com") || host.equals("www.twitter.com") || host.equals("m.twitter.com") || host.equals("mobile.twitter.com");
    }
    static String douyinId(String url) { Matcher m=DOUYIN_ID.matcher(url); return m.find() ? m.group(1) : ""; }
    static String normalize(String url) {
        if (douyin(url)) {
            Uri parsed=Uri.parse(url);
            String id=douyinId(url);
            if ("/jingxuan".equalsIgnoreCase(parsed.getPath()) && !id.isEmpty()) return "https://www.douyin.com/video/"+id;
        }
        return url;
    }
    static String friendlyError(String link, String message) {
        String text=message==null ? "" : message; String lower=text.toLowerCase(Locale.ROOT);
        if(lower.contains("ssl") || lower.contains("timed out") || lower.contains("network is unreachable") || lower.contains("connection refused")) return "无法连接视频网站，请检查设备网络或代理后重试。";
        if(twitter(link) && (lower.contains("login") || lower.contains("sign in") || lower.contains("private") || lower.contains("sensitive"))) return "这条 X 视频可能需要登录或访问权限，当前支持公开可播放的内容。";
        if(twitter(link) && (lower.contains("http error 429") || lower.contains("rate limit"))) return "X 暂时限制了请求次数，请稍后重试。";
        if(twitter(link) && (lower.contains("http error 404") || lower.contains("not found") || lower.contains("deleted"))) return "这条 X 帖子不存在、已删除或暂时无法访问，请检查链接。";
        if(twitter(link) && (lower.contains("no video formats") || lower.contains("no video") || lower.contains("not a video"))) return "这条 X 帖子没有可下载的视频，或当前无法取得视频。";
        if(twitter(link) && (lower.contains("http error 401") || lower.contains("http error 403") || lower.contains("guest token") || lower.contains("graphql"))) return "X 暂未提供公开的视频信息，可能需要登录或受到平台限制。";
        if(twitter(link) && (lower.contains("i/o operation on closed file") || lower.contains("connection reset") || lower.contains("unable to download"))) return "读取 X 视频失败，请确认网络或代理能打开这条帖子后重试。";
        if(douyin(link) && (lower.contains("cookie") || lower.contains("403") || lower.contains("guest"))) return "抖音暂未返回公开视频地址，请确认视频公开并稍后重试。";
        if(xiaohongshu(link) && (lower.contains("no video formats") || lower.contains("login") || lower.contains("cookie"))) return "小红书暂未返回视频地址，请使用视频笔记的完整分享链接，或稍后重试。";
        if(text.isEmpty()) return "下载失败，请检查链接后重试。";
        return text.length()>350 ? text.substring(text.length()-350) : text;
    }
}
