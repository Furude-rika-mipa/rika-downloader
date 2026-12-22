package com.videodownloader.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class HistoryActivity extends Activity {
    private final int ink=0xff16191d, muted=0xff707e8e;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicBoolean loading=new AtomicBoolean();
    private LinearLayout list;
    private TextView count;
    private boolean visible;
    private String lastRendered;
    private final Runnable periodic=new Runnable() { @Override public void run() { if(visible) { reload();main.postDelayed(this,20000); } } };
    private final ContentObserver observer=new ContentObserver(main) { @Override public void onChange(boolean selfChange) { if(visible) reload(); } };

    private int dp(float n) { return (int)(n*getResources().getDisplayMetrics().density+.5f); }
    private LinearLayout.LayoutParams lp(int w,int h) { return new LinearLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h)); }
    private TextView text(String value,int size,int color,boolean bold) { TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(color);if(bold)v.setTypeface(null,Typeface.BOLD);return v; }
    private GradientDrawable bg(int color,int border,int radius) { GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d; }
    private Button button(String label) { Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setTextSize(13);b.setTextColor(ink);b.setBackground(bg(Color.WHITE,0xffd5dce3,8));return b; }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xffeef0f2);setContentView(root);ScreenInsets.apply(this,root);
        LinearLayout stripes=new LinearLayout(this);for(int c:new int[]{0xff0db4bb,0xffefb921,0xffd04483,0xff315ce9}) { View v=new View(this);v.setBackgroundColor(c);stripes.addView(v,new LinearLayout.LayoutParams(0,dp(3),1)); } root.addView(stripes);
        LinearLayout header=new LinearLayout(this);header.setPadding(dp(22),dp(20),dp(22),dp(12));header.setGravity(Gravity.CENTER_VERTICAL);root.addView(header);
        Button back=button("返回");back.setOnClickListener(v -> finish());header.addView(back,lp(68,40));
        TextView title=text("下载历史",22,ink,true);LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(0,-2,1);titleLp.setMargins(dp(14),0,0,0);header.addView(title,titleLp);
        count=text("",12,muted,false);header.addView(count);
        TextView note=text("删除记录时可以选择是否删除本地视频。",12,muted,false);note.setPadding(dp(22),0,dp(22),dp(14));root.addView(note);
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        list=new LinearLayout(this);list.setPadding(dp(22),0,dp(22),dp(28));list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);
    }
    @Override protected void onStart() { super.onStart();visible=true;getContentResolver().registerContentObserver(MediaStore.Downloads.EXTERNAL_CONTENT_URI,true,observer);main.post(periodic); }
    @Override protected void onStop() { visible=false;main.removeCallbacks(periodic);getContentResolver().unregisterContentObserver(observer);super.onStop(); }
    @Override protected void onDestroy() { worker.shutdown();super.onDestroy(); }
    private void reload() {
        if(!visible || !loading.compareAndSet(false,true))return;
        worker.execute(() -> {
            try { List<HistoryStore.Entry> data=HistoryStore.get(getApplicationContext()).refresh(); main.post(() -> { if(visible)render(data); }); }
            catch(Exception e) { android.util.Log.w("DownloadHistory","Unable to load history",e);main.post(() -> { if(visible)Toast.makeText(this,"暂时无法读取下载历史",Toast.LENGTH_SHORT).show(); }); }
            finally { loading.set(false); }
        });
    }
    private static String formatSize(long bytes) {
        if(bytes<=0) return "";
        if(bytes>=1024L*1024L*1024L) return String.format(java.util.Locale.CHINA," · %.2f GB",bytes/(1024.0*1024.0*1024.0));
        if(bytes>=1024L*1024L) return String.format(java.util.Locale.CHINA," · %.1f MB",bytes/(1024.0*1024.0));
        return String.format(java.util.Locale.CHINA," · %d KB",Math.max(1L,bytes/1024L));
    }
    private void render(List<HistoryStore.Entry> entries) {
        StringBuilder signature=new StringBuilder(); for(HistoryStore.Entry entry:entries) signature.append(entry.uri).append('\n').append(entry.name).append('\n').append(entry.added).append('\n').append(entry.size).append('\n');
        String next=signature.toString(); if(next.equals(lastRendered)) return; lastRendered=next;
        list.removeAllViews();count.setText(entries.size()+" 条");
        if(entries.isEmpty()) { TextView empty=text("还没有下载记录\n下载完成后，视频会显示在这里。",14,muted,false);empty.setPadding(dp(16),dp(20),dp(16),dp(20));empty.setBackground(bg(Color.WHITE,0xffdce2e8,12));list.addView(empty,lp(-1,-2));return; }
        DateFormat format=DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT);
        for(HistoryStore.Entry entry:entries) {
            LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(16),dp(15),dp(16),dp(15));card.setBackground(bg(Color.WHITE,0xffdce2e8,12));
            LinearLayout.LayoutParams itemLp=lp(-1,-2);itemLp.setMargins(0,0,0,dp(10));list.addView(card,itemLp);
            TextView name=text(entry.name,15,ink,true);name.setMaxLines(2);card.addView(name);
            TextView date=text(format.format(new Date(entry.added))+formatSize(entry.size)+" · 已保存",12,muted,false);LinearLayout.LayoutParams dateLp=lp(-1,-2);dateLp.setMargins(0,dp(8),0,dp(12));card.addView(date,dateLp);
            LinearLayout actions=new LinearLayout(this);actions.setGravity(Gravity.END);card.addView(actions);
            Button open=button("播放");actions.addView(open,lp(72,38));open.setOnClickListener(v -> { try { Intent i=new Intent(Intent.ACTION_VIEW);i.setDataAndType(entry.uri,"video/*");i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(i); } catch(Exception e) { Toast.makeText(this,"无法打开视频，请确认文件仍然存在",Toast.LENGTH_SHORT).show();reload(); } });
            Button share=button("分享");LinearLayout.LayoutParams shareLp=lp(72,38);shareLp.setMargins(dp(8),0,0,0);actions.addView(share,shareLp);share.setOnClickListener(v -> { try { Intent i=new Intent(Intent.ACTION_SEND);i.setType("video/*");i.putExtra(Intent.EXTRA_STREAM,entry.uri);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(Intent.createChooser(i,"分享视频")); } catch(Exception e) { Toast.makeText(this,"无法分享视频，请确认文件仍然存在",Toast.LENGTH_SHORT).show();reload(); } });
            Button remove=button("删除记录");LinearLayout.LayoutParams removeLp=lp(92,38);removeLp.setMargins(dp(8),0,0,0);actions.addView(remove,removeLp);
            remove.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("删除下载记录")
                .setMessage(entry.name+"\n\n删除本地视频后将无法从这里恢复。")
                .setNeutralButton("只删记录",(dialog,which) -> removeEntry(entry,remove,false))
                .setPositiveButton("同时删除视频",(dialog,which) -> removeEntry(entry,remove,true))
                .setNegativeButton("取消",null).show());
        }
    }
    private void removeEntry(HistoryStore.Entry entry,Button remove,boolean deleteVideo) {
        remove.setEnabled(false);
        worker.execute(() -> {
            try {
                HistoryStore store=HistoryStore.get(getApplicationContext());
                if(deleteVideo) store.deleteVideoAndHide(entry.uri); else store.hide(entry.uri);
                main.post(() -> { if(visible)reload(); });
            } catch(Exception e) {
                android.util.Log.w("DownloadHistory",deleteVideo ? "Unable to delete downloaded file" : "Unable to delete record",e);
                main.post(() -> { remove.setEnabled(true);Toast.makeText(this,deleteVideo ? "无法删除本地视频，记录已保留" : "删除记录失败",Toast.LENGTH_LONG).show(); });
            }
        });
    }
}
