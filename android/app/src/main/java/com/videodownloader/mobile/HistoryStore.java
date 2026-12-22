package com.videodownloader.mobile;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class HistoryStore extends SQLiteOpenHelper {
    static final class Entry {
        final Uri uri; final String name; final long added; final long size;
        Entry(String uri,String name,long added) { this(uri,name,added,-1L); }
        Entry(String uri,String name,long added,long size) { this.uri=Uri.parse(uri);this.name=name;this.added=added;this.size=size; }
    }
    private static HistoryStore instance;
    private final Context context;
    private HistoryStore(Context context) { super(context,"download_history.db",null,1);this.context=context.getApplicationContext(); }
    static synchronized HistoryStore get(Context context) { if(instance==null)instance=new HistoryStore(context.getApplicationContext());return instance; }
    @Override public void onCreate(SQLiteDatabase db) { db.execSQL("CREATE TABLE downloads (uri TEXT PRIMARY KEY, name TEXT NOT NULL, added INTEGER NOT NULL, hidden INTEGER NOT NULL DEFAULT 0)"); }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) { }

    synchronized void record(Uri uri,String suggestedName,long time) {
        String name=suggestedName;
        try(Cursor c=context.getContentResolver().query(uri,new String[]{MediaStore.MediaColumns.DISPLAY_NAME},null,null,null)) {
            if(c!=null && c.moveToFirst() && c.getString(0)!=null) name=c.getString(0);
        } catch(RuntimeException ignored) { }
        insert(uri,name,time);
    }
    private void insert(Uri uri,String name,long time) {
        ContentValues values=new ContentValues(); values.put("uri",uri.toString()); values.put("name",name);values.put("added",time);values.put("hidden",0);
        getWritableDatabase().insertWithOnConflict("downloads",null,values,SQLiteDatabase.CONFLICT_IGNORE);
    }
    synchronized void hide(Uri uri) {
        ContentValues v=new ContentValues();v.put("hidden",1);getWritableDatabase().update("downloads",v,"uri=?",new String[]{uri.toString()});
    }
    synchronized void deleteVideoAndHide(Uri uri) throws IOException {
        int deleted=context.getContentResolver().delete(uri,null,null);
        if(deleted<=0) throw new IOException("文件不存在或无法删除");
        hide(uri);
    }
    synchronized List<Entry> refresh() {
        List<Entry> entries=new ArrayList<>();
        java.util.HashMap<String,Long> sizes=new java.util.HashMap<>();
        if(Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) {
            if(importExisting(sizes)) removeMissing();
        }
        try(Cursor c=getReadableDatabase().query("downloads",new String[]{"uri","name","added"},"hidden=0",null,null,null,"added DESC, uri DESC")) {
            while(c.moveToNext()) {
                String uri=c.getString(0);
                Long size=sizes.get(uri);
                entries.add(new Entry(uri,c.getString(1),c.getLong(2),size==null ? -1L : size));
            }
        }
        return entries;
    }
    private boolean importExisting(java.util.Map<String,Long> sizes) {
        ContentResolver resolver=context.getContentResolver();
        String[] projection={MediaStore.MediaColumns._ID,MediaStore.MediaColumns.DISPLAY_NAME,MediaStore.MediaColumns.DATE_ADDED,MediaStore.MediaColumns.SIZE};
        String where=MediaStore.MediaColumns.RELATIVE_PATH+"=? AND "+MediaStore.MediaColumns.OWNER_PACKAGE_NAME+"=? AND "+MediaStore.MediaColumns.IS_PENDING+"=0 AND "+MediaStore.MediaColumns.MIME_TYPE+" LIKE ?";
        String[] args={Environment.DIRECTORY_DOWNLOADS+"/视频下载器/",context.getPackageName(),"video/%"};
        try(Cursor c=resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,projection,where,args,null)) {
            if(c==null)return false;
            while(c.moveToNext()) {
                Uri uri=ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI,c.getLong(0));
                String name=c.getString(1); insert(uri,name==null ? "视频" : name,c.getLong(2)*1000L);
                if(!c.isNull(3)) sizes.put(uri.toString(),c.getLong(3));
            }
            return true;
        } catch(RuntimeException e) { android.util.Log.w("DownloadHistory","Unable to scan downloads",e);return false; }
    }
    private void removeMissing() {
        ArrayList<String> missing=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("downloads",new String[]{"uri"},"hidden=0",null,null,null,null)) {
            while(c.moveToNext()) {
                String uri=c.getString(0);
                try(ParcelFileDescriptor fd=context.getContentResolver().openFileDescriptor(Uri.parse(uri),"r")) { /* Only delete records after a definite missing-file response. */ }
                catch(FileNotFoundException e) { missing.add(uri); }
                catch(Exception e) { android.util.Log.w("DownloadHistory","Unable to check a downloaded file"); }
            }
        }
        SQLiteDatabase db=getWritableDatabase(); for(String uri:missing) db.delete("downloads","uri=? AND hidden=0",new String[]{uri});
    }
}
