package ru.krmonitor.app;

import java.util.*;
import java.util.regex.Pattern;

/** Offline, extractive overview: exact PDF text, no inferred clinical recommendations. */
final class RevisionOverview {
    private static final String UNKNOWN="Раздел не определён", MULTIPLE="Несколько разделов";
    private static final Pattern CLINICAL=Pattern.compile("рекоменд|противопоказ|показан|доз[аы]|мг|мкг|ммоль|диагност|критери|терапи|лечен|срок|частот|recommend|dose|contraindicat|treatment|diagnos",Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    private static final Pattern NUMBER=Pattern.compile("\\d");
    private static final Pattern NEGATION=Pattern.compile("(?iu)(?:^|\\s)(?:не|нет|без|not|no)(?:\\s|$)");
    private static final Pattern SUBSTANTIVE=Pattern.compile("(?iu)[а-яёa-z]{3,}");
    private static final int EXAMPLES=3;
    private static final class Item {
        final RevisionDiff.Change change; final String section; final int score,order;
        Item(RevisionDiff.Change c,String section,int score,int order){this.change=c;this.section=section;this.score=score;this.order=order;}
    }
    private final List<PdfSectionDetector.Section> oldSections,newSections;
    private final LinkedHashMap<String,Integer> groups=new LinkedHashMap<>();
    private final LinkedHashSet<String> topics=new LinkedHashSet<>();
    private final ArrayList<Item> candidates=new ArrayList<>();
    private int added,removed,replaced,total;

    RevisionOverview(List<PdfSectionDetector.Section> oldSections,List<PdfSectionDetector.Section> newSections) {
        this.oldSections=oldSections;this.newSections=newSections;
    }
    private static String sectionAt(List<PdfSectionDetector.Section> sections,int page){
        if(page<0||sections==null)return null;
        PdfSectionDetector.Section best=null;boolean ambiguous=false;
        for(PdfSectionDetector.Section s:sections){
            if(s.page>page)continue;
            if(best==null||s.page>best.page){best=s;ambiguous=false;}
            else if(s.page==best.page&&!s.title.equals(best.title))ambiguous=true;
        }
        // A section heading can be in the middle of its first page.
        // Do not attribute an exact change to that section if on the boundary.
        return best==null||ambiguous||best.page==page?null:best.title;
    }
    private String section(RevisionDiff.Change c){
        String a=sectionAt(oldSections,c.oldPage),b=sectionAt(newSections,c.newPage);
        String ae=sectionAt(oldSections,c.oldEnd),be=sectionAt(newSections,c.newEnd);
        if((a!=null&&ae!=null&&!a.equals(ae))||(b!=null&&be!=null&&!b.equals(be)))return MULTIPLE;
        if(a!=null&&b!=null)return a.equals(b)?a:MULTIPLE;
        if(c.oldPage<0&&b!=null)return b;
        if(c.newPage<0&&a!=null)return a;
        return UNKNOWN;
    }
    private static String changed(String text){
        int l=text.indexOf('⟦'),r=text.lastIndexOf('⟧');
        return l>=0&&r>l?text.substring(l+1,r).trim():"";
    }
    private static int score(RevisionDiff.Change c){
        if(c.oldTruncated||c.newTruncated)return -1;
        String old=changed(c.before),next=changed(c.after);
        if(old.length()>100||next.length()>100)return -1;
        String joined=old+" "+next,context=c.before+" "+c.after;
        boolean clinical=CLINICAL.matcher(context).find();
        boolean numeral=NUMBER.matcher(joined).find();
        boolean negation=NEGATION.matcher(joined).find();
        boolean letters=SUBSTANTIVE.matcher(joined).find();
        // Page-number edits, punctuation, and similar low-information fragments
        // are not selected as illustrative examples.
        if(!letters&&!clinical)return -1;
        int score=(clinical?8:0)+(numeral&&clinical?5:0)+(negation&&clinical?5:0)+(letters?2:0);
        if(c.oldPage>=0&&c.newPage>=0)score+=2;
        return score;
    }
    private void collectTopics(RevisionDiff.Change c){
        // Topics are lexical descriptors of the changed passages, not inferred
        // changes to actual medical indications or doses.
        String change=changed(c.before)+" "+changed(c.after);
        if(!SUBSTANTIVE.matcher(change).find()&&!NUMBER.matcher(change).find())return;
        String nearby=(c.before+" "+c.after).toLowerCase(Locale.ROOT).replace('ё','е');
        if(nearby.matches("(?s).*(?:дозиров|доза|дозу|дозы| мг(?:[/ ,.]|$)| мкг(?:[/ ,.]|$)| dose).*"))topics.add("дозировании");
        if(nearby.matches("(?s).*(?:противопоказан|показан к|показания к|contraindicat).*"))topics.add("показаниях и противопоказаниях");
        if(nearby.matches("(?s).*(?:диагностическ|диагностика|диагностики|диагноз).*"))topics.add("диагностике");
        if(nearby.matches("(?s).*(?:продолжительност|срок|длительност|через |суток|дней|часов).*"))topics.add("сроках");
        if(nearby.matches("(?s).*(?:критери.{0,15}качеств|оценк.{0,15}качеств).*"))topics.add("критериях качества");
        if(nearby.matches("(?s).*(?:реабилитац|профилактик).*"))topics.add("реабилитации и профилактике");
    }
    void accept(RevisionDiff.Change c){
        total++;
        if(c.oldPage<0)added++;
        else if(c.newPage<0)removed++;
        else replaced++;
        String section=section(c);
        groups.put(section,groups.getOrDefault(section,0)+1);
        collectTopics(c);
        int score=score(c);
        if(score<0)return;
        Item item=new Item(c,section,score,total);
        candidates.add(item);
        // Keep a bounded, deterministic pool; retain the best example from
        // each detected section in addition to the highest-ranked fragments.
        candidates.sort((a,b)->a.score!=b.score?Integer.compare(b.score,a.score):Integer.compare(a.order,b.order));
        Set<String> seen=new HashSet<>();
        ArrayList<Item> keep=new ArrayList<>();
        for(Item i:candidates)if(seen.add(i.section))keep.add(i);
        for(Item i:candidates)if(keep.size()<32&&!keep.contains(i))keep.add(i);
        candidates.clear();candidates.addAll(keep);
    }
    private static String pages(int start,int end){
        return start<0?"":(start+1)+(end>start?"–"+(end+1):"");
    }
    private static String quote(String text){
        int l=text.indexOf('⟦'),r=text.lastIndexOf('⟧');
        if(l<0||r<l)return "«"+text+"»";
        String before=text.substring(0,l),diff=text.substring(l+1,r),after=text.substring(r+1);
        if(before.length()>65){before=before.substring(before.length()-65);int at=before.indexOf(' ');if(at>=0)before=before.substring(at+1);before="… "+before;}
        if(after.length()>65){after=after.substring(0,65);int at=after.lastIndexOf(' ');if(at>1)after=after.substring(0,at);after+=" …";}
        return "«"+(before.startsWith("…")?before:"… "+before)+diff+after+(after.endsWith("…")?"":" …")+"»";
    }
    private static String example(Item item){
        RevisionDiff.Change c=item.change;
        String location=(UNKNOWN.equals(item.section)||MULTIPLE.equals(item.section))?"":(" в области раздела «"+item.section+"»");
        if(c.oldPage<0)return "в новой редакции"+location+" есть несопоставленный фрагмент "+quote(c.after)+" (новая, стр. "+pages(c.newPage,c.newEnd)+")";
        if(c.newPage<0)return "в новой редакции"+location+" не сопоставлен прежний фрагмент "+quote(c.before)+" (прежняя, стр. "+pages(c.oldPage,c.oldEnd)+")";
        return "формулировка"+location+" "+quote(c.before)+" (прежняя, стр. "+pages(c.oldPage,c.oldEnd)+") сопоставлена с "+quote(c.after)+" (новая, стр. "+pages(c.newPage,c.newEnd)+")";
    }
    static String build(RevisionOverview o){
        if(o.total==0)return "В извлечённом тексте различий не найдено. Это не исключает изменений в схемах, таблицах, сканах и оформлении.";
        StringBuilder s=new StringBuilder("В новой редакции обнаружены отличия в тексте");
        List<String> known=new ArrayList<>();
        for(String g:o.groups.keySet())if(!UNKNOWN.equals(g)&&!MULTIPLE.equals(g))known.add("«"+g+"»");
        if(!known.isEmpty())s.append(" в области разделов ").append(String.join(", ",known));
        s.append(". ");
        if(o.replaced>0)s.append("Есть изменённые или переставленные фрагменты");
        if(o.added>0)s.append(o.replaced>0?", фрагменты нового текста без прямого соответствия":"Есть фрагменты нового текста без прямого соответствия");
        if(o.removed>0)s.append(o.replaced>0||o.added>0?" и фрагменты прежнего текста, не сопоставленные с новым":"Есть фрагменты прежнего текста, не сопоставленные с новым");
        s.append(". ");
        if(!o.topics.isEmpty())s.append("В изменившихся фрагментах встречаются формулировки о ").append(String.join(", ",o.topics)).append(". ");
        if(o.groups.containsKey(UNKNOWN)||o.groups.containsKey(MULTIPLE))
            s.append("Часть различий расположена вне однозначно определённых разделов. ");
        ArrayList<Item> ranked=new ArrayList<>(o.candidates);
        ranked.sort((a,b)->a.score!=b.score?Integer.compare(b.score,a.score):Integer.compare(a.order,b.order));
        List<Item> chosen=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(Item i:ranked)if(chosen.size()<EXAMPLES&&seen.add(i.section))chosen.add(i);
        for(Item i:ranked)if(chosen.size()<EXAMPLES&&!chosen.contains(i))chosen.add(i);
        if(!chosen.isEmpty()){
            chosen.sort(Comparator.comparingInt(i->i.order));
            s.append("\n\nНапример, ");
            List<String> sentences=new ArrayList<>();
            for(Item i:chosen)sentences.add(example(i));
            s.append(String.join("; ",sentences)).append(". ");
        }else s.append("Для оценки содержания откройте подробное сопоставление: коротких однозначных примеров нет. ");
        if(o.total>chosen.size())s.append("\n\nЭто выборочная выжимка, не полный перечень различий. ");
        s.append("Смысл и клиническое значение изменений необходимо сверять с обеими редакциями PDF.");
        return s.toString().trim();
    }
}
