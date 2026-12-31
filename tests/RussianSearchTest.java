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
        java.util.List<FullTextQuery.Variant> variants=FullTextQuery.variants("лечение ТЭЛА");
        eq(RussianSearch.match("лечение ТЭЛА"),variants.get(0).match);
        if(variants.stream().noneMatch(v->v.match.equals(RussianSearch.match("лечение тромбоэмболия легочной артерии"))))throw new AssertionError("Missing acronym expansion");
        if(FullTextQuery.variants("ОКС").stream().anyMatch(v->v.text.contains("инфаркт")||v.text.contains("стенокардия")))throw new AssertionError("Related disease is not a synonym");
        if(FullTextQuery.variants("мерцательная аритмия").stream().noneMatch(v->v.text.equals("фибрилляция предсердий")))throw new AssertionError("Missing synonym");
        if(FullTextQuery.variants("оппознать").size()!=1)throw new AssertionError("Substring expansion");
        if(FullTextQuery.variants("ТЭЛА, лечение").size()>6)throw new AssertionError("Expansion limit");
        eq("тромбоэмболия",FullTextQuery.suggest("тромбоэмблоия"));
        eq("пневмония",FullTextQuery.suggest("пневмания"));
        eq("",FullTextQuery.suggest("ТЭЛА"));
        eq("",FullTextQuery.suggest("пневмания 2"));
        eq("",FullTextQuery.suggest("пневмония"));
        eq("",FullTextQuery.suggest("I26.9"));
        System.out.println("Java morphology, synonyms, typo and highlighted excerpt tests passed");
    }
    static void eq(String a,String b){if(!a.equals(b))throw new AssertionError(a+" != "+b);}
}
