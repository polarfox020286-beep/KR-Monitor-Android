package ru.krmonitor.app;

import android.content.*;
import android.net.Uri;
import android.os.Environment;
import android.widget.Toast;
import java.io.*;
import java.net.*;

public final class PdfManager {
    private PdfManager() {}
    public static File pdfDir(Context c) {
        File root=c.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if(root==null) root=c.getFilesDir();
        File d=new File(root,"KR_Monitor/PDF"); d.mkdirs(); return d;
    }
    public static File archiveDir(Context c) {
        File root=c.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if(root==null) root=c.getFilesDir();
        File d=new File(root,"KR_Monitor/Archive"); d.mkdirs(); return d;
    }
    public static File file(Context c,Recommendation r) { return new File(pdfDir(c),r.filename); }
    public static long sizeBytes(Context c,Recommendation r) {
        File f=file(c,r);
        return isPdf(f)?f.length():0L;
    }
    public static boolean delete(Context c,Recommendation r) {
        File f=file(c,r);
        File part=new File(f.getAbsolutePath()+".part");
        if(part.exists()) part.delete();
        return !f.exists() || f.delete();
    }
    public static boolean isPdf(File f) {
        if(!f.isFile()||f.length()<1024) return false;
        try(FileInputStream in=new FileInputStream(f)) { byte[] b=new byte[5]; return in.read(b)==5 && new String(b,"US-ASCII").equals("%PDF-"); }
        catch(Exception e) { return false; }
    }
    static final String BACKUP_FOLDER="https://disk.yandex.ru/d/JKY2MNQV9lE33Q";
    static final String DISK_API="https://cloud-api.yandex.net/v1/disk/public/resources";
    private static final long MAX_PDF=100L*1024*1024;

