package ru.krmonitor.app;

import android.app.Activity;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.concurrent.*;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

public final class RevisionCompareActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private String oldId,newId,title,baseId;
    private File oldFile,newFile;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    static void open(Activity a,Recommendation r,DbHelper.ChangeEvent event){
        a.startActivity(new Intent(a,RevisionCompareActivity.class)
            .putExtra("base",r.baseId).putExtra("old",event.oldId).putExtra("new",r.id)
            .putExtra("title",r.title).putExtra("filename",r.filename));
    }
    private TextView label(String t,int size,int color){
        TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);
        v.setPadding(0,dp(5),0,dp(5));return v;
    }
    private void line(String t,int size,int color){content.addView(label(t,size,color));}
    private Button button(String text,Runnable action){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setOnClickListener(v->action.run());return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.rgb(38,72,115));
        Intent i=getIntent();baseId=i.getStringExtra("base");oldId=i.getStringExtra("old");
        newId=i.getStringExtra("new");title=i.getStringExtra("title");String filename=i.getStringExtra("filename");
        if(oldId==null||newId==null||baseId==null||!oldId.matches("[0-9]+_[0-9]+")||
           !newId.matches("[0-9]+_[0-9]+")||!oldId.startsWith(baseId+"_")||
           !newId.startsWith(baseId+"_")||oldId.equals(newId)||!("KR"+newId+".pdf").equals(filename)){
            finish();return;
        }
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(245,247,251));root.setPadding(dp(14),dp(8),dp(14),dp(8));
        if(Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(dp(14)+bars.left,dp(8)+bars.top,dp(14)+bars.right,dp(8)+bars.bottom);return insets;
        });
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        Button back=button("‹",this::finish);back.setContentDescription("Назад");
        header.addView(back,new LinearLayout.LayoutParams(dp(54),dp(48)));
        TextView head=label("Сравнение редакций",21,Color.rgb(24,62,112));
        header.addView(head,new LinearLayout.LayoutParams(0,-2,1));root.addView(header);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);scroll.addView(content);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        line(title,17,Color.BLACK);line(oldId+" → "+newId,14,Color.DKGRAY);
        line("Получаем PDF и сравниваем текст…",15,Color.DKGRAY);
        PDFBoxResourceLoader.init(getApplicationContext());
        worker.submit(()->{
            try {
                oldFile=PdfManager.getArchivedRevision(getApplicationContext(),oldId,title);
                if(oldFile==null){error("Предыдущая редакция недоступна на устройстве и в резерве. Без неё сравнение невозможно.");return;}
                Recommendation newer=new Recommendation(baseId,newId,title,filename);
                if(!PdfManager.download(getApplicationContext(),newer)){error("Не удалось получить новую редакцию PDF.");return;}
                newFile=PdfManager.file(getApplicationContext(),newer);
                RevisionPdfReader.Text a=RevisionPdfReader.read(oldFile),b=RevisionPdfReader.read(newFile);
                if(a.tokens.isEmpty()||b.tokens.isEmpty()){error("В одной из редакций нет извлекаемого текста. Сравнение невозможно.");return;}
                RevisionDiff.Result result=RevisionDiff.compare(a.tokens,b.tokens,a.sections,b.sections);
                runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())showResult(a,b,result);});
            }catch(Exception ex){error("Не удалось сравнить текст PDF. Документы могут быть повреждены, защищены или слишком велики.");}
        });
    }
    private void error(String message){runOnUiThread(()->{
        if(isFinishing()||isDestroyed())return;content.removeAllViews();
        line(title,17,Color.BLACK);line(message,16,Color.DKGRAY);
        if(oldFile!=null&&PdfManager.isPdf(oldFile))content.addView(button("Открыть прежний PDF",()->source(true,0)));
        if(newFile!=null&&PdfManager.isPdf(newFile))content.addView(button("Открыть новый PDF",()->source(false,0)));
    });}
    private void source(boolean old,int page){
        File file=old?oldFile:newFile;if(file==null||!PdfManager.isPdf(file))return;
        boolean archive=file.getParentFile().equals(PdfManager.archiveDir(this));
        startActivity(new Intent(this,PdfViewerActivity.class)
            .putExtra("base_id",baseId).putExtra("rec_id",old?oldId:newId)
            .putExtra("title",title).putExtra("filename",file.getName())
            .putExtra("initial_page",page).putExtra("archive_pdf",archive)
            .putExtra("historical_pdf",old));
    }
    private void showResult(RevisionPdfReader.Text a,RevisionPdfReader.Text b,RevisionDiff.Result r){
        content.removeAllViews();line(title,17,Color.BLACK);line(oldId+" → "+newId,14,Color.DKGRAY);
        line("Что изменилось",19,Color.rgb(24,62,112));
        TextView overview=label(RevisionOverview.build(r.overview),15,Color.BLACK);
        overview.setTextIsSelectable(true);
        content.addView(overview);
        line("Текстовая выжимка. Таблицы, схемы, сканы и форматирование могут не учитываться.",13,Color.DKGRAY);
        if(a.empty+b.empty>0)line("Страниц без извлечённого текста: прежняя "+a.empty+" из "+a.pages+", новая "+b.empty+" из "+b.pages+".",13,Color.rgb(139,76,15));
        content.addView(button("Открыть прежний PDF",()->source(true,0)));
        content.addView(button("Открыть новый PDF",()->source(false,0)));
        if(r.total==0)return;
        Button toggle=button("Подробные изменения ("+r.total+")",()->{});
        content.addView(toggle);
        LinearLayout details=new LinearLayout(this);details.setOrientation(LinearLayout.VERTICAL);
        details.setVisibility(View.GONE);content.addView(details);
        toggle.setOnClickListener(v->{
            boolean expanded=details.getVisibility()==View.VISIBLE;
            details.setVisibility(expanded?View.GONE:View.VISIBLE);
            toggle.setText(expanded?"Подробные изменения ("+r.total+")":"Скрыть подробные изменения");
        });
        details.addView(label("Участков с различиями: "+r.total,16,Color.rgb(24,62,112)));
        details.addView(label("⟦Выделено изменённое⟧. Сопоставление текста не является медицинской интерпретацией.",13,Color.DKGRAY));
        if(r.total>r.changes.size())details.addView(label("Показаны первые "+r.changes.size()+" участков. Остальные смотрите в PDF.",14,Color.DKGRAY));
        int no=0;
        for(RevisionDiff.Change c:r.changes){
            LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundColor(Color.WHITE);card.setPadding(dp(12),dp(8),dp(12),dp(8));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(10);details.addView(card,lp);
            card.addView(label("Изменение "+(++no),15,Color.rgb(24,62,112)));
            side(card,true,c.before,c.oldPage,c.oldEnd,c.oldTruncated);
            side(card,false,c.after,c.newPage,c.newEnd,c.newTruncated);
        }
    }
    private void side(LinearLayout card,boolean old,String text,int start,int end,boolean cut){
        String heading=old?"Было":"Стало";
        if(start>=0)heading+=" · стр. "+(start+1)+(end>start?"–"+(end+1):"");
        card.addView(label(heading,15,old?Color.rgb(155,57,51):Color.rgb(26,118,69)));
        card.addView(label(text,15,Color.BLACK));
        if(cut)card.addView(label("Фрагмент сокращён — полный текст в PDF.",12,Color.DKGRAY));
        if(start>=0)card.addView(button((old?"Прежняя":"Новая")+" редакция · стр. "+(start+1),()->source(old,start)));
    }
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
