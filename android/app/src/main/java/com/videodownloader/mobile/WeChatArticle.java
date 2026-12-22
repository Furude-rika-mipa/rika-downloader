package com.videodownloader.mobile;

import android.net.Uri;
import android.text.Html;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads public article data only; never executes the page's JavaScript. */
final class WeChatArticle {
    static final String UA="Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36 MicroMessenger/8.0.50";
    private static final int LIMIT=8*1024*1024;
    private static final Pattern ARTICLE_VIDEO=Pattern.compile("\\bdata-mpvid\\s*=\\s*['\"](wxv_[0-9]+)['\"]",Pattern.CASE_INSENSITIVE);
    private static final Pattern VIDEO_ID=Pattern.compile("\\bvideo_id\\s*:\\s*['\"](wxv_[0-9]+)['\"]");
    static final class Video {
        final String url,id;final int width,height,position;final long size,duration;
        Video(String url,String id,int width,int height,long size,long duration,int position){this.url=url;this.id=id;this.width=width;this.height=height;this.size=size;this.duration=duration;this.position=position;}
    }
    static boolean isArticle(String link) {
        Uri u=Uri.parse(link);String path=u.getPath();
        return "https".equalsIgnoreCase(u.getScheme()) && "mp.weixin.qq.com".equalsIgnoreCase(u.getHost()) && u.getUserInfo()==null && (u.getPort()==-1 || u.getPort()==443) && path!=null && (path.equals("/s") || path.startsWith("/s/"));
    }
    static Video resolve(String link,int quality) throws IOException {
        List<Video> videos=resolveAll(link,quality);
        if(videos.size()!=1)throw new IOException("文章包含多个视频，请选择要下载的视频");
        if(videos.get(0).url==null)throw new IOException("文章没有返回可用的视频地址，可能需要在微信中打开");
        return videos.get(0);
    }
    static List<Video> resolveAll(String link,int quality) throws IOException {
        if(!isArticle(link))throw new IOException("公众号文章链接无效");
        URL current=new URL(link);
        for(int attempt=0;attempt<4;attempt++) {
            if(!isArticle(current.toExternalForm()))throw new IOException("公众号文章跳转地址无效");
            HttpURLConnection conn=(HttpURLConnection)current.openConnection();
            conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(15000);conn.setReadTimeout(20000);
            conn.setRequestProperty("User-Agent",UA);conn.setRequestProperty("Accept-Encoding","identity");
            try {
                int code=conn.getResponseCode();
                if(code>=300 && code<400) { String location=conn.getHeaderField("Location");if(location==null)throw new IOException("公众号文章跳转失败");current=new URL(current,location);continue; }
                if(code!=200)throw new IOException("公众号文章暂时无法访问（HTTP "+code+"）");
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                try(InputStream in=conn.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(data.size()+n>LIMIT)throw new IOException("公众号文章过大，暂无法解析");data.write(b,0,n);}}
                return parseAll(data.toString(StandardCharsets.UTF_8.name()),quality);
            } finally { conn.disconnect(); }
        }
        throw new IOException("公众号文章跳转次数过多");
    }
    static Video parse(String page,int quality) throws IOException {
        List<Video> videos=parseAll(page,quality);
        if(videos.size()!=1)throw new IOException("文章包含多个视频，请选择要下载的视频");
        if(videos.get(0).url==null)throw new IOException("文章没有返回可用的视频地址，可能需要在微信中打开");
        return videos.get(0);
    }
    static List<Video> parseAll(String page,int quality) throws IOException {
        Set<String> ids=new LinkedHashSet<>();Matcher tags=ARTICLE_VIDEO.matcher(page);while(tags.find())ids.add(tags.group(1));
        if(ids.isEmpty())throw new IOException("文章中没有找到可识别的公众号视频");
        if(ids.size()>100)throw new IOException("文章中的视频数量过多，暂无法处理");
        List<Video> results=new ArrayList<>();int position=0,available=0;
        for(String id:ids) {
        position++;List<Video> candidates=new ArrayList<>();Matcher matches=VIDEO_ID.matcher(page);
        while(matches.find()) {
            if(!id.equals(matches.group(1)))continue;
            int objStart=page.lastIndexOf('{',matches.start());if(objStart<0)continue;
            int objEnd=matching(page,objStart,'{','}');if(objEnd<0 || matches.end()>objEnd)continue;
            int key=page.indexOf("mp_video_trans_info",matches.end());if(key<0 || key>objEnd)continue;
            int array=page.indexOf('[',key);if(array<0 || array>objEnd)continue;
            int end=matching(page,array,'[',']');if(end<0 || end>objEnd)continue;
            Matcher blocks=Pattern.compile("\\{([^{}]{1,20000})\\}").matcher(page.substring(array+1,end));
            while(blocks.find()) {
                String block=blocks.group(1);String raw=field(block,"url");int width=number(field(block,"width")),height=number(field(block,"height"));long size=longNumber(field(block,"filesize")),duration=longNumber(field(block,"duration"));
                String media=mediaUrl(raw);if(media!=null && width>0 && height>0)candidates.add(new Video(media,id,width,height,size,duration,position));
            }
        }
        int[] limits={Integer.MAX_VALUE,2160,1080,720};int cap=limits[Math.max(0,Math.min(3,quality))];Video best=null,smallest=null;
        for(Video v:candidates) {int res=Math.min(v.width,v.height);if(smallest==null || res<Math.min(smallest.width,smallest.height))smallest=v;
            if(res<=cap && (best==null || res>Math.min(best.width,best.height) || (res==Math.min(best.width,best.height) && v.size>best.size)))best=v;}
        Video chosen=best==null ? smallest : best;
        if(chosen!=null){results.add(chosen);available++;} else results.add(new Video(null,id,0,0,0,0,position));
        }
        if(available==0)throw new IOException("文章没有返回可用的视频地址，可能需要在微信中打开");
        return results;
    }
    private static String field(String object,String name) {
        Matcher m=Pattern.compile("\\b"+Pattern.quote(name)+"\\s*:\\s*(['\"])((?:\\\\.|(?!\\1).)*)\\1",Pattern.DOTALL).matcher(object);
        return m.find()?m.group(2):"";
    }
    private static int matching(String s,int start,char open,char close) {
        int depth=0;char quote=0;boolean escape=false;
        for(int i=start;i<s.length();i++) {char ch=s.charAt(i);if(quote!=0){if(escape)escape=false;else if(ch=='\\')escape=true;else if(ch==quote)quote=0;continue;}if(ch=='\''||ch=='\"'){quote=ch;continue;}if(ch==open)depth++;else if(ch==close && --depth==0)return i;}
        return -1;
    }
    private static String mediaUrl(String raw) {
        StringBuilder decoded=new StringBuilder();
        for(int i=0;i<raw.length();i++){char c=raw.charAt(i);if(c=='\\' && i+1<raw.length()){char type=raw.charAt(i+1);int digits=type=='x'?2:type=='u'?4:0;if(digits>0 && i+2+digits<=raw.length()){try{decoded.append((char)Integer.parseInt(raw.substring(i+2,i+2+digits),16));i+=1+digits;continue;}catch(NumberFormatException ignored){}} if(type=='/'||type=='\\'||type=='\''||type=='\"'){decoded.append(type);i++;continue;}}decoded.append(c);}
        String value=Html.fromHtml(decoded.toString(),Html.FROM_HTML_MODE_LEGACY).toString();
        if(value.startsWith("http://"))value="https://"+value.substring(7);
        Uri u=Uri.parse(value);String host=u.getHost();
        return "https".equalsIgnoreCase(u.getScheme()) && host!=null && host.equalsIgnoreCase("mpvideo.qpic.cn") && u.getUserInfo()==null && (u.getPort()==-1 || u.getPort()==443) ? value : null;
    }
    private static int number(String s){try{return Integer.parseInt(s);}catch(Exception e){return 0;}}
    private static long longNumber(String s){try{return Long.parseLong(s);}catch(Exception e){return 0;}}
    private WeChatArticle(){}
}
