package ru.krmonitor.app;
import java.util.*;
import java.util.regex.*;

final class RussianSearch {
    private static final Pattern WORD=Pattern.compile("[a-zа-я0-9]+");
    static final Pattern VOWEL=Pattern.compile("[аеиоуыэюя]");
    static String normalize(String s){return s.toLowerCase(Locale.ROOT).replace('ё','е');}
    static String stem(String word) {
        word=normalize(word);
        Matcher m=VOWEL.matcher(word);
        if(word.length()<4 || !m.find()) return word;
        int n=m.end(); String pre=word.substring(0,n), rv=word.substring(n);
        String old=rv;
        rv=rv.replaceFirst("(ив|ивши|ившись|ыв|ывши|ывшись|(?<=[ая])(в|вши|вшись))$","");
        if(rv.equals(old)){
            rv=rv.replaceFirst("(ся|сь)$","");
            old=rv;
            rv=rv.replaceFirst("(ее|ие|ые|ое|ими|ыми|ей|ий|ый|ой|ем|им|ым|ом|его|ого|ему|ому|их|ых|ую|юю|ая|яя|ою|ею)$","");
            if(!rv.equals(old)) rv=rv.replaceFirst("(ивш|ывш|ующ|(?<=[ая])(ем|нн|вш|ющ|щ))$","");
            else {
                old=rv;
                rv=rv.replaceFirst("(ила|ыла|ена|ейте|уйте|ите|или|ыли|ей|уй|ил|ыл|им|ым|ен|ило|ыло|ено|ят|ует|уют|ит|ыт|ены|ить|ыть|ишь|ую|ю|(?<=[ая])(ла|на|ете|йте|ли|й|л|ем|н|ло|но|ет|ны|ть|ешь|нно))$","");
                if(rv.equals(old)) rv=rv.replaceFirst("(а|ев|ов|ие|ье|е|иями|ями|ами|еи|ии|и|ией|ей|ой|ий|й|иям|ям|ием|ем|ам|ом|о|у|ах|иях|ях|ы|ь|ию|ью|ю|ия|ья|я)$","");
            }
        }
        rv=rv.replaceFirst("и$","");
        String joined=pre+rv;
        Matcher regions=Pattern.compile("[аеиоуыэюя][^аеиоуыэюя]+[аеиоуыэюя][^аеиоуыэюя]").matcher(joined);
        if(regions.find()) {int r2=regions.end(); if(joined.substring(r2).matches(".*ость?$|.*ост$")) rv=rv.replaceFirst("ость?$|ост$","");}
        if(rv.endsWith("ь")) rv=rv.substring(0,rv.length()-1);
        else {rv=rv.replaceFirst("(ейше|ейш)$","");rv=rv.replaceFirst("нн$","н");}
        return pre+rv;
    }
    static List<String> terms(String q) {
        LinkedHashSet<String> out=new LinkedHashSet<>();
        Matcher m=WORD.matcher(normalize(q));
        while(m.find()&&out.size()<12) out.add(stem(m.group()));
        return new ArrayList<>(out);
    }
    static String match(String q) {
        ArrayList<String> items=new ArrayList<>();
        for(String t:terms(q)) if(!t.isEmpty()) items.add("\""+t+"\"");
        return String.join(" AND ",items);
    }
    static String excerpt(String page,String q) {
        Set<String> terms=new HashSet<>(terms(q));
        Matcher m=WORD.matcher(normalize(page)); int pos=0;
        while(m.find()) if(terms.contains(stem(m.group()))) {pos=m.start();break;}
        int start=Math.max(0,pos-80), end=Math.min(page.length(),pos+260);
        return (start>0?"…":"")+page.substring(start,end)+(end<page.length()?"…":"");
    }
}
