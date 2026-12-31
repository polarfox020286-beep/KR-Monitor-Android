package ru.krmonitor.app;

import java.util.*;
import java.util.regex.*;

/** Search equivalences only; no medical inference, no network or index migration. */
final class FullTextQuery {
    private static final Pattern WORD=Pattern.compile("[a-zа-я0-9]+");
    private static final int MAX_VARIANTS=6;
    private static final String[][] EQUIVALENTS={
        {"тэла","тромбоэмболия легочной артерии","тромбоэмболия легочных артерий"},
        {"окс","острый коронарный синдром"},
        {"ибс","ишемическая болезнь сердца"},
        {"оим","острый инфаркт миокарда"},
        {"хсн","хроническая сердечная недостаточность"},
        {"осн","острая сердечная недостаточность"},
        {"фп","фибрилляция предсердий","мерцательная аритмия"},
        {"тгв","тромбоз глубоких вен"},
        {"втэо","венозные тромбоэмболические осложнения"},
        {"чкв","чрескожное коронарное вмешательство"},
        {"акш","аортокоронарное шунтирование"},
        {"онмк","острое нарушение мозгового кровообращения"},
        {"тиа","транзиторная ишемическая атака"},
        {"сак","субарахноидальное кровоизлияние"},
        {"хобл","хроническая обструктивная болезнь легких"},
        {"ордс","острый респираторный дистресс синдром"},
        {"одн","острая дыхательная недостаточность"},
        {"слр","сердечно легочная реанимация"},
        {"ивл","искусственная вентиляция легких"},
        {"нивл","неинвазивная вентиляция легких"},
        {"вап","вентилятор ассоциированная пневмония","вентилятор-ассоциированная пневмония"},
        {"хбп","хроническая болезнь почек"},
        {"опп","острое повреждение почек"},
        {"дка","диабетический кетоацидоз"},
        {"жкк","желудочно кишечное кровотечение"},
        {"гэрб","гастроэзофагеальная рефлюксная болезнь"},
        {"жкб","желчнокаменная болезнь"},
        {"няк","неспецифический язвенный колит","язвенный колит"},
        {"чмт","черепно мозговая травма"},
        {"орви","острая респираторная вирусная инфекция"},
        {"вич","вирус иммунодефицита человека"},
        {"сд","сахарный диабет"}
    };
    private static final String[] SPELLING={
        "тромбоэмболия","тромбоз","тромболизис","пневмония","антикоагуляция",
        "антикоагулянт","гипертензия","гипотензия","гипоксемия","гипоксия",
        "гиперкапния","гипогликемия","гипергликемия","гиперкалиемия","гипокалиемия",
        "гипонатриемия","гипернатриемия","брадикардия","тахикардия","фибрилляция",
        "кардиоверсия","дефибрилляция","реанимация","интубация","экстубация",
        "вентиляция","инфаркт","миокардит","эндокардит","перикардит",
        "кровотечение","геморрагия","гемодиализ","кетоацидоз","панкреатит",
        "анафилаксия","аспирация","ателектаз","пневмоторакс","гемоторакс",
        "энцефалопатия","гиповолемия","полиорганная","дисфункция","лактат",
        "антибиотикотерапия","анестезиология","реабилитация","профилактика",
        "диагностика","недостаточность","субарахноидальное","иммобилизация"
    };
    static final class Variant {
        final String text,match;
        Variant(String t){text=t;match=RussianSearch.match(t);}
    }
    private FullTextQuery(){}
    private static List<String> words(String q){
        ArrayList<String> out=new ArrayList<>();
        Matcher m=WORD.matcher(RussianSearch.normalize(q==null?"":q));
        while(m.find())out.add(m.group());
        return out;
    }
    private static void add(Map<String,Variant> out,String q){
        if(out.size()>=MAX_VARIANTS)return;
        Variant v=new Variant(q);
        if(!v.match.isEmpty())out.putIfAbsent(v.match,v);
    }
    /** Exact query first. Whole-token, bounded substitutions, never related diseases. */
    static List<Variant> variants(String query){
        LinkedHashMap<String,Variant> out=new LinkedHashMap<>();
        add(out,query==null?"":query);
        List<String> source=words(query);
        if(source.size()>12)return new ArrayList<>(out.values());
        for(String[] group:EQUIVALENTS){
            for(String alias:group){
                List<String> token=words(alias);
                for(int at=0;at+token.size()<=source.size();at++){
                    if(!source.subList(at,at+token.size()).equals(token))continue;
                    for(String replacement:group){
                        if(words(replacement).equals(token))continue;
                        ArrayList<String> candidate=new ArrayList<>(source.subList(0,at));
                        candidate.addAll(words(replacement));
                        candidate.addAll(source.subList(at+token.size(),source.size()));
                        if(candidate.size()<=12)add(out,String.join(" ",candidate));
                    }
                }
            }
        }
        return new ArrayList<>(out.values());
    }
    /** Conservative suggestion, only a single long word and one edit, never silently applied. */
    static String suggest(String q){
        List<String> tokens=words(q);
        if(tokens.size()!=1)return "";
        String w=tokens.get(0);
        if(q==null || !RussianSearch.normalize(q.trim()).equals(w) || !w.matches("[а-я]{7,}"))return "";
        for(String word:SPELLING)if(word.equals(w))return "";
        String found="";
        for(String word:SPELLING)if(oneEdit(w,word)){
            if(!found.isEmpty()&&!found.equals(word))return "";
            found=word;
        }
        return found;
    }
    private static boolean oneEdit(String a,String b){
        if(a.equals(b)||Math.abs(a.length()-b.length())>1)return false;
        if(a.length()==b.length()){
            int first=-1,second=-1;
            for(int i=0;i<a.length();i++)if(a.charAt(i)!=b.charAt(i)){
                if(first<0)first=i;else if(second<0)second=i;else return false;
            }
            return second<0 || (second==first+1 && a.charAt(first)==b.charAt(second) && a.charAt(second)==b.charAt(first));
        }
        if(a.length()>b.length()){String t=a;a=b;b=t;}
        int i=0;while(i<a.length()&&a.charAt(i)==b.charAt(i))i++;
        return a.substring(i).equals(b.substring(i+1));
    }
}
