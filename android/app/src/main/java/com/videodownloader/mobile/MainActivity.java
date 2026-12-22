package com.videodownloader.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.ffmpeg.FFmpeg;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import kotlin.Unit;

public class MainActivity extends Activity {
    private EditText url;
    private Spinner quality;
    private TextView status, detail, engineInfo;
    private Button download, cancelBtn, playBtn, shareBtn, retryBtn, copyErrBtn, updateEngineBtn;
    private LinearLayout taskActions;
    private ProgressBar progress;
    private volatile boolean busy;
    private volatile boolean updatingEngine;
    private volatile boolean cancelRequested;
    private volatile String activeProcessId;
    private Uri lastSavedUri;
    private String lastFailedLink;
    private int lastFailedQuality;
    private String lastErrorFull;
    private AlertDialog videoChoiceDialog;
    private final int ink = Color.rgb(22, 25, 29), muted = Color.rgb(112, 126, 142);

    private int dp(float n) { return (int)(n * getResources().getDisplayMetrics().density + .5f); }
    private GradientDrawable bg(int color, int radius, int border) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius));
        if (border != 0) d.setStroke(dp(1), border); return d;
    }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD); return t;
    }
    private Button secondaryBtn(String label) {
        Button b = new Button(this); b.setAllCaps(false); b.setText(label); b.setTextSize(12);
        b.setTextColor(ink); b.setBackground(bg(Color.WHITE, 8, 0xffd5dce3));
        b.setPadding(dp(12), 0, dp(12), 0); return b;
    }
    private LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h)); }
    private void space(LinearLayout parent, int height) { parent.addView(new View(this), lp(1, height)); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(Color.rgb(238,240,242));
        LinearLayout stripes = new LinearLayout(this); int[] colors={0xff0db4bb,0xffefb921,0xffd04483,0xff315ce9};
        for (int c:colors) { View v=new View(this); v.setBackgroundColor(c); stripes.addView(v,new LinearLayout.LayoutParams(0,dp(3),1)); }
        root.addView(stripes); ScrollView scroll=new ScrollView(this); root.addView(scroll); setContentView(root); ScreenInsets.apply(this,root);
        LinearLayout page=new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setPadding(dp(22),dp(24),dp(22),dp(40)); scroll.addView(page);
        LinearLayout header=new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text("视频下载器",23,ink,true),new LinearLayout.LayoutParams(0,-2,1));
        Button history=new Button(this); history.setAllCaps(false); history.setText("下载历史"); history.setTextSize(13); history.setTextColor(ink); history.setBackground(bg(Color.WHITE,8,0xffd5dce3)); header.addView(history,lp(96,42));
        history.setOnClickListener(v -> startActivity(new Intent(this,HistoryActivity.class))); page.addView(header); space(page,22);

        LinearLayout card=new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(16),dp(18),dp(16),dp(18)); card.setBackground(bg(Color.WHITE,14,0xffdce2e8)); page.addView(card);
        url=new EditText(this); url.setSingleLine(false); url.setMinLines(2); url.setTextSize(15); url.setTextColor(ink); url.setHintTextColor(0xff99a5b1); url.setHint("粘贴视频链接或分享文案"); url.setPadding(dp(14),dp(12),dp(14),dp(12)); url.setBackground(bg(0xfff4f5f6,9,0xffe0e5e9)); card.addView(url,lp(-1,76));
        space(card,8);
        LinearLayout urlTools=new LinearLayout(this); urlTools.setGravity(Gravity.END);
        Button pasteBtn=secondaryBtn("粘贴"); Button clearBtn=secondaryBtn("清空");
        pasteBtn.setOnClickListener(v -> pasteFromClipboard());
        clearBtn.setOnClickListener(v -> { url.setText(""); url.setError(null); });
        urlTools.addView(pasteBtn,lp(68,34));
        LinearLayout.LayoutParams clearLp=lp(68,34); clearLp.setMargins(dp(8),0,0,0);
        urlTools.addView(clearBtn,clearLp);
        card.addView(urlTools); space(card,12);

        card.addView(text("画质",13,muted,false)); space(card,6);
        quality=new Spinner(this); String[] choices={"自动最佳","4K（2160p）","1080p","720p"}; ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,choices); quality.setAdapter(adapter); quality.setPadding(dp(10),0,dp(10),0); quality.setBackground(bg(Color.WHITE,8,0xffd5dce3)); card.addView(quality,lp(-1,44));
        quality.setSelection(getPreferences(0).getInt("quality",0)); space(card,14);
        download=new Button(this); download.setAllCaps(false); download.setText("开始下载"); download.setTextSize(15); download.setTextColor(Color.WHITE); download.setBackground(bg(ink,9,0)); card.addView(download,lp(-1,50));
        space(card,12); card.addView(text("保存到手机的 下载 / 视频下载器 文件夹。画质以原视频可用版本为准。",12,muted,false));

        space(page,26); page.addView(text("当前任务",16,ink,true)); space(page,12);
        LinearLayout record=new LinearLayout(this); record.setOrientation(LinearLayout.VERTICAL); record.setPadding(dp(16),dp(16),dp(16),dp(16)); record.setBackground(bg(Color.WHITE,12,0xffdce2e8)); page.addView(record);
        status=text("还没有下载任务",15,ink,true); record.addView(status); space(record,8); detail=text("粘贴视频链接，点击开始下载。",12,muted,false); record.addView(detail); space(record,12);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal); progress.setMax(100); progress.setVisibility(View.GONE); record.addView(progress,lp(-1,8));

        taskActions=new LinearLayout(this); taskActions.setGravity(Gravity.END); taskActions.setVisibility(View.GONE);
        LinearLayout.LayoutParams actionsTop=new LinearLayout.LayoutParams(-1,-2); actionsTop.setMargins(0,dp(12),0,0);
        cancelBtn=secondaryBtn("取消下载");
        playBtn=secondaryBtn("播放");
        shareBtn=secondaryBtn("分享");
        retryBtn=secondaryBtn("重试");
        copyErrBtn=secondaryBtn("复制错误");
        cancelBtn.setOnClickListener(v -> cancelCurrentDownload());
        playBtn.setOnClickListener(v -> openLastVideo());
        shareBtn.setOnClickListener(v -> shareLastVideo());
        retryBtn.setOnClickListener(v -> retryLastFailed());
        copyErrBtn.setOnClickListener(v -> copyLastError());
        taskActions.addView(cancelBtn,lp(84,36));
        taskActions.addView(playBtn,lp(68,36));
        LinearLayout.LayoutParams gapLp=lp(68,36); gapLp.setMargins(dp(8),0,0,0);
        taskActions.addView(shareBtn,gapLp);
        taskActions.addView(retryBtn,lp(68,36));
        LinearLayout.LayoutParams copyLp=lp(84,36); copyLp.setMargins(dp(8),0,0,0);
        taskActions.addView(copyErrBtn,copyLp);
        record.addView(taskActions,actionsTop);

        space(page,24);
        LinearLayout footerRow=new LinearLayout(this); footerRow.setGravity(Gravity.CENTER_VERTICAL);
        engineInfo=text("文件保存在这台设备上。请只下载你有权保存的内容。",12,muted,false);
        footerRow.addView(engineInfo,new LinearLayout.LayoutParams(0,-2,1));
        updateEngineBtn=secondaryBtn("更新引擎");
        LinearLayout.LayoutParams updLp=lp(84,36); updLp.setMargins(dp(10),0,0,0);
        footerRow.addView(updateEngineBtn,updLp);
        page.addView(footerRow);

        download.setOnClickListener(v -> begin());
        updateEngineBtn.setOnClickListener(v -> updateEngine());
        handleSendIntent(getIntent());
        new Thread(this::cleanupStaleCache).start();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSendIntent(intent);
    }

    private void handleSendIntent(Intent intent) {
        if (intent != null && Intent.ACTION_SEND.equals(intent.getAction())) {
            String s = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (s != null && !s.trim().isEmpty()) { url.setText(s); url.setError(null); }
        }
    }

    private void pasteFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) { Toast.makeText(this, "剪贴板为空", Toast.LENGTH_SHORT).show(); return; }
        ClipData clip = cm.getPrimaryClip();
        if (clip != null && clip.getItemCount() > 0) {
            CharSequence value = clip.getItemAt(0).coerceToText(this);
            if (value != null && value.length() > 0) {
                url.setText(value.toString());
                url.setSelection(url.getText().length());
                url.setError(null);
            }
        }
    }

    private void setActionButtons(boolean showCancel, boolean showSaved, boolean showError) {
        runOnUiThread(() -> {
            cancelBtn.setVisibility(showCancel ? View.VISIBLE : View.GONE);
            cancelBtn.setEnabled(showCancel);
            playBtn.setVisibility(showSaved ? View.VISIBLE : View.GONE);
            shareBtn.setVisibility(showSaved ? View.VISIBLE : View.GONE);
            retryBtn.setVisibility(showError ? View.VISIBLE : View.GONE);
            copyErrBtn.setVisibility(showError ? View.VISIBLE : View.GONE);
            taskActions.setVisibility((showCancel || showSaved || showError) ? View.VISIBLE : View.GONE);
        });
    }

    private void cancelCurrentDownload() {
        if (!busy) return;
        cancelRequested = true;
        cancelBtn.setEnabled(false);
        show("正在取消", "正在停止当前下载……");
        String pid = activeProcessId;
        if (pid != null) {
            new Thread(() -> {
                try { YoutubeDL.getInstance().destroyProcessById(pid); }
                catch (Exception ignored) { }
            }).start();
        }
    }

    private void openLastVideo() {
        if (lastSavedUri == null) return;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(lastSavedUri, "video/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开视频，请确认文件仍然存在", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareLastVideo() {
        if (lastSavedUri == null) return;
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("video/*");
            i.putExtra(Intent.EXTRA_STREAM, lastSavedUri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "分享视频"));
        } catch (Exception e) {
            Toast.makeText(this, "无法分享视频，请确认文件仍然存在", Toast.LENGTH_SHORT).show();
        }
    }

    private void retryLastFailed() {
        if (busy || lastFailedLink == null) return;
        url.setText(lastFailedLink);
        quality.setSelection(Math.max(0, Math.min(3, lastFailedQuality)));
        begin();
    }

    private void copyLastError() {
        if (lastErrorFull == null || lastErrorFull.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("下载错误", lastErrorFull));
            Toast.makeText(this, "已复制错误信息", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateEngine() {
        if (busy || updatingEngine) {
            Toast.makeText(this, busy ? "请等待当前下载结束后再更新引擎" : "正在更新引擎……", Toast.LENGTH_SHORT).show();
            return;
        }
        updatingEngine = true;
        updateEngineBtn.setEnabled(false);
        updateEngineBtn.setText("更新中");
        download.setEnabled(false);
        show("正在更新引擎", "正在检查 yt-dlp nightly 最新版本……");
        new Thread(() -> {
            try {
                YoutubeDL.getInstance().init(getApplicationContext());
                YoutubeDL.UpdateStatus result = YoutubeDL.getInstance().updateYoutubeDL(getApplicationContext(), YoutubeDL.UpdateChannel._NIGHTLY);
                String version = null;
                try { version = YoutubeDL.getInstance().version(getApplicationContext()); } catch (Exception ignored) { }
                String verLabel = (version == null || version.trim().isEmpty()) ? "" : "（" + version.trim() + "）";
                if (result == YoutubeDL.UpdateStatus.DONE) {
                    show("引擎已更新", "yt-dlp 已更新至最新版本" + verLabel + "。");
                } else {
                    show("已是最新", "yt-dlp 无需更新" + verLabel + "。");
                }
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "请检查网络或代理后重试。" : e.getMessage();
                show("引擎更新失败", msg.length() > 260 ? msg.substring(msg.length() - 260) : msg);
            } finally {
                updatingEngine = false;
                runOnUiThread(() -> {
                    updateEngineBtn.setText("更新引擎");
                    updateEngineBtn.setEnabled(true);
                    download.setEnabled(true);
                });
            }
        }).start();
    }

    private void cleanupStaleCache() {
        File cache = getCacheDir();
        if (cache == null) return;
        File[] children = cache.listFiles();
        if (children == null) return;
        long cutoff = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(1);
        for (File f : children) {
            if (f.isDirectory() && f.getName().startsWith("job-") && f.lastModified() < cutoff) {
                deleteRecursively(f);
            }
        }
    }

    private static void deleteRecursively(File target) {
        if (target == null || !target.exists()) return;
        if (target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        target.delete();
    }

    private static boolean isVideoFile(File f) {
        if (!f.isFile()) return false;
        String name = f.getName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".part") || name.endsWith(".ytdl") || name.endsWith(".temp")) return false;
        return name.endsWith(".mp4") || name.endsWith(".mkv") || name.endsWith(".webm")
            || name.endsWith(".mov") || name.endsWith(".m4v") || name.endsWith(".flv")
            || name.endsWith(".ts") || name.endsWith(".avi");
    }

    private static File findCompletedVideo(File work) {
        File[] videos = work.listFiles(MainActivity::isVideoFile);
        if (videos != null && videos.length > 0) {
            File largest = videos[0];
            for (int i = 1; i < videos.length; i++) {
                if (videos[i].length() > largest.length()) largest = videos[i];
            }
            return largest;
        }
        File[] fallback = work.listFiles(f -> f.isFile() && !f.getName().endsWith(".part") && !f.getName().endsWith(".ytdl") && !f.getName().endsWith(".temp"));
        if (fallback != null && fallback.length == 1) return fallback[0];
        return null;
    }

    private static String formatEta(long etaSeconds) {
        if (etaSeconds <= 0) return "";
        if (etaSeconds >= 3600) {
            return String.format(Locale.CHINA, " · 剩余 %d:%02d:%02d", etaSeconds / 3600, (etaSeconds / 60) % 60, etaSeconds % 60);
        }
        return String.format(Locale.CHINA, " · 剩余 %d:%02d", etaSeconds / 60, etaSeconds % 60);
    }

    private void onDownloadProgress(float percent, long eta, String line) {
        runOnUiThread(() -> {
            if (cancelRequested) return;
            String lower = line == null ? "" : line.toLowerCase(Locale.ROOT);
            if (lower.contains("[merger]") || lower.contains("[fixup") || lower.contains("merging formats") || lower.contains("extracting audio")) {
                progress.setIndeterminate(true);
                detail.setText("正在合并音视频，请稍候……");
                return;
            }
            progress.setIndeterminate(false);
            progress.setProgress(Math.max(0, Math.min(100, (int) percent)));
            detail.setText(String.format(Locale.CHINA, "下载中 %.1f%%%s", percent, formatEta(eta)));
        });
    }

    private void show(String title,String info) { runOnUiThread(() -> {status.setText(title); detail.setText(info);}); }

    private void begin() {
        if (busy || updatingEngine) return;
        String link=PlatformLinks.normalize(PlatformLinks.extract(url.getText().toString())); Uri uri=Uri.parse(link);
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())) || uri.getHost()==null) { url.setError("请输入完整的视频网址"); return; }
        int selected=quality.getSelectedItemPosition(); getPreferences(0).edit().putInt("quality",selected).apply();
        busy=true; cancelRequested=false; lastSavedUri=null; lastFailedLink=null; lastErrorFull=null;
        activeProcessId="job-"+System.nanoTime();
        download.setEnabled(false); updateEngineBtn.setEnabled(false);
        progress.setVisibility(View.VISIBLE); progress.setIndeterminate(true);
        setActionButtons(true, false, false);
        show("正在准备", "首次运行需要准备下载组件，请稍候。");
        new Thread(() -> runDownload(link,selected,activeProcessId)).start();
    }

    private void runDownload(String link,int selected,String processId) {
        File work=new File(getCacheDir(),"job-"+System.currentTimeMillis()); work.mkdirs();
        try {
            YoutubeDL.getInstance().init(getApplicationContext()); FFmpeg.getInstance().init(getApplicationContext());
            if(cancelRequested) throw new DownloadCancelled();
            String requestLink=link; boolean douyin=PlatformLinks.douyin(link); boolean twitter=PlatformLinks.twitter(link); boolean wechat=WeChatArticle.isArticle(link); boolean completeFallback=false;
            WeChatArticle.Video wechatVideo=null;
            if(wechat) { show("正在下载", "正在查找公众号文章中的视频……");wechatVideo=selectArticleVideo(WeChatArticle.resolveAll(link,selected));requestLink=wechatVideo.url; }
            if(cancelRequested) throw new DownloadCancelled();
            if(douyin && PlatformLinks.douyinId(link).isEmpty()) { try { requestLink="https://www.douyin.com/video/"+DouyinGuest.resolveId(link); } catch(Exception ignored) {} }
            File plugins=douyin ? prepareDouyinPlugin() : twitter ? prepareNetworkFix() : null;
            YoutubeDLRequest req=new YoutubeDLRequest(requestLink);
            if(plugins!=null) req.addOption("--plugin-dirs",plugins.getAbsolutePath());
            if(wechat) { req.addOption("--referer",link); req.addOption("--user-agent",WeChatArticle.UA); }
            req.addOption("--no-update"); req.addOption("--no-playlist"); req.addOption("--no-mtime"); req.addOption("--restrict-filenames"); req.addOption("--windows-filenames");
            if(twitter)req.addOption("--playlist-items","1");
            req.addOption("--merge-output-format","mp4"); req.addOption("-o",new File(work,wechat ? "wechat-"+wechatVideo.id+".%(ext)s" : "%(title).100B-%(id)s.%(ext)s").getAbsolutePath());
            if(selected>0) { String[] sizes={"","2160","1080","720"}; req.addOption("--format-sort-force"); req.addOption("-S","res:"+sizes[selected]); }
            show("正在下载", "正在解析视频链接……");
            try {
                YoutubeDL.getInstance().execute(req, processId, (percent, eta, line) -> { onDownloadProgress(percent, eta, line); return Unit.INSTANCE; });
            } catch(Exception first) {
                if(cancelRequested) throw new DownloadCancelled();
                if(twitter && retryTwitter(first)) {
                    File[] partial=work.listFiles();if(partial!=null)for(File f:partial)deleteRecursively(f);
                    show("正在下载", "正在尝试 X 的备用公开接口……");
                    YoutubeDLRequest retry=new YoutubeDLRequest(requestLink);retry.addOption("--plugin-dirs",plugins.getAbsolutePath());retry.addOption("--no-update");retry.addOption("--no-playlist");retry.addOption("--playlist-items","1");
                    retry.addOption("--extractor-args","twitter:api=syndication");retry.addOption("--no-mtime");retry.addOption("--restrict-filenames");retry.addOption("--windows-filenames");retry.addOption("--merge-output-format","mp4");
                    retry.addOption("-o",new File(work,"%(title).100B-%(id)s.%(ext)s").getAbsolutePath());
                    if(selected>0){String[] sizes={"","2160","1080","720"};retry.addOption("--format-sort-force");retry.addOption("-S","res:"+sizes[selected]);}
                    YoutubeDL.getInstance().execute(retry,processId,(percent,eta,line) -> { onDownloadProgress(percent, eta, line); return Unit.INSTANCE; });
                } else if(douyin) {
                    show("正在下载", "尝试抖音公开游客页面……");
                    String id,media; try { id=DouyinGuest.resolveId(link); media=DouyinGuest.resolve("https://www.douyin.com/video/"+id); } catch(Exception unavailable) { throw first; }
                    if(cancelRequested) throw new DownloadCancelled();
                    YoutubeDLRequest guest=new YoutubeDLRequest(media); guest.addOption("--no-update");guest.addOption("--no-playlist"); guest.addOption("--user-agent",DouyinGuest.UA); guest.addOption("--referer","https://www.iesdouyin.com/"); guest.addOption("-o",new File(work,"douyin-"+id+".%(ext)s").getAbsolutePath());
                    YoutubeDL.getInstance().execute(guest,processId,(percent,eta,line) -> { onDownloadProgress(percent, eta, line); return Unit.INSTANCE; });
                } else throw first;
            }
            if(cancelRequested) throw new DownloadCancelled();
            File video=findCompletedVideo(work);
            if(video==null) throw new IOException("没有找到完整的视频文件");
            boolean hasAudio=validate(video);
            if(douyin && !hasAudio) {
                show("正在下载", "所选版本没有声音，正在尝试原站的完整版本……");
                try {
                    String fallbackPrefix="douyin-"+PlatformLinks.douyinId(requestLink)+"-complete.";
                    YoutubeDLRequest fallback=new YoutubeDLRequest(requestLink);
                    fallback.addOption("--plugin-dirs",plugins.getAbsolutePath()); fallback.addOption("--no-playlist"); fallback.addOption("--no-mtime"); fallback.addOption("--restrict-filenames");
                    fallback.addOption("-f","download_addr-0/download_addr-1/download_addr-2"); fallback.addOption("-o",new File(work,fallbackPrefix+"%(ext)s").getAbsolutePath());
                    YoutubeDL.getInstance().execute(fallback,processId,null);
                    File original=video;
                    File[] candidates=work.listFiles(f -> f.isFile() && !f.equals(original) && f.getName().startsWith(fallbackPrefix) && isVideoFile(f));
                    if(candidates!=null && candidates.length>=1 && validate(candidates[0])) { video=candidates[0];hasAudio=true;completeFallback=true; }
                } catch(Exception fallbackError) {
                    if(cancelRequested) throw new DownloadCancelled();
                    android.util.Log.w("VideoDownload","Original audio fallback unavailable; saving the video without audio");
                }
            }
            if(cancelRequested) throw new DownloadCancelled();
            String saveName=outputName(video.getName(),hasAudio);
            Uri saved=save(video,saveName);
            String actualName=savedName(saved,saveName);
            lastSavedUri=saved;
            try { HistoryStore.get(this).record(saved,actualName,System.currentTimeMillis()); }
            catch(Exception historyError) { android.util.Log.w("DownloadHistory","Unable to record download",historyError); }
            show("已保存", "下载 / 视频下载器 / "+actualName+(completeFallback ? "\n原站完整版本，可能带水印。" : "")+(!hasAudio ? "\n原视频没有音轨。" : ""));
            setActionButtons(false, true, false);
            runOnUiThread(() -> {progress.setIndeterminate(false);progress.setProgress(100);});
        } catch(Exception e) {
            if(e instanceof DownloadCancelled || cancelRequested) {
                show("已取消", "下载已停止。");
                setActionButtons(false, false, false);
            } else if(e instanceof VideoChoiceCancelled) {
                show("已取消", "未开始下载。");
                setActionButtons(false, false, false);
            } else {
                lastFailedLink=link;
                lastFailedQuality=selected;
                lastErrorFull=e.getMessage()==null ? e.toString() : e.getMessage();
                show("下载失败",PlatformLinks.friendlyError(link,lastErrorFull));
                setActionButtons(false, false, true);
            }
            runOnUiThread(() -> progress.setVisibility(View.GONE));
        } finally {
            deleteRecursively(work);
            activeProcessId=null;
            busy=false;
            runOnUiThread(() -> { download.setEnabled(true); updateEngineBtn.setEnabled(true); });
        }
    }

    private static final class DownloadCancelled extends IOException { }
    private static final class VideoChoiceCancelled extends IOException { }

    private WeChatArticle.Video selectArticleVideo(List<WeChatArticle.Video> videos) throws IOException,InterruptedException {
        List<WeChatArticle.Video> available=new ArrayList<>();for(WeChatArticle.Video v:videos)if(v.url!=null)available.add(v);
        if(available.isEmpty())throw new IOException("文章没有返回可用的视频地址");
        if(videos.size()==1)return available.get(0);
        CountDownLatch done=new CountDownLatch(1);AtomicReference<WeChatArticle.Video> chosen=new AtomicReference<>();
        String[] labels=new String[available.size()];
        for(int i=0;i<available.size();i++) { WeChatArticle.Video v=available.get(i);long seconds=v.duration;
            String time=seconds>0 ? (seconds>=3600 ? String.format(Locale.CHINA,"%d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60) : String.format(Locale.CHINA,"%d:%02d",seconds/60,seconds%60)) : "时长未知";
            labels[i]=String.format(Locale.CHINA,"视频 %d · %s · %d×%d",v.position,time,v.width,v.height);
        }
        show("选择视频", "请选择文章中要下载的视频。");
        runOnUiThread(() -> {
            if(isFinishing() || isDestroyed()){done.countDown();return;}
            videoChoiceDialog=new AlertDialog.Builder(this).setTitle("选择要下载的视频")
                .setItems(labels,(dialog,index) -> chosen.set(available.get(index)))
                .setNegativeButton("取消",(dialog,which) -> {}).create();
            videoChoiceDialog.setOnDismissListener(dialog -> { videoChoiceDialog=null;done.countDown(); });
            videoChoiceDialog.show();
        });
        boolean finished=done.await(5,TimeUnit.MINUTES);
        if(!finished)runOnUiThread(() -> { if(videoChoiceDialog!=null)videoChoiceDialog.dismiss(); });
        if(chosen.get()==null)throw new VideoChoiceCancelled();
        return chosen.get();
    }

    @Override protected void onDestroy() { if(videoChoiceDialog!=null)videoChoiceDialog.dismiss();super.onDestroy(); }

    private File prepareDouyinPlugin() throws IOException {
        File root=new File(getFilesDir(),"downloader-plugins"); File folder=new File(root,"douyin/yt_dlp_plugins/extractor");
        if(!folder.isDirectory() && !folder.mkdirs()) throw new IOException("无法准备抖音下载组件");
        File target=new File(folder,"douyin_android.py");
        try(InputStream in=getAssets().open("douyin_android.py"); OutputStream out=new FileOutputStream(target)) { byte[] b=new byte[8192]; int n; while((n=in.read(b))!=-1)out.write(b,0,n); }
        return root;
    }

    private File prepareNetworkFix() throws IOException {
        File root=new File(getFilesDir(),"network-fix-plugins");File folder=new File(root,"network/yt_dlp_plugins/extractor");
        if(!folder.isDirectory() && !folder.mkdirs())throw new IOException("无法准备下载组件");
        try(InputStream in=getAssets().open("urllib_read_fix.py");OutputStream out=new FileOutputStream(new File(folder,"urllib_read_fix.py"))) {byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
        return root;
    }

    private boolean retryTwitter(Exception error) {
        String msg=error.getMessage();if(msg==null)return false;msg=msg.toLowerCase(Locale.ROOT);
        return msg.contains("i/o operation on closed file") || msg.contains("guest token") || msg.contains("graphql") || msg.contains("syndication") || msg.contains("unable to extract") || msg.contains("no video formats") || msg.contains("http error 401") || msg.contains("http error 403") || msg.contains("http error 404") || msg.contains("http error 429") || msg.contains("timed out") || msg.contains("connection reset") || msg.contains("ssl");
    }

    private boolean validate(File file) throws IOException {
        MediaExtractor ex=new MediaExtractor(); boolean video=false,audio=false;
        try { ex.setDataSource(file.getAbsolutePath()); for(int i=0;i<ex.getTrackCount();i++){String mime=ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME); if(mime!=null){video|=mime.startsWith("video/");audio|=mime.startsWith("audio/");}} }
        finally { ex.release(); }
        if(!video) throw new IOException("下载结果缺少画面，未保存。");
        return audio;
    }

    private static String outputName(String name,boolean hasAudio) {
        if(hasAudio) return name;
        int dot=name.lastIndexOf('.');
        return dot>0 ? name.substring(0,dot)+" [无声音]"+name.substring(dot) : name+" [无声音]";
    }

    private String savedName(Uri uri,String fallback) {
        try(android.database.Cursor c=getContentResolver().query(uri,new String[]{MediaStore.MediaColumns.DISPLAY_NAME},null,null,null)) {
            if(c!=null && c.moveToFirst() && c.getString(0)!=null) return c.getString(0);
        } catch(Exception ignored) { }
        return fallback;
    }

    private Uri save(File file,String displayName) throws IOException {
        String name=file.getName().toLowerCase(Locale.ROOT); String mime=name.endsWith(".webm") ? "video/webm" : name.endsWith(".mkv") ? "video/x-matroska" : "video/mp4";
        ContentValues cv=new ContentValues(); cv.put(MediaStore.MediaColumns.DISPLAY_NAME,displayName); cv.put(MediaStore.MediaColumns.MIME_TYPE,mime); cv.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/视频下载器"); cv.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri dest=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,cv); if(dest==null) throw new IOException("无法创建下载文件");
        try { try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(dest)){ if(out==null) throw new IOException("无法写入文件"); byte[] b=new byte[65536]; int n; while((n=in.read(b))!=-1) out.write(b,0,n); } cv.clear();cv.put(MediaStore.MediaColumns.IS_PENDING,0);getContentResolver().update(dest,cv,null,null); }
        catch(Exception e) { getContentResolver().delete(dest,null,null); throw new IOException("保存失败："+e.getMessage(),e); }
        return dest;
    }
}
