package com.videodownloader.mobile;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

final class DouyinGuest {
    static final String UA="Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Mobile Safari/537.36";
    static String resolveId(String link) throws Exception {
        String id=PlatformLinks.douyinId(link); if(!id.isEmpty()) return id;
        URL current=new URL(link);
        for(int i=0;i<4;i++) {
            String host=current.getHost().toLowerCase(java.util.Locale.ROOT);
            if(!"https".equalsIgnoreCase(current.getProtocol()) || current.getUserInfo()!=null || (current.getPort()!=-1 && current.getPort()!=443) || !(host.equals("v.douyin.com") || host.equals("www.douyin.com") || host.equals("www.iesdouyin.com"))) throw new Exception("guest: invalid redirect");
            id=PlatformLinks.douyinId(current.toExternalForm()); if(!id.isEmpty()) return id;
            HttpURLConnection connection=(HttpURLConnection)current.openConnection();
            connection.setConnectTimeout(10000); connection.setReadTimeout(10000); connection.setInstanceFollowRedirects(false); connection.setRequestProperty("User-Agent",UA);
            try { int status=connection.getResponseCode(); String next=connection.getHeaderField("Location"); if(status<300 || status>=400 || next==null) break; current=new URL(current,next); }
            finally { connection.disconnect(); }
        }
        throw new Exception("guest: no video id");
    }
    static String resolve(String link) throws Exception {
        String id=resolveId(link);
        HttpURLConnection conn=(HttpURLConnection)new URL("https://www.iesdouyin.com/share/video/"+id+"/").openConnection();
        conn.setConnectTimeout(10000); conn.setReadTimeout(10000); conn.setInstanceFollowRedirects(false); conn.setRequestProperty("User-Agent",UA);
        try {
            if(conn.getResponseCode()!=200) throw new Exception("guest page unavailable");
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=conn.getInputStream()) { byte[] b=new byte[8192]; int n; while((n=in.read(b))!=-1) { if(out.size()+n>4*1024*1024) throw new Exception("guest page too large"); out.write(b,0,n); } }
            String html=out.toString(StandardCharsets.UTF_8.name());
            Matcher m=Pattern.compile("window\\._ROUTER_DATA\\s*=\\s*(\\{[\\s\\S]*?\\})\\s*</script>").matcher(html);
            if(!m.find()) throw new Exception("guest page has no video data");
            JSONObject item=find(new JSONObject(m.group(1)),id,0); if(item==null) throw new Exception("guest page has no video");
            String media=item.optJSONObject("video").optJSONObject("play_addr").optString("uri","");
            if(media.isEmpty()) throw new Exception("guest page has no play address");
            return "https://aweme.snssdk.com/aweme/v1/play/?video_id="+URLEncoder.encode(media,"UTF-8")+"&ratio=1080p&line=0";
        } finally { conn.disconnect(); }
    }
    static JSONObject find(Object value,String id,int depth) {
        if(depth>50) return null;
        if(value instanceof JSONObject) { JSONObject obj=(JSONObject)value; String itemId=obj.optString("aweme_id",obj.optString("awemeId",obj.optString("itemId",obj.optString("item_id")))); if(id.equals(itemId) && obj.optJSONObject("video")!=null) return obj; Iterator<String> keys=obj.keys(); while(keys.hasNext()){ JSONObject found=find(obj.opt(keys.next()),id,depth+1);if(found!=null)return found; } }
        else if(value instanceof JSONArray) { JSONArray array=(JSONArray)value;for(int i=0;i<array.length();i++){JSONObject found=find(array.opt(i),id,depth+1);if(found!=null)return found;} }
        return null;
    }
}
