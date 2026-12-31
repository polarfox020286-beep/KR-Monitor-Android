package ru.krmonitor.app;

import static org.junit.Assert.*;
import android.content.Context;
import android.content.Intent;
import android.util.Base64;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class PdfOutlineUiTest {
    private static File fixture(Context ctx)throws IOException{
        File file=new File(PdfManager.pdfDir(ctx),"outline-fixture-test.pdf");
        assertFalse("Do not overwrite user files",file.exists());
        Context instrumentation=InstrumentationRegistry.getInstrumentation().getContext();
        try(InputStream in=instrumentation.getAssets().open("section_fixture.pdf.b64");
            android.util.Base64InputStream b64=new android.util.Base64InputStream(in,Base64.DEFAULT);
            FileOutputStream out=new FileOutputStream(file)){
            byte[] buf=new byte[4096];int n;while((n=b64.read(buf))!=-1)out.write(buf,0,n);
        }
        assertTrue(PdfManager.isPdf(file));
        return file;
    }
    @Test public void actualPdfHeadingsAndEmbeddedBookmarks() throws Exception{
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        PDFBoxResourceLoader.init(ctx);
        File file=fixture(ctx);
        File bookmarked=new File(PdfManager.pdfDir(ctx),"outline-bookmarked-test.pdf");
        assertFalse(bookmarked.exists());
        try{
            PdfOutlineReader.Result plain=PdfOutlineReader.read(file,null);
            assertFalse(plain.embedded);
            assertEquals(4,plain.sections.size());
            assertEquals("Диагностика",plain.sections.get(1).title);
            assertEquals(2,plain.sections.get(1).page);
            assertEquals("Лечение",plain.sections.get(2).title);
            assertEquals(3,plain.sections.get(2).page);
            try(PDDocument doc=PDDocument.load(file)){
                PDDocumentOutline outline=new PDDocumentOutline();
                doc.getDocumentCatalog().setDocumentOutline(outline);
                PDOutlineItem first=new PDOutlineItem();first.setTitle("Клинический раздел A");first.setDestination(doc.getPage(1));outline.addLast(first);
                PDOutlineItem second=new PDOutlineItem();second.setTitle("Клинический раздел B");second.setDestination(doc.getPage(3));outline.addLast(second);
                outline.openNode();
                doc.save(bookmarked);
            }
            PdfOutlineReader.Result actual=PdfOutlineReader.read(bookmarked,null);
            assertTrue(actual.embedded);
            assertEquals(2,actual.sections.size());
            assertEquals(1,actual.sections.get(0).page);
            assertEquals(3,actual.sections.get(1).page);
        }finally{file.delete();bookmarked.delete();}
    }
    @Test public void readerJumpsToCorrectPdfPage() throws Exception{
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File file=fixture(ctx);
        String id="outline-fixture-test";
        Intent intent=new Intent(ctx,PdfViewerActivity.class)
                .putExtra("base_id",id).putExtra("rec_id",id)
                .putExtra("title","Тест оглавления").putExtra("filename",file.getName())
                .putExtra("initial_page",0);
        UiDevice device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        try(ActivityScenario<PdfViewerActivity> scenario=ActivityScenario.launch(intent)){
            UiObject2 button=device.wait(Until.findObject(By.desc("Оглавление")),15000);
            assertNotNull(button);button.click();
            UiObject2 target=device.wait(Until.findObject(By.text("Лечение")),20000);
            assertNotNull("Reader outline list was not shown",target);target.click();
            assertNotNull("Incorrect page selected",device.wait(Until.findObject(By.text("4 / 5")),15000));
            scenario.recreate();
            assertNotNull("Selected page not restored",device.wait(Until.findObject(By.text("4 / 5")),15000));
        }finally{
            file.delete();
            ctx.getSharedPreferences("pdf_reader",Context.MODE_PRIVATE).edit().remove("page_"+id).commit();
        }
    }
}
