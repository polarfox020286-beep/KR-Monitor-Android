package ru.krmonitor.app;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class YandexPdfFallbackTest {
    @Test public void downloadsExactVersionWithOfficialSourceDisabled() {
        Context c=ApplicationProvider.getApplicationContext();
        Recommendation r=new Recommendation("780","780_1","Backup integration test",
                "KR-backup-test-"+UUID.randomUUID()+".pdf");
        try {
            assertFalse(PdfManager.file(c,r).exists());
            assertTrue("Public backup download failed",PdfManager.downloadFromSources(c,r,false));
            assertTrue(PdfManager.isPdf(PdfManager.file(c,r)));
            assertTrue(PdfManager.sizeBytes(c,r)>1024);
        } finally {
            PdfManager.delete(c,r);
        }
    }

    @Test public void missingVersionDoesNotLeaveInvalidPdf() {
        Context c=ApplicationProvider.getApplicationContext();
        Recommendation r=new Recommendation("999999999","999999999_999999999","Missing backup test",
                "KR-backup-test-"+UUID.randomUUID()+".pdf");
        try {
            assertFalse(PdfManager.downloadFromSources(c,r,false));
            assertFalse(PdfManager.file(c,r).exists());
        } finally {
            PdfManager.delete(c,r);
        }
    }
}
