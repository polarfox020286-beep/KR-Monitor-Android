package ru.krmonitor.app;
import static org.junit.Assert.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.*;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import java.io.*;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class RevisionCompareUiTest {
    private static void write(File file,String value)throws Exception{
        try(PDDocument doc=new PDDocument()){
            for(int p=0;p<3;p++){
                PDPage page=new PDPage();doc.addPage(page);
                try(PDPageContentStream stream=new PDPageContentStream(doc,page)){
                    stream.beginText();stream.setFont(PDType1Font.HELVETICA,12);
                    stream.newLineAtOffset(40,700);
                    stream.showText("Synthetic test page "+p+" unchanged reference text");
                    if(p==1){stream.newLineAtOffset(0,-20);stream.showText("Example dose "+value+" units");}
                    stream.endText();
                }
            }
            doc.save(file);
        }
        assertTrue(PdfManager.isPdf(file));
    }
    private static TextView findText(View v,String value){
        if(v instanceof TextView && ((TextView)v).getText().toString().contains(value))return (TextView)v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){
            TextView found=findText(g.getChildAt(i),value);if(found!=null)return found;
        }}
        return null;
    }
    @Test public void actualTwoPdfsAndComparisonScreen()throws Exception{
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        PDFBoxResourceLoader.init(ctx);
        String base="987654321",old=base+"_1",next=base+"_2";
        File a=new File(PdfManager.archiveDir(ctx),"KR"+old+".pdf");
        File b=new File(PdfManager.pdfDir(ctx),"KR"+next+".pdf");
        assertFalse(a.exists());assertFalse(b.exists());
        try{
            write(a,"5");write(b,"10");
            assertEquals(a,PdfManager.archivedRevision(ctx,old));
            RevisionPdfReader.Text first=RevisionPdfReader.read(a),second=RevisionPdfReader.read(b);
            RevisionDiff.Result result=RevisionDiff.compare(first.tokens,second.tokens);
            assertEquals(1,result.total);
            assertTrue(result.changes.get(0).before.contains("⟦5⟧"));
            assertTrue(result.changes.get(0).after.contains("⟦10⟧"));
            assertEquals(1,result.changes.get(0).oldPage);
            assertEquals(1,result.changes.get(0).newPage);
            Intent intent=new Intent(ctx,RevisionCompareActivity.class)
                .putExtra("base",base).putExtra("old",old).putExtra("new",next)
                .putExtra("title","Тест редакций").putExtra("filename",b.getName());
            UiDevice device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
            try(ActivityScenario<RevisionCompareActivity> scenario=ActivityScenario.launch(intent)){
                assertNotNull(device.wait(Until.findObject(By.text("Что изменилось")),20000));
                scenario.onActivity(activity->{
                    View root=activity.getWindow().getDecorView();
                    TextView summary=findText(root,"В новой редакции обнаружены");
                    assertNotNull(summary);
                    assertTrue(summary.getText().toString().contains("5 units"));
                    assertTrue(summary.getText().toString().contains("10 units"));
                    TextView detailed=findText(root,"Участков с различиями: 1");
                    assertNotNull(detailed);assertFalse(detailed.isShown());
                    TextView toggle=findText(root,"Подробные изменения (1)");
                    assertNotNull(toggle);toggle.performClick();
                    assertTrue(detailed.isShown());
                });
            }
        }finally{a.delete();b.delete();}
    }
}
