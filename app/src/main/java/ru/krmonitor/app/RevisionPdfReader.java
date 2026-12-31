package ru.krmonitor.app;

import java.io.*;
import java.util.*;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;

final class RevisionPdfReader {
    static final class Text {
        final List<RevisionDiff.Token> tokens=new ArrayList<>();
        int pages,empty;
    }
    static Text read(File file)throws IOException{
        Text out=new Text();
        try(PDDocument doc=PDDocument.load(file)){
            out.pages=doc.getNumberOfPages();
            PDFTextStripper stripper=new PDFTextStripper();
            stripper.setSortByPosition(true);
            for(int p=1;p<=out.pages;p++){
                if(Thread.currentThread().isInterrupted())throw new IOException("Сравнение отменено");
                stripper.setStartPage(p);stripper.setEndPage(p);
                String s=stripper.getText(doc);
                int count=out.tokens.size();
                RevisionDiff.appendPage(out.tokens,s,p-1);
                if(count==out.tokens.size())out.empty++;
            }
        }
        return out;
    }
}
