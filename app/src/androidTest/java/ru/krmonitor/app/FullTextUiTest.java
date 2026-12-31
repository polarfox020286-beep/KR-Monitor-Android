package ru.krmonitor.app;
import static org.junit.Assert.*;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class FullTextUiTest {
    @Test public void coverageDialogShowsOnlyEssentialInformation(){
        FullTextActivity.Coverage coverage=new FullTextActivity.Coverage(795,795,27,23,33,true,java.util.Collections.emptyList());
        String text=coverage.details();
        assertEquals("Поиск: 795 из 795 КР",coverage.summary());
        assertTrue(text.contains("795 из 795"));
        assertTrue(text.contains("с интернетом и без него"));
        assertTrue(text.contains("по текстам всех КР"));
        assertTrue(text.contains("отдельных страницах"));
        assertFalse(text.contains("23"));
        assertFalse(text.contains("33"));
        assertFalse(text.contains("27"));
        FullTextActivity.Coverage missing=new FullTextActivity.Coverage(795,796,0,0,0,true,java.util.Collections.singletonList("Тестовая КР"));
        assertTrue(missing.details().contains("Некоторые КР пока недоступны"));
        assertFalse(missing.details().contains("Тестовая КР"));
    }
    @Test public void downloadExplanationShowsSizeAndOfflinePurpose(){
        String explanation=FullTextActivity.downloadExplanation(false,"125,8 МБ");
        assertTrue(explanation.contains("125,8 МБ"));
        assertTrue(explanation.contains("по текстам всех клинических рекомендаций"));
        assertTrue(explanation.contains("с интернетом и без него"));
        assertTrue(explanation.contains("необходимо скачать поисковый индекс"));
        assertTrue(explanation.contains("PDF"));
        assertTrue(explanation.contains("Wi-Fi"));
    }
    @Test public void knownReplacementReconcilesWithoutLosingFavoritesOrHistory(){
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        DbHelper db=new DbHelper(ctx);
        SQLiteDatabase sql=db.getWritableDatabase();
        sql.beginTransaction();
        try{
            db.upsert(new Recommendation("764","764_1","Полипы эндометрия","KR764_1.pdf","N84.0"),"");
            db.upsert(new Recommendation("1091","1091_1","Полипы эндометрия","KR1091_1.pdf","N84.0, N84.8"),"");
            db.setFavorite("764",true); db.markViewed("764");
            assertTrue(db.reconcileEndometrialPolyps());
            assertNull(db.getByBase("764"));
            assertNotNull(db.getById("1091_1"));
            assertTrue(db.isFavorite("1091"));
            assertTrue(db.history(200).stream().anyMatch(r->r.id.equals("1091_1")));
            assertFalse(db.reconcileEndometrialPolyps());
        }finally{sql.endTransaction();db.close();}
    }
    @Test public void searchGroupsPagesAndRestoresAfterRotation() throws Exception {
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        SeedImporter.ensureSeeded(ctx);
        DbHelper db=new DbHelper(ctx);List<Recommendation> all=db.all();db.close();assertTrue(all.size()>=2);
        // This fixture is written only on an isolated instrumentation emulator.
        File index=new File(ctx.getFilesDir(),"kr-text-v1.sqlite");
        assertFalse("Do not overwrite a real index",index.exists());
        try {
            try(SQLiteDatabase f=SQLiteDatabase.openOrCreateDatabase(index,null)){
                f.execSQL("PRAGMA user_version=1");
                f.execSQL("CREATE TABLE documents(id TEXT PRIMARY KEY,hash TEXT,page_count INTEGER,text_pages INTEGER,blank_pages INTEGER,unreadable_pages INTEGER)");
                f.execSQL("CREATE VIRTUAL TABLE pages USING fts4(doc_id,page,body,terms,notindexed=doc_id,notindexed=page,notindexed=body,tokenize=unicode61)");
                for(int i=0;i<2;i++){
                    String id=all.get(i).id;
                    f.execSQL("INSERT INTO documents VALUES(?,?,?,?,?,?)",new Object[]{id,"demo",2,i==0?2:1,i==0?0:1,0});
                    for(int p=0;p<(i==0?2:1);p++){
                        String body="Уровень лактата повышен. "+(i==0?"Тромбоэмболия легочной артерии.":"ТЭЛА.");
                        f.execSQL("INSERT INTO pages VALUES(?,?,?,?)",new Object[]{id,p,body,String.join(" ",RussianSearch.terms(body))});
                    }
                }
                try(android.database.Cursor c=f.rawQuery("SELECT count(*) FROM pages WHERE pages MATCH ?",new String[]{RussianSearch.match("тромбоэмболия легочной артерии")})){
                    assertTrue(c.moveToFirst());
                    assertEquals("Multi-word FTS query",2,c.getInt(0));
                }
            }
            ctx.getSharedPreferences("fulltext",0).edit().putLong("checked",System.currentTimeMillis()).commit();
            UiDevice device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
            Intent intent=new Intent(ctx,FullTextActivity.class).putExtra("query","лактат");
            try(ActivityScenario<FullTextActivity> sc=ActivityScenario.launch(intent)){
                assertNotNull(device.wait(Until.findObject(By.text("Найдено: 2 КР · 3 стр.")),15000));
                sc.onActivity(a->assertEquals(2,findList(a.getWindow().getDecorView()).getAdapter().getCount()));
                sc.recreate();
                assertNotNull(device.wait(Until.findObject(By.text("Найдено: 2 КР · 3 стр.")),15000));
                sc.onActivity(a->{android.widget.ListView l=findList(a.getWindow().getDecorView());assertNotNull(l);l.performItemClick(l.getChildAt(0),0,0);});
                assertNotNull(device.wait(Until.findObject(By.textContains("Страница 1")),15000));
            }
            Intent alias=new Intent(ctx,FullTextActivity.class).putExtra("query","ТЭЛА");
            try(ActivityScenario<FullTextActivity> sc=ActivityScenario.launch(alias)){
                if(device.wait(Until.findObject(By.textContains("Найдено: 2 КР · 3 стр.")),15000)==null)sc.onActivity(a->fail("Alias result screen: "+visibleText(a.getWindow().getDecorView())));
                assertNotNull(device.wait(Until.findObject(By.textContains("Учтены сокращения и синонимы")),15000));
                sc.onActivity(a->{
                    android.widget.ListView l=findList(a.getWindow().getDecorView());
                    assertEquals(2,l.getAdapter().getCount());
                    FullTextActivity.Group direct=(FullTextActivity.Group)l.getAdapter().getItem(0);
                    assertEquals(all.get(1).id,direct.rec.id);
                    assertEquals(1,direct.directPages);
                    FullTextActivity.Group expanded=(FullTextActivity.Group)l.getAdapter().getItem(1);
                    assertEquals(2,expanded.pages);
                    assertTrue(expanded.preview.excerpt.contains("Тромбоэмболия"));
                });
            }
            Intent typo=new Intent(ctx,FullTextActivity.class).putExtra("query","пневмания");
            try(ActivityScenario<FullTextActivity> sc=ActivityScenario.launch(typo)){
                assertNotNull(device.wait(Until.findObject(By.textContains("Искать «пневмония»?")),15000));
            }
        }finally{
            index.delete();
            ctx.getSharedPreferences("fulltext",0).edit().remove("checked").apply();
        }
    }
    private static String visibleText(android.view.View v){
        if(v instanceof android.widget.TextView)return ((android.widget.TextView)v).getText().toString()+" | ";
        StringBuilder out=new StringBuilder();
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++)out.append(visibleText(g.getChildAt(i)));}return out.toString();
    }
    private static android.widget.ListView findList(android.view.View v){
        if(v instanceof android.widget.ListView)return (android.widget.ListView)v;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++){android.widget.ListView found=findList(g.getChildAt(i));if(found!=null)return found;}}
        return null;
    }
}
