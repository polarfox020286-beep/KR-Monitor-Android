package ru.krmonitor.app;
public final class RussianSearchTest {
    public static void main(String[] args) {
        eq(RussianSearch.stem("тромбоз"), RussianSearch.stem("тромбозом"));
        eq(RussianSearch.stem("пневмония"), RussianSearch.stem("пневмонии"));
        eq("\"тромбоз\" AND \"пневмон\"",RussianSearch.match("Тромбоз, пневмония"));
        if(!RussianSearch.excerpt("О профилактике тромбозов.","тромбоз").contains("тромбозов"))throw new AssertionError();
        System.out.println("Java morphology tests passed");
    }
    static void eq(String a,String b){if(!a.equals(b))throw new AssertionError(a+" != "+b);}
}
