package ru.krmonitor.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class YandexPdfFallbackTest {
    private static Recommendation rec(String id) {
        return new Recommendation(id.split("_")[0],id,"Backup integration test",
                "KR-backup-test-"+UUID.randomUUID()+".pdf");
    }

    private void checkDownloadAndRender(String id, int expectedPages, boolean failPrimary) throws Exception {
        Context c=ApplicationProvider.getApplicationContext();
        Recommendation r=rec(id);
        try {
            assertFalse(PdfManager.file(c,r).exists());
            boolean ok=failPrimary
                    ?PdfManager.downloadFromSources(c,r,"https://127.0.0.1:1/unavailable.pdf")
                    :PdfManager.downloadFromSources(c,r,false);
            assertTrue("Public backup download failed for "+id,ok);
            File file=PdfManager.file(c,r);
            assertTrue(PdfManager.isPdf(file));
            assertTrue(file.length()>1024);
            try(PdfRenderer renderer=new PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY))) {
                int pages=renderer.getPageCount();
                assertTrue(pages>0);
                if(expectedPages>0) assertEquals(expectedPages,pages);
                for(int index:new int[]{0,pages-1}) {
                    try(PdfRenderer.Page page=renderer.openPage(index)) {
                        Bitmap bitmap=Bitmap.createBitmap(320,480,Bitmap.Config.ARGB_8888);
                        try { page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); }
                        finally { bitmap.recycle(); }
                    }
                }
            }
            long length=file.length();
            long modified=file.lastModified();
            assertTrue("Cached file should open even when primary is unavailable",
                    PdfManager.downloadFromSources(c,r,"https://127.0.0.1:1/unavailable.pdf"));
            assertEquals(length,file.length());
            assertEquals(modified,file.lastModified());
        } finally {
            PdfManager.delete(c,r);
        }
    }

    @Test public void downloadsExactVersionWithOfficialSourceDisabled() throws Exception {
        checkDownloadAndRender("780_1",0,false);
    }

    @Test public void primaryConnectionFailureFallsBackAutomatically() throws Exception {
        checkDownloadAndRender("780_1",0,true);
    }

    @Test public void protectedStemiPdfOpensInAndroidRenderer() throws Exception {
        checkDownloadAndRender("157_5",216,true);
    }

    @Test public void protectedNsteAcsPdfOpensInAndroidRenderer() throws Exception {
        checkDownloadAndRender("154_4",233,true);
    }

    @Test public void protectedPericarditisPdfOpensInAndroidRenderer() throws Exception {
        checkDownloadAndRender("746_2",148,true);
    }

    @Test public void missingVersionDoesNotLeaveInvalidPdf() {
        Context c=ApplicationProvider.getApplicationContext();
        Recommendation r=rec("999999999_999999999");
        try {
            assertFalse(PdfManager.downloadFromSources(c,r,"https://127.0.0.1:1/unavailable.pdf"));
            assertFalse(PdfManager.file(c,r).exists());
        } finally {
            PdfManager.delete(c,r);
        }
    }
}
