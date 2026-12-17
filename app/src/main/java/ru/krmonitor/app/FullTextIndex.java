package ru.krmonitor.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import java.io.*;
import java.net.HttpURLConnection;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.GZIPInputStream;
import org.json.JSONObject;

final class FullTextIndex {
    static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    static final String PATH="/search-v1/index.sqlite.gz";
    private static final long MAX_COMPRESSED=600L*1024*1024, MAX_DB=1500L*1024*1024;
    private static File file(Context c){return new File(c.getFilesDir(),"kr-text-v1.sqlite");}
    static boolean available(Context c){return file(c).isFile();}
    static SQLiteDatabase open(Context c){return SQLiteDatabase.openDatabase(file(c).getPath(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS);}
    static void refreshIfInstalled(Context c) {
        refreshIfInstalled(c,false);
    }
    static void refreshIfInstalled(Context c,boolean force) {
        Context app=c.getApplicationContext();
        if(available(app)) WORK.execute(()->{try{refresh(app,force);}catch(Exception ignored){}});
    }
    static synchronized boolean refresh(Context c,boolean force) throws Exception {
        android.content.SharedPreferences p=c.getSharedPreferences("fulltext",0);
        if(!force && available(c) && System.currentTimeMillis()-p.getLong("checked",0)<12*3600*1000L) return false;
        String query="?public_key="+Uri.encode(PdfManager.BACKUP_FOLDER)+"&path="+Uri.encode(PATH);
        JSONObject meta=PdfManager.getJson(PdfManager.DISK_API+query+"&fields="+Uri.encode("type,size,sha256"));
        String hash=meta.optString("sha256","");
        long size=meta.optLong("size",-1);
        if(!"file".equals(meta.optString("type"))||!hash.matches("[0-9a-fA-F]{64}")||size<=0||size>MAX_COMPRESSED) throw new IOException("Некорректный индекс");
        if(available(c)&&hash.equalsIgnoreCase(p.getString("hash",""))) {
            p.edit().putLong("checked",System.currentTimeMillis()).apply();return false;
        }
        long free=c.getFilesDir().getUsableSpace();
        if(free<size*2+32*1024*1024L) throw new IOException("Недостаточно свободного места");
        File tmp=File.createTempFile("kr-index-",".gz",c.getFilesDir());
        File dbtmp=null;
        try {
            String href=PdfManager.getJson(PdfManager.DISK_API+"/download"+query).getString("href");
            HttpURLConnection conn=PdfManager.connect(href,10000,60000,"application/octet-stream");
            try {
                if(conn.getResponseCode()!=200) throw new IOException("Не удалось загрузить индекс");
                long count=0; MessageDigest digest=MessageDigest.getInstance("SHA-256");
                try(InputStream in=conn.getInputStream();OutputStream out=new FileOutputStream(tmp)){
                    byte[] buf=new byte[65536];int n;
                    while((n=in.read(buf))!=-1) {count+=n;if(count>size)throw new IOException("Размер индекса не совпадает"); digest.update(buf,0,n);out.write(buf,0,n);}
                }
                if(count!=size||!hex(digest.digest()).equalsIgnoreCase(hash)) throw new IOException("Проверка индекса не пройдена");
            } finally {conn.disconnect();}
            dbtmp=File.createTempFile("kr-index-",".sqlite",c.getFilesDir());
            try(InputStream in=new GZIPInputStream(new FileInputStream(tmp));OutputStream out=new FileOutputStream(dbtmp)){
                byte[] buf=new byte[65536];int n;long count=0;
                while((n=in.read(buf))!=-1){count+=n;if(count>MAX_DB)throw new IOException("Индекс слишком большой");out.write(buf,0,n);}
            }
            try(SQLiteDatabase db=SQLiteDatabase.openDatabase(dbtmp.getPath(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS);
                Cursor check=db.rawQuery("PRAGMA quick_check",null)){
                if(!check.moveToFirst()||!"ok".equals(check.getString(0)))throw new IOException("Поврежденный индекс");
                try(Cursor version=db.rawQuery("PRAGMA user_version",null); Cursor docs=db.rawQuery("SELECT count(*) FROM documents",null)){
                    if(!version.moveToFirst()||version.getInt(0)!=1||!docs.moveToFirst()||docs.getInt(0)<1)throw new IOException("Несовместимый индекс");
                }
            }
            Files.move(dbtmp.toPath(),file(c).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            p.edit().putString("hash",hash).putLong("checked",System.currentTimeMillis()).apply();
            return true;
        } finally {tmp.delete();if(dbtmp!=null)dbtmp.delete();}
    }
    static String hex(byte[] bytes){StringBuilder s=new StringBuilder();for(byte b:bytes)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
    static String sha(File f)throws Exception{
        MessageDigest d=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)d.update(b,0,n);}
        return hex(d.digest());
    }
}