    static HttpURLConnection connect(String address,int connectTimeout,int readTimeout,String accept) throws IOException {
        URL url=new URL(address);
        if(!"https".equalsIgnoreCase(url.getProtocol())) throw new IOException("HTTPS required");
        HttpURLConnection conn=(HttpURLConnection)url.openConnection();
        conn.setConnectTimeout(connectTimeout);
        conn.setReadTimeout(readTimeout);
        conn.setInstanceFollowRedirects(true);
        conn.setUseCaches(false);
        conn.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android) KR-Monitor");
        conn.setRequestProperty("Accept",accept);
        return conn;
    }

    private static String backupQuery(String id) {
        return "?public_key="+Uri.encode(BACKUP_FOLDER)+"&path="+Uri.encode("/pdf/"+id+".pdf");
    }

    static org.json.JSONObject getJson(String address) throws Exception {
        HttpURLConnection conn=connect(address,5000,10000,"application/json");
        try {
            if(conn.getResponseCode()!=200) throw new IOException("Backup HTTP "+conn.getResponseCode());
            try(InputStream in=conn.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                byte[] b=new byte[4096]; int n;
                while((n=in.read(b))!=-1) {
                    if(out.size()+n>1024*1024) throw new IOException("Response too large");
                    out.write(b,0,n);
                }
                return new org.json.JSONObject(out.toString("UTF-8"));
            }
        } finally { conn.disconnect(); }
    }

    private static boolean completePdf(File f) throws IOException {
        if(!isPdf(f)) return false;
        try(RandomAccessFile in=new RandomAccessFile(f,"r")) {
            int length=(int)Math.min(4096,in.length());
            byte[] tail=new byte[length];
            in.seek(in.length()-length);
            in.readFully(tail);
            return new String(tail,java.nio.charset.StandardCharsets.US_ASCII).contains("%%EOF");
        }
    }

    private static boolean transfer(String address,File tmp,int connectTimeout,int readTimeout,
                                    long expectedSize,String expectedHash,String algorithm) throws Exception {
        HttpURLConnection conn=connect(address,connectTimeout,readTimeout,"application/pdf,*/*");
        try {
            if(conn.getResponseCode()!=200) return false;
            long declared=conn.getContentLengthLong();
            if(declared>MAX_PDF || (expectedSize>0 && declared>=0 && declared!=expectedSize)) return false;
            java.security.MessageDigest digest=expectedHash==null?null:java.security.MessageDigest.getInstance(algorithm);
            long count=0;
            try(InputStream in=conn.getInputStream(); FileOutputStream out=new FileOutputStream(tmp)) {
                byte[] b=new byte[65536]; int n;
                while((n=in.read(b))!=-1) {
                    count+=n;
                    if(count>MAX_PDF || (expectedSize>0 && count>expectedSize)) return false;
                    out.write(b,0,n);
                    if(digest!=null) digest.update(b,0,n);
                }
            }
            if((declared>=0 && count!=declared) || (expectedSize>0 && count!=expectedSize)) return false;
            if(digest!=null) {
                StringBuilder hex=new StringBuilder();
                for(byte b:digest.digest()) hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                if(!hex.toString().equalsIgnoreCase(expectedHash)) return false;
            }
            return completePdf(tmp);
        } finally { conn.disconnect(); }
    }

    public static boolean download(Context c,Recommendation r) {
        return downloadFromSources(c,r,true);
    }

    static boolean downloadFromSources(Context c,Recommendation r,boolean tryOfficial) {
        String official=tryOfficial?"https://apicr.minzdrav.gov.ru/API.ashx?op=GetClinrecPdf&id="+Uri.encode(r.id):null;
        return downloadFromSources(c,r,official);
    }

    // Package-private seam for exercising the actual failed-primary path in tests.
    static boolean downloadFromSources(Context c,Recommendation r,String official) {
        return downloadTo(r,official,file(c,r));
    }

    private static boolean downloadTo(Recommendation r,String official,File dest) {
        if(isPdf(dest)) return true;
        if(!r.id.matches("[0-9]+_[0-9]+")) return false;
        File tmp=null;
        try {
            tmp=File.createTempFile("kr-download-",".part",dest.getParentFile());
            boolean ok=false;
            if(official!=null) try {
                ok=transfer(official,tmp,5000,15000,-1,null,null);
            } catch(Exception ignored) {}
            if(!ok) {
                String query=backupQuery(r.id);
                org.json.JSONObject meta=getJson(DISK_API+query+"&fields="+Uri.encode("type,size,sha256,md5"));
                long size=meta.optLong("size",-1);
                String hash=meta.optString("sha256","");
                String algorithm="SHA-256";
                if(!hash.matches("[0-9a-fA-F]{64}")) {
                    hash=meta.optString("md5","");
                    algorithm="MD5";
                    if(!hash.matches("[0-9a-fA-F]{32}")) return false;
                }
                if(!"file".equals(meta.optString("type")) || size<1024 || size>MAX_PDF) return false;
                String href=getJson(DISK_API+"/download"+query).getString("href");
                ok=transfer(href,tmp,7000,30000,size,hash,algorithm);
            }
            if(!ok) return false;
            if(isPdf(dest)) return true;
            java.nio.file.Files.move(tmp.toPath(),dest.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return isPdf(dest);
        } catch(Exception e) {
            return false;
        } finally {
            if(tmp!=null && tmp.exists()) tmp.delete();
        }
    }
    static File archivedRevision(Context c,String id) {
        if(id==null||!id.matches("[0-9]+_[0-9]+"))return null;
        File exact=new File(archiveDir(c),"KR"+id+".pdf");
        if(isPdf(exact))return exact;
        File[] files=archiveDir(c).listFiles();
        if(files!=null)for(File f:files)if(f.getName().matches("KR"+id+"_[0-9]+\\.pdf")&&isPdf(f))return f;
        File local=new File(pdfDir(c),"KR"+id+".pdf");
        return isPdf(local)?local:null;
    }

    static File getArchivedRevision(Context c,String id,String title) {
        File local=archivedRevision(c,id);
        if(local!=null)return local;
        if(id==null||!id.matches("[0-9]+_[0-9]+"))return null;
        Recommendation old=new Recommendation(id.substring(0,id.indexOf('_')),id,title,"KR"+id+".pdf");
        File dest=new File(archiveDir(c),old.filename);
        // Historical revision: use the version-specific verified backup, never substitute latest PDF.
        return downloadTo(old,null,dest)?dest:null;
    }

    public static void open(Context c,Recommendation r) { open(c,r,-1); }
    public static void open(Context c,Recommendation r,int page) {
        File f=file(c,r);
        if(!isPdf(f)) {
            Toast.makeText(c,"PDF ещё не скачан",Toast.LENGTH_SHORT).show();
            return;
        }

        Intent i=new Intent(c,PdfViewerActivity.class)
                .putExtra("base_id",r.baseId)
                .putExtra("rec_id",r.id)
                .putExtra("title",r.title)
                .putExtra("filename",r.filename)
                .putExtra("initial_page",page);
        if(!(c instanceof android.app.Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            c.startActivity(i);
            DbHelper historyDb=new DbHelper(c.getApplicationContext());
            historyDb.markViewed(r.baseId);
            historyDb.close();
        } catch(Exception e) {
            Toast.makeText(c,"Не удалось открыть встроенный просмотрщик PDF",Toast.LENGTH_LONG).show();
        }
    }

    public static void openExternal(Context c,Recommendation r) {
        File f=file(c,r);
        if(!isPdf(f)) {
            Toast.makeText(c,"PDF ещё не скачан",Toast.LENGTH_SHORT).show();
            return;
        }

        Uri uri=Uri.parse("content://ru.krmonitor.app.pdf/pdf/"+Uri.encode(f.getName()));
        Intent i=new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri,"application/pdf")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if(!(c instanceof android.app.Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            c.startActivity(Intent.createChooser(i,"Открыть PDF с помощью"));
        } catch(Exception e) {
            Toast.makeText(c,"На устройстве нет внешнего приложения для просмотра PDF",Toast.LENGTH_LONG).show();
        }
    }
}
