package ru.krmonitor.app;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import com.tom_roush.pdfbox.text.PDFTextStripper;

import java.io.*;
import java.util.*;
import java.util.function.IntConsumer;

/** Reads the file actually opened in the viewer, not a possibly older catalog index. */
final class PdfOutlineReader {
    static final class Result {
        final List<PdfSectionDetector.Section> sections;
        final boolean embedded;
        Result(List<PdfSectionDetector.Section> sections,boolean embedded){
            this.sections=Collections.unmodifiableList(new ArrayList<>(sections));
            this.embedded=embedded;
        }
    }
    private PdfOutlineReader(){}
    private static void interrupted() throws InterruptedIOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
    }
    static Result read(File file,IntConsumer progress) throws IOException{
        try(PDDocument doc=PDDocument.load(file)){
            interrupted();
            List<PdfSectionDetector.Section> bookmarks=new ArrayList<>();
            PDDocumentOutline outline=doc.getDocumentCatalog().getDocumentOutline();
            if(outline!=null){
                try{
                    collect(doc,outline.getFirstChild(),0,bookmarks,
                            Collections.newSetFromMap(new IdentityHashMap<>()),new HashSet<>(),new int[]{0});
                }catch(InterruptedIOException e){throw e;}
                catch(Exception ignored){/* A broken outline is not a reason to block text detection. */}
            }
            Set<Integer> pages=new HashSet<>();
            for(PdfSectionDetector.Section s:bookmarks)pages.add(s.page);
            if(pages.size()>=2)return new Result(bookmarks,true);

            PdfSectionDetector detector=new PdfSectionDetector();
            StringWriter buffer=new StringWriter();
            PDFTextStripper stripper=new PDFTextStripper(){
                @Override protected void startPage(PDPage page) throws IOException{
                    interrupted();
                    buffer.getBuffer().setLength(0);
                    super.startPage(page);
                }
                @Override protected void endPage(PDPage page) throws IOException {
                    super.endPage(page);
                    interrupted();
                    int index=getCurrentPageNo()-1;
                    if(index>=0&&index<doc.getNumberOfPages())detector.acceptPage(buffer.toString(),index);
                    if(progress!=null)progress.accept(index+1);
                }
            };
            stripper.setSortByPosition(true);
            stripper.writeText(doc,buffer);
            List<PdfSectionDetector.Section> detected=detector.sections();
            if(!detected.isEmpty())return new Result(detected,false);
            return new Result(bookmarks,!bookmarks.isEmpty());
        }
    }
    private static void collect(PDDocument doc,PDOutlineItem item,int level,
                                List<PdfSectionDetector.Section> out,Set<Object> seen,
                                Set<String> unique,int[] visited) throws IOException{
        if(level>8)return;
        while(item!=null&&out.size()<150&&visited[0]<500){
            interrupted();
            if(!seen.add(item.getCOSObject()))return;
            visited[0]++;
            try{
                String title=item.getTitle();
                if(title!=null){
                    title=title.replaceAll("\\s+"," ").trim();
                    if(title.length()>240)title=title.substring(0,237)+"…";
                    PDPage page=item.findDestinationPage(doc);
                    int index=page==null?-1:doc.getPages().indexOf(page);
                    if(index>=0&&index<doc.getNumberOfPages()&&!title.isEmpty()
                            &&!title.equalsIgnoreCase("Оглавление")&&!title.equalsIgnoreCase("Содержание")
                            &&unique.add(index+"|"+title))
                        out.add(new PdfSectionDetector.Section(title,index,level));
                }
            }catch(Exception ignored){/* skip invalid/local-unresolvable destination */}
            collect(doc,item.getFirstChild(),level+1,out,seen,unique,visited);
            item=item.getNextSibling();
        }
    }
}
