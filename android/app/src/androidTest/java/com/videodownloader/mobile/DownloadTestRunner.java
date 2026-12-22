package com.videodownloader.mobile;

import android.app.Instrumentation;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Spinner;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

public class DownloadTestRunner extends Instrumentation {
    private Bundle args;
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); args=arguments; start(); }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            if ("media_fixture_verify".equals(args.getString("test"))) {
                String marker=args.getString("fixture"), expected=args.getString("expect_media");
                if(marker==null || !marker.matches("codex-media-validation-[a-z0-9-]+"))throw new IllegalArgumentException("invalid test fixture name");
                HistoryStore store=HistoryStore.get(getTargetContext());java.util.ArrayList<HistoryStore.Entry> matches=new java.util.ArrayList<>();
                for(HistoryStore.Entry entry:store.refresh())if(entry.name.startsWith(marker))matches.add(entry);
                try {
                    if("none".equals(expected)) { if(!matches.isEmpty())throw new AssertionError("video-less file was saved"); }
                    else {
                        if(matches.size()!=1)throw new AssertionError("expected exactly one saved fixture");
                        HistoryStore.Entry entry=matches.get(0);boolean audio=false,video=false;
                        android.media.MediaExtractor extractor=new android.media.MediaExtractor();
                        try(android.os.ParcelFileDescriptor fd=getTargetContext().getContentResolver().openFileDescriptor(entry.uri,"r")) {
                            extractor.setDataSource(fd.getFileDescriptor());
                            for(int n=0;n<extractor.getTrackCount();n++) { String mime=extractor.getTrackFormat(n).getString(android.media.MediaFormat.KEY_MIME);if(mime!=null){audio|=mime.startsWith("audio/");video|=mime.startsWith("video/");} }
                        } finally { extractor.release(); }
                        if(!video || audio!="audio".equals(expected))throw new AssertionError("unexpected tracks");
                        if(entry.name.contains("[无声音]")!="silent".equals(expected))throw new AssertionError("incorrect filename marker");
                    }
                    result.putString("result","media and history checks passed: "+expected);
                } finally {
                    for(HistoryStore.Entry entry:matches) { getTargetContext().getContentResolver().delete(entry.uri,null,null);store.getWritableDatabase().delete("downloads","uri=?",new String[]{entry.uri.toString()}); }
                }
                finish(0,result);return;
            }
            if ("twitter_fallback".equals(args.getString("test"))) {
                com.yausername.youtubedl_android.YoutubeDL.getInstance().init(getTargetContext());com.yausername.ffmpeg.FFmpeg.getInstance().init(getTargetContext());
                MainActivity activity=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                Method prepare=MainActivity.class.getDeclaredMethod("prepareNetworkFix");prepare.setAccessible(true);java.io.File plugins=(java.io.File)prepare.invoke(activity);
                java.io.File dir=new java.io.File(getTargetContext().getCacheDir(),"twitter-fallback-test-"+System.nanoTime());if(!dir.mkdirs())throw new java.io.IOException("cannot create test folder");
                try {
                    com.yausername.youtubedl_android.YoutubeDLRequest request=new com.yausername.youtubedl_android.YoutubeDLRequest(args.getString("url"));
                    request.addOption("--plugin-dirs",plugins.getAbsolutePath());request.addOption("--no-update");request.addOption("--no-playlist");request.addOption("--playlist-items","1");request.addOption("--extractor-args","twitter:api=syndication");request.addOption("-o",new java.io.File(dir,"test.%(ext)s").getAbsolutePath());
                    com.yausername.youtubedl_android.YoutubeDL.getInstance().execute(request);
                    java.io.File[] files=dir.listFiles();if(files==null || files.length!=1)throw new java.io.IOException("fallback did not produce one video");
                    Method validate=MainActivity.class.getDeclaredMethod("validate",java.io.File.class);validate.setAccessible(true);validate.invoke(activity,files[0]);
                    result.putString("result","X public fallback downloaded one video with audio");
                } finally { java.io.File[] files=dir.listFiles();if(files!=null)for(java.io.File f:files)f.delete();dir.delete(); }
                finish(0,result);return;
            }
            if ("wechat_parser".equals(args.getString("test"))) {
                String html="<iframe data-mpvid='wxv_123'></iframe><script>video_page_infos:[{video_id:'wxv_123',mp_video_trans_info:[{width:'1280'*1,height:'720'*1,filesize:'100',url:'http://mpvideo.qpic.cn/a.mp4?x=1\\x26amp;y=2'},{width:'1920'*1,height:'1080'*1,filesize:'200',url:'https://mpvideo.qpic.cn/b.mp4'}]}]</script>";
                WeChatArticle.Video hd=WeChatArticle.parse(html,2), sd=WeChatArticle.parse(html,3);
                if(hd.height!=1080 || sd.height!=720 || !sd.url.equals("https://mpvideo.qpic.cn/a.mp4?x=1&y=2"))throw new AssertionError("quality selection or encoded URL failed");
                boolean rejected=false;try { WeChatArticle.parse(html.replace("mpvideo.qpic.cn","evil.example"),0); } catch(java.io.IOException expected){rejected=true;}if(!rejected)throw new AssertionError("unexpected media host accepted");
                rejected=false;try { WeChatArticle.parse(html+"<iframe data-mpvid='wxv_456'></iframe>",0); } catch(java.io.IOException expected){rejected=true;}if(!rejected)throw new AssertionError("multiple videos must not be chosen silently");
                java.util.List<WeChatArticle.Video> multi=WeChatArticle.parseAll(html+"<iframe data-mpvid='wxv_456'></iframe>",0);
                if(multi.size()!=2 || multi.get(0).url==null || multi.get(1).url!=null || multi.get(1).position!=2)throw new AssertionError("multiple videos and unavailable videos must remain in article order");
                result.putString("result","WeChat video selection, URL decoding and safety passed");finish(0,result);return;
            }
            if ("wechat_resolve".equals(args.getString("test"))) {
                java.util.List<WeChatArticle.Video> videos=WeChatArticle.resolveAll(args.getString("url"),0);StringBuilder summary=new StringBuilder();
                for(WeChatArticle.Video video:videos)summary.append("#").append(video.position).append(" ").append(video.width).append("x").append(video.height).append(" ").append(video.duration).append("s ").append(video.size).append("B; ");
                result.putString("result",summary.toString());finish(0,result);return;
            }
            if ("screen_insets".equals(args.getString("test"))) {
                checkInsets(MainActivity.class);checkInsets(HistoryActivity.class);
                result.putString("result","system bars, display cutout and keyboard insets passed for both screens");finish(0,result);return;
            }
            if ("cleanup_history_fixtures".equals(args.getString("test"))) {
                String where=MediaStore.MediaColumns.OWNER_PACKAGE_NAME+"=? AND "+MediaStore.MediaColumns.SIZE+"=? AND "+MediaStore.MediaColumns.DISPLAY_NAME+" IN (?,?)";
                String[] values={getTargetContext().getPackageName(),"1","history-test-a.mp4","history-test-a-3573746138154.mp4"};
                java.util.ArrayList<Uri> found=new java.util.ArrayList<>();
                try(android.database.Cursor c=getTargetContext().getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,new String[]{MediaStore.MediaColumns._ID},where,values,null)) {
                    if(c!=null)while(c.moveToNext())found.add(android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI,c.getLong(0)));
                }
                for(Uri uri:found)getTargetContext().getContentResolver().delete(uri,null,null);
                result.putString("result","removed "+found.size()+" test fixtures");finish(0,result);return;
            }
            if ("history".equals(args.getString("test"))) {
                HistoryStore store=HistoryStore.get(getTargetContext());
                Uri a=null,b=null,c=null;
                try {
                    String suffix=String.valueOf(System.nanoTime());
                    a=createTestFile("history-test-a-"+suffix+".mp4");b=createTestFile("history-test-b-"+suffix+".mp4");c=createTestFile("history-test-c-"+suffix+".mp4");
                    store.record(a,"history-test-a.mp4",System.currentTimeMillis());
                    if(!contains(store.refresh(),a) || !contains(store.refresh(),b)) throw new AssertionError("new and existing downloads must appear");
                    store.hide(a);
                    if(contains(store.refresh(),a)) throw new AssertionError("hidden record was reimported");
                    try(android.os.ParcelFileDescriptor fd=getTargetContext().getContentResolver().openFileDescriptor(a,"r")) { if(fd==null) throw new AssertionError("deleting a record removed the file"); }
                    java.io.File actual=new java.io.File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),"视频下载器/history-test-b-"+suffix+".mp4");
                    if(!actual.delete()) throw new AssertionError("could not remove test video from download folder");
                    if(contains(store.refresh(),b)) throw new AssertionError("deleted file remains in history");
                    if(!contains(store.refresh(),c)) throw new AssertionError("test file missing from history");
                    store.deleteVideoAndHide(c);
                    if(contains(store.refresh(),c)) throw new AssertionError("deleted file remains in history");
                    try(android.os.ParcelFileDescriptor fd=getTargetContext().getContentResolver().openFileDescriptor(c,"r")) { if(fd!=null)throw new AssertionError("video file was not deleted"); }
                    catch(java.io.FileNotFoundException expected) { }
                    Uri missing=android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI,Long.MAX_VALUE);
                    store.record(missing,"missing-test.mp4",System.currentTimeMillis());
                    try {
                        boolean failed=false;try { store.deleteVideoAndHide(missing); } catch(java.io.IOException|SecurityException expected) { failed=true; }
                        if(!failed) throw new AssertionError("nonexistent video deletion must fail");
                        try(android.database.Cursor row=store.getReadableDatabase().query("downloads",new String[]{"hidden"},"uri=?",new String[]{missing.toString()},null,null,null)) {
                            if(!row.moveToFirst() || row.getInt(0)!=0) throw new AssertionError("failed deletion must retain the record");
                        }
                    } finally { store.getWritableDatabase().delete("downloads","uri=?",new String[]{missing.toString()}); }
                    result.putString("result","history import, both delete options, failed deletion and external file deletion passed");
                } finally { if(a!=null)getTargetContext().getContentResolver().delete(a,null,null);if(b!=null)getTargetContext().getContentResolver().delete(b,null,null);if(c!=null)getTargetContext().getContentResolver().delete(c,null,null); }
                finish(0,result);return;
            }
            if ("douyin_id".equals(args.getString("test"))) {
                String id=DouyinGuest.resolveId(args.getString("url"));
                result.putString("result",id); finish(0,result); return;
            }
            if ("links".equals(args.getString("test"))) {
                String shared="分享文案 https://www.xiaohongshu.com/explore/abc?xsec_token=example&xsec_source=pc_cfeed 复制打开";
                if(!PlatformLinks.extract(shared).equals("https://www.xiaohongshu.com/explore/abc?xsec_token=example&xsec_source=pc_cfeed")) throw new AssertionError("share link was altered");
                if(!PlatformLinks.douyin("https://www.douyin.com/video/7640065320148929844") || PlatformLinks.douyin("https://notdouyin.com/video/7640065320148929844")) throw new AssertionError("incorrect host match");
                if(!PlatformLinks.douyinId("https://www.douyin.com/jingxuan?modal_id=7640065320148929844").equals("7640065320148929844")) throw new AssertionError("incorrect video ID");
                if(!PlatformLinks.normalize("https://www.douyin.com/jingxuan?modal_id=7640065320148929844").equals("https://www.douyin.com/video/7640065320148929844")) throw new AssertionError("incorrect Douyin URL");
                if(!PlatformLinks.twitter("https://x.com/user/status/123") || !PlatformLinks.twitter("https://mobile.twitter.com/user/status/123") || PlatformLinks.twitter("https://evilx.com/user/status/123")) throw new AssertionError("incorrect X host match");
                if(!PlatformLinks.friendlyError("https://x.com/user/status/123","ERROR: I/O operation on closed file.").contains("读取 X 视频失败"))throw new AssertionError("unfriendly X error");
                if(!PlatformLinks.friendlyError("https://x.com/user/status/123","ERROR: HTTP Error 429").contains("请求次数"))throw new AssertionError("unfriendly X rate limit error");
                result.putString("result","link handling passed"); finish(0,result); return;
            }
            Intent i=new Intent(getTargetContext(),MainActivity.class); i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            MainActivity activity=(MainActivity)startActivitySync(i);
            Field input=MainActivity.class.getDeclaredField("url"); input.setAccessible(true);
            Field status=MainActivity.class.getDeclaredField("status"); status.setAccessible(true);
            Field detail=MainActivity.class.getDeclaredField("detail"); detail.setAccessible(true);
            Field quality=MainActivity.class.getDeclaredField("quality"); quality.setAccessible(true);
            Field busy=MainActivity.class.getDeclaredField("busy"); busy.setAccessible(true);
            Method begin=MainActivity.class.getDeclaredMethod("begin"); begin.setAccessible(true);
            runOnMainSync(() -> { try { ((EditText)input.get(activity)).setText(("yes".equals(args.getString("share")) ? "复制分享打开： " : "")+args.getString("url")); ((Spinner)quality.get(activity)).setSelection(Integer.parseInt(args.getString("quality","0"))); begin.invoke(activity); } catch(Exception e){throw new RuntimeException(e);} });
            long end=System.currentTimeMillis()+180000; while(busy.getBoolean(activity) && System.currentTimeMillis()<end) Thread.sleep(500);
            waitForIdleSync(); String title=((TextView)status.get(activity)).getText().toString(); String description=((TextView)detail.get(activity)).getText().toString();
            boolean expected="yes".equals(args.getString("expect_cancel")) ? title.equals("已取消") : "yes".equals(args.getString("expect_no_video")) ? title.equals("下载失败") && description.contains("缺少画面") : title.equals("已保存");
            result.putString("result",title+" | "+description); finish(expected ? 0 : 1,result);
        } catch(Exception e) { result.putString("error",e.toString()); finish(1,result); }
    }
    private boolean contains(java.util.List<HistoryStore.Entry> entries,Uri uri) { for(HistoryStore.Entry entry:entries)if(entry.uri.equals(uri))return true;return false; }
    private void checkInsets(Class<? extends android.app.Activity> screen) {
        Intent intent=new Intent(getTargetContext(),screen);intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        android.app.Activity activity=startActivitySync(intent);
        runOnMainSync(() -> {
            android.view.ViewGroup content=activity.findViewById(android.R.id.content);android.view.View root=content.getChildAt(0);
            androidx.core.view.WindowInsetsCompat inset=new androidx.core.view.WindowInsetsCompat.Builder()
                .setInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars(),androidx.core.graphics.Insets.of(12,32,16,24))
                .setInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout(),androidx.core.graphics.Insets.of(28,60,7,0))
                .setInsets(androidx.core.view.WindowInsetsCompat.Type.ime(),androidx.core.graphics.Insets.of(0,0,0,320))
                .setVisible(androidx.core.view.WindowInsetsCompat.Type.ime(),true).build();
            androidx.core.view.ViewCompat.dispatchApplyWindowInsets(root,inset);
            if(root.getPaddingLeft()!=28 || root.getPaddingTop()!=60 || root.getPaddingRight()!=16 || root.getPaddingBottom()!=320) throw new AssertionError("incorrect screen insets on "+screen.getSimpleName());
            androidx.core.view.ViewCompat.requestApplyInsets(root);activity.finish();
        });
    }
    private Uri createTestFile(String name) throws Exception {
        ContentValues v=new ContentValues();v.put(MediaStore.MediaColumns.DISPLAY_NAME,name);v.put(MediaStore.MediaColumns.MIME_TYPE,"video/mp4");v.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/视频下载器");v.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=getTargetContext().getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);if(uri==null)throw new java.io.IOException("cannot create history test file");
        try(java.io.OutputStream out=getTargetContext().getContentResolver().openOutputStream(uri)) { if(out==null)throw new java.io.IOException("cannot write history test file");out.write(1); }
        v.clear();v.put(MediaStore.MediaColumns.IS_PENDING,0);getTargetContext().getContentResolver().update(uri,v,null,null);return uri;
    }
}
