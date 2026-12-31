package ru.krmonitor.app;
import java.util.*;

public final class RevisionOverviewTest{
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    static List<RevisionDiff.Token> tokens(String text,int page){
        List<RevisionDiff.Token> a=new ArrayList<>();RevisionDiff.appendPage(a,text,page);return a;
    }
    public static void main(String[] args){
        List<PdfSectionDetector.Section> sections=Arrays.asList(new PdfSectionDetector.Section("Диагностика",1,0),new PdfSectionDetector.Section("Лечение",6,0));
        RevisionDiff.Result r=RevisionDiff.compare(tokens("Тестовая доза составляет 5 условных единиц",8),tokens("Тестовая доза составляет 10 условных единиц",8),sections,sections);
        String s=RevisionOverview.build(r.overview);
        check(s.contains("Лечение"),"section");
        check(s.contains("дозировании"),"topic");
        check(s.contains("5 условных")&&s.contains("10 условных"),"both values");
        check(s.contains("стр. 9"),"source page");
        check(!s.contains("Увеличена доза"),"no invented medical interpretation");
        r=RevisionDiff.compare(tokens("одинаковый текст",1),tokens("одинаковый  текст",2),sections,sections);
        check(RevisionOverview.build(r.overview).contains("различий не найдено"),"identical");
        r=RevisionDiff.compare(tokens("Рекомендуется тестовое действие",4),tokens("Не рекомендуется тестовое действие",4),sections,sections);
        s=RevisionOverview.build(r.overview);
        check(s.contains("Не рекомендуется")&&s.contains("Рекомендуется"),"negation preserved");
        r=RevisionDiff.compare(tokens("текст 12",8),tokens("текст 13",8),sections,sections);
        check(!RevisionOverview.build(r.overview).contains("Например"),"page-number style change not emphasized");
        RevisionOverview large=new RevisionOverview(sections,sections);
        for(int i=0;i<130;i++){
            List<RevisionDiff.Token> a=tokens("доза 5",8),b=tokens("доза 10",8);
            large.accept(new RevisionDiff.Change(a,1,2,b,1,2));
        }
        check(RevisionOverview.build(large).contains("выборочная выжимка"),"explicitly incomplete");
        System.out.println("RevisionOverviewTest OK");
    }
}
