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
    interface Progress { void show(String status); }
    private static void progress(Progress p,String status){if(p!=null)p.show(status);}
    static String installedVersion(Context c){
        android.content.SharedPreferences p=c.getSharedPreferences("fulltext",0);
        String h=p.getString("hash","");
        long t=p.getLong("installed_at",0);
        String modified=p.getString("remote_modified","");
        String date=modified.length()>=10?"Опубликован: "+modified.substring(8,10)+"."+modified.substring(5,7)+"."+modified.substring(0,4)
            :t>0?"Загружен: "+java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(new Date(t)):"Индекс установлен";
        return date+(h.length()>=12?" · "+h.substring(0,12):"");
    }
    static String reason(Exception e){
        if(e instanceof java.net.SocketTimeoutException)return "Превышено время ожидания ответа.";
        if(e instanceof java.net.UnknownHostException)return "Нет соединения с сервером.";
        if(e instanceof javax.net.ssl.SSLException)return "Не удалось установить защищённое соединение.";
        if(e instanceof java.util.zip.ZipException)return "Не удалось распаковать индекс.";
        String m=e.getMessage();
        if(m!=null&&(m.startsWith("Индекс ")||m.startsWith("Размер ")||m.startsWith("Проверка ")||m.startsWith("Недостаточно ")||m.startsWith("Некорректный ")||m.startsWith("Несовместимый ")||m.startsWith("Не удалось ")||m.startsWith("Сервер ")||m.startsWith("Поврежденный "))&&!m.contains("://"))return m;
        return "Ошибка "+e.getClass().getSimpleName()+".";
    }
    private static JSONObject indexJson(String address)throws Exception{
        HttpURLConnection conn=PdfManager.connect(address,15000,30000,"application/json");
        conn.setRequestProperty("Cache-Control","no-cache, no-store, max-age=0");
        conn.setRequestProperty("Pragma","no-cache");
        try{
            int code=conn.getResponseCode();
            if(code!=200)throw new IOException("Сервер вернул HTTP "+code+".");
            try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[4096];int n;
                while((n=in.read(b))!=-1){if(out.size()+n>1024*1024)throw new IOException("Некорректный ответ сервера.");out.write(b,0,n);}
                return new JSONObject(out.toString("UTF-8"));
            }
        }finally{conn.disconnect();}
    }
    static long downloadSize(Context c)throws Exception{
        JSONObject meta=remoteMetadata();
        long size=meta.optLong("size",-1);
        String hash=meta.optString("sha256","");
        if(!"file".equals(meta.optString("type"))||!hash.matches("[0-9a-fA-F]{64}")||size<=0||size>MAX_COMPRESSED)throw new IOException("Некорректный индекс");
        android.content.SharedPreferences p=c.getSharedPreferences("fulltext",0);
        if(hasCurrentSchema(c)&&hash.equalsIgnoreCase(p.getString("hash",""))){
            p.edit().putString("remote_modified",meta.optString("modified","")).putLong("checked",System.currentTimeMillis()).apply();
            return 0;
        }
        return size;
    }
    private static String remoteQuery(){return "?public_key="+Uri.encode(PdfManager.BACKUP_FOLDER)+"&path="+Uri.encode(PATH);}
    private static JSONObject remoteMetadata()throws Exception{
        return indexJson(PdfManager.DISK_API+remoteQuery()+"&fields="+Uri.encode("type,size,sha256,modified"));
    }
    static boolean refresh(Context c,boolean force)throws Exception{return refresh(c,force,null);}
    static synchronized boolean refresh(Context c,boolean force,Progress progress)throws Exception{
        Exception last=null;
        for(int attempt=1;attempt<=3;attempt++){
            try{return refreshOnce(c,force,progress);}
            catch(Exception e){
                last=e;
                if(reason(e).startsWith("Недостаточно")||attempt==3)throw e;
                progress(progress,"Повторная попытка "+(attempt+1)+" из 3…");
                Thread.sleep(1500L*attempt);
            }
        }
        throw last;
    }
    private static boolean hasCurrentSchema(Context c){
        if(!available(c))return false;
        try(SQLiteDatabase db=open(c);Cursor schema=db.rawQuery("PRAGMA table_info(documents)",null)){
            Set<String> columns=new HashSet<>();
            while(schema.moveToNext())columns.add(schema.getString(1));
            return columns.contains("blank_pages")&&columns.contains("unreadable_pages");
        }catch(Exception e){return false;}
    }
    private static boolean refreshOnce(Context c,boolean force,Progress progress) throws Exception {
        android.content.SharedPreferences p=c.getSharedPreferences("fulltext",0);
        boolean currentSchema=hasCurrentSchema(c);
        if(!force && currentSchema && System.currentTimeMillis()-p.getLong("checked",0)<12*3600*1000L) return false;
        String query=remoteQuery();
        progress(progress,"Проверка актуальности индекса…");
        JSONObject meta=remoteMetadata();
        String hash=meta.optString("sha256","");
        long size=meta.optLong("size",-1);
        if(!"file".equals(meta.optString("type"))||!hash.matches("[0-9a-fA-F]{64}")||size<=0||size>MAX_COMPRESSED) throw new IOException("Некорректный индекс");
        if(currentSchema&&hash.equalsIgnoreCase(p.getString("hash",""))) {
            p.edit().putString("remote_modified",meta.optString("modified","")).putLong("checked",System.currentTimeMillis()).apply();return false;
        }
        long free=c.getFilesDir().getUsableSpace();
        if(free<size*2+32*1024*1024L) throw new IOException("Недостаточно свободного места");
        File tmp=File.createTempFile("kr-index-",".gz",c.getFilesDir());
        File dbtmp=null;
        try {
            String href=indexJson(PdfManager.DISK_API+"/download"+query).getString("href");
            HttpURLConnection conn=PdfManager.connect(href,20000,120000,"application/octet-stream");
            conn.setRequestProperty("Cache-Control","no-cache");
            try {
                int code=conn.getResponseCode();if(code!=200) throw new IOException("Сервер вернул HTTP "+code+" при загрузке.");
                long count=0; int reported=-5; MessageDigest digest=MessageDigest.getInstance("SHA-256");
                try(InputStream in=conn.getInputStream();OutputStream out=new FileOutputStream(tmp)){
                    byte[] buf=new byte[65536];int n;
                    while((n=in.read(buf))!=-1) {count+=n;if(count>size)throw new IOException("Размер индекса не совпадает"); digest.update(buf,0,n);out.write(buf,0,n);
                        int percent=(int)(count*100/size);
                        if(percent>=reported+5){reported=percent;progress(progress,"Загрузка индекса: "+percent+"%");}
                    }
                }
                if(count!=size||!hex(digest.digest()).equalsIgnoreCase(hash)) throw new IOException("Проверка индекса не пройдена");
            } finally {conn.disconnect();}
            progress(progress,"Распаковка и проверка индекса…");
            dbtmp=File.createTempFile("kr-index-",".sqlite",c.getFilesDir());
            try(InputStream in=new GZIPInputStream(new FileInputStream(tmp));OutputStream out=new FileOutputStream(dbtmp)){
                byte[] buf=new byte[65536];int n;long count=0;
                while((n=in.read(buf))!=-1){count+=n;if(count>MAX_DB)throw new IOException("Индекс слишком большой");if((count%(8*1024*1024L))<n&&c.getFilesDir().getUsableSpace()<n+8*1024*1024L)throw new IOException("Недостаточно свободного места для распаковки индекса.");out.write(buf,0,n);}
            }
            try(SQLiteDatabase db=SQLiteDatabase.openDatabase(dbtmp.getPath(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS);
                Cursor check=db.rawQuery("PRAGMA quick_check",null)){
                if(!check.moveToFirst()||!"ok".equals(check.getString(0)))throw new IOException("Поврежденный индекс");
                try(Cursor version=db.rawQuery("PRAGMA user_version",null); Cursor docs=db.rawQuery("SELECT count(*) FROM documents",null)){
                    if(!version.moveToFirst()||version.getInt(0)!=1||!docs.moveToFirst()||docs.getInt(0)<1)throw new IOException("Несовместимый индекс");
                    try(Cursor schema=db.rawQuery("PRAGMA table_info(documents)",null)){
                        Set<String> columns=new HashSet<>();
                        while(schema.moveToNext())columns.add(schema.getString(1));
                        if(!columns.contains("blank_pages")||!columns.contains("unreadable_pages"))throw new IOException("Индекс предыдущего формата; актуальный файл пока недоступен.");
                    }
                }
            }
            Files.move(dbtmp.toPath(),file(c).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            p.edit().putString("hash",hash).putString("remote_modified",meta.optString("modified","")).putLong("checked",System.currentTimeMillis()).putLong("installed_at",System.currentTimeMillis()).commit();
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
