package ru.krmonitor.app;
public final class RussianSearchTest {
    public static void main(String[] args) {
        eq(RussianSearch.stem("тромбоз"), RussianSearch.stem("тромбозом"));
        eq(RussianSearch.stem("пневмония"), RussianSearch.stem("пневмонии"));
        eq("\"тромбоз\" AND \"пневмон\"",RussianSearch.match("Тромбоз, пневмония"));
        if(!RussianSearch.excerpt("О профилактике тромбозов.","тромбоз").contains("тромбозов"))throw new AssertionError();
        String sample="Уровень ЛАКТАТА, лактатом и прочие показатели.";
        java.util.List<int[]> ranges=RussianSearch.matchingRanges(sample,"лактат");
        if(ranges.size()!=2)throw new AssertionError("Expected 2 highlighted forms");
        eq("ЛАКТАТА",sample.substring(ranges.get(0)[0],ranges.get(0)[1]));
        String compact=RussianSearch.excerpt("Предыдущий длинный абзац. Концентрация лактата повышена. Дополнительные детали для проверки.", "лактат",12,20);
        if(!compact.contains("лактата")||compact.length()>60)throw new AssertionError(compact);
        System.out.println("Java morphology and highlighted excerpt tests passed");
    }
    static void eq(String a,String b){if(!a.equals(b))throw new AssertionError(a+" != "+b);}
}
