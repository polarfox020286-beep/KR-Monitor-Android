package ru.krmonitor.app;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;
import java.io.File;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

final class ShareRecommendation {
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static final String STORE="https://www.rustore.ru/catalog/app/ru.krmonitor.app";
    static String official(Recommendation r) {
        return "https://apicr.minzdrav.gov.ru/API.ashx?op=GetClinrecPdf&id="+Uri.encode(r.id);
    }
    static void show(Activity a, Recommendation r) {
        if(r==null || !r.id.matches("[0-9]+_[0-9]+")) return;
        new AlertDialog.Builder(a).setTitle("Поделиться клинической рекомендацией")
            .setItems(new String[]{"Отправить PDF","Официальная ссылка","Ссылка на приложение в RuStore"},
                (d,i)->{
                    if(i==0) sendPdf(a,r);
                    else send(a,new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT,i==1?r.title+"\n"+official(r)+"\n\nКР Навигатор: "+STORE:STORE));
                }).show();
    }
    private static void sendPdf(Activity a,Recommendation r) {
        if(PdfManager.isPdf(PdfManager.file(a,r))) { attach(a,r); return; }
        ProgressDialog p=new ProgressDialog(a);
        p.setMessage("Подготовка PDF…"); p.setCancelable(false); p.show();
        worker.execute(()->{
            boolean ok=PdfManager.download(a.getApplicationContext(),r);
            a.runOnUiThread(()->{
                if(a.isFinishing()||a.isDestroyed()) return;
                p.dismiss();
                if(ok) attach(a,r);
                else Toast.makeText(a,"Не удалось скачать PDF",Toast.LENGTH_LONG).show();
            });
        });
    }
    private static void attach(Activity a,Recommendation r) {
        File f=PdfManager.file(a,r);
        Uri uri=Uri.parse("content://ru.krmonitor.app.pdf/pdf/"+Uri.encode(f.getName()));
        Intent i=new Intent(Intent.ACTION_SEND).setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM,uri).putExtra(Intent.EXTRA_SUBJECT,r.title)
            .putExtra(Intent.EXTRA_TEXT,r.title+"\n"+official(r)+"\n\nКР Навигатор: "+STORE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri(r.title,uri));
        send(a,i);
    }
    private static void send(Activity a,Intent i) {
        try {a.startActivity(Intent.createChooser(i,"Поделиться"));}
        catch(ActivityNotFoundException e) {Toast.makeText(a,"Нет приложения для отправки",Toast.LENGTH_SHORT).show();}
    }
}
