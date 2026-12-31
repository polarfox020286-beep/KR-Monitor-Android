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
        // Implicit AND works with both standard and enhanced Android SQLite FTS4 syntax.
        return String.join(" ",items);
    }
    static List<int[]> matchingRanges(String text,String q) {
        Set<String> terms=new HashSet<>(terms(q));ArrayList<int[]> out=new ArrayList<>();
        Matcher m=Pattern.compile("[a-zа-яё0-9]+",Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE).matcher(text);
        while(m.find())if(terms.contains(stem(m.group())))out.add(new int[]{m.start(),m.end()});
        return out;
    }
    static String excerpt(String page,String q){return excerpt(page,q,80,260);}
    static String excerpt(String page,String q,int before,int after) {
        List<int[]> matches=matchingRanges(page,q);int pos=matches.isEmpty()?0:matches.get(0)[0],finish=matches.isEmpty()?0:matches.get(0)[1];
        int start=Math.max(0,pos-before),end=Math.min(page.length(),Math.max(pos+after,finish));
        if(start>0)while(start<pos&&!Character.isWhitespace(page.charAt(start-1)))start++;
        if(end<page.length())while(end>finish&&!Character.isWhitespace(page.charAt(end)))end--;
        return (start>0?"… ":"")+page.substring(start,end).trim()+(end<page.length()?" …":"");
    }
}
