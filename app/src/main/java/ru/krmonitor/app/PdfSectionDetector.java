package ru.krmonitor.app;

import java.util.*;
import java.util.regex.*;

/** Detects only printed, high-confidence top-level headings. Page numbers are
 * actual zero-based PDF indexes, not numbers printed in a table of contents. */
final class PdfSectionDetector {
    static final class Section {
        final String title;
        final int page;
        final int level;
        Section(String title,int page,int level){this.title=title;this.page=page;this.level=level;}
    }
    private static final Pattern TOC=Pattern.compile("^(?:\\d+\\s*[.)]\\s*)?(?:оглавление|содержание)(?:\\s*[:.]\\s*)?$");
    private static final Pattern LEADER=Pattern.compile("(?:[.·…]{2,}|_{3,})\\s*\\d{1,4}\\s*$");
    private static final Pattern NUMBERED=Pattern.compile("^([1-7])(?:\\s*[.)]\\s*|\\s+)([^0-9].*)$");
    private static final Pattern APPENDIX=Pattern.compile("^приложение\\s+([абвгabcd])\\s*(\\d*)\\s*[.:—-]?\\s*(.*)$");
    private static final Pattern PAGE_SUFFIX=Pattern.compile(".*\\s\\d{1,4}$");

    private final LinkedHashMap<String,Section> found=new LinkedHashMap<>();

    private static final class Candidate{
        final String key,label;
        Candidate(String key,String label){this.key=key;this.label=label;}
    }
    private static String norm(String line){
        return line.toLowerCase(Locale.ROOT).replace('ё','е').replace('\u00a0',' ')
                .replaceAll("\\s+"," ").trim();
    }
    private static Candidate heading(String line){
        if(line.isEmpty()||line.length()>260||LEADER.matcher(line).find()||PAGE_SUFFIX.matcher(line).matches())return null;
        Matcher n=NUMBERED.matcher(line);
        String body=line;
        int number=0;
        if(n.matches()){number=Integer.parseInt(n.group(1));body=n.group(2).trim();}
        if(body.matches("^краткая информация(?: по (?:заболеванию|состоянию).*)?$")&&(number==0||number==1))
            return new Candidate("1","Краткая информация");
        if(body.matches("^диагностика(?: заболевания.*| состояния.*| заболевания или состояния.*)?$")&&(number==0||number==2))
            return new Candidate("2","Диагностика");
        if(body.matches("^лечение(?:,.*| заболевания.*| состояния.*)?$")&&(number==0||number==3))
            return new Candidate("3","Лечение");
        if(body.matches("^(?:медицинская )?реабилитация(?:,.*| и .*)?$")&&(number==0||number==4))
            return new Candidate("4","Медицинская реабилитация");
        if(body.matches("^профилактика(?:,.*| и .*| заболевания.*)?$")&&(number==0||number==5))
            return new Candidate("5","Профилактика");
        if(body.matches("^организация (?:оказания )?медицинской помощи(?:,.*)?$")&&(number==0||number==6))
            return new Candidate("6","Организация медицинской помощи");
        if(body.matches("^дополнительная информация(?: [(].*| по .*)?$")&&(number==0||number==7))
            return new Candidate("7","Дополнительная информация");
        if(body.matches("^критерии (?:оценки )?качества (?:оказания )?медицинской помощи(?:,.*)?$"))
            return new Candidate("quality","Критерии качества медицинской помощи");
        if(body.matches("^список литературы$"))return new Candidate("references","Список литературы");
        Matcher app=APPENDIX.matcher(body);
        if(app.matches()){
            String letter=app.group(1).replace('a','а').replace('b','б').replace('c','в').replace('d','г');
            String numberText=app.group(2);
            String rest=app.group(3).trim();
            // Require a title, not a passing reference to a bare appendix number.
            String label=null;
            if(letter.equals("б")&&rest.matches("^алгоритм(?:ы)?(?: действий врача| действий| ведения пациентов| ведения больных)?[.]?$"))
                label="Приложение Б. Алгоритмы";
            else if(letter.equals("в")&&rest.matches("^информация для пациента(?:ов)?[.]?$"))
                label="Приложение В. Информация для пациента";
            else if(letter.equals("г")&&rest.matches("^(?:шкалы|анкеты|опросники|оценочные шкалы)(?:,.*| и .*)?$"))
                label="Приложение Г"+numberText+". Шкалы и опросники";
            if(label!=null)return new Candidate("appendix"+letter+numberText,label);
        }
        return null;
    }
    void acceptPage(String raw,int page){
        if(raw==null||page<0)return;
        String[] lines=raw.split("\\r?\\n|\\r");
        ArrayList<Candidate> candidates=new ArrayList<>();
        HashSet<String> pageKeys=new HashSet<>();
        int meaningful=0,leaders=0;
        for(String rawLine:lines){
            String line=norm(rawLine);
            if(line.isEmpty())continue;
            meaningful++;
            if(meaningful<=15&&TOC.matcher(line).matches())return;
            if(LEADER.matcher(line).find()){leaders++;continue;}
            Candidate c=heading(line);
            if(c!=null&&pageKeys.add(c.key))candidates.add(c);
        }
        // A contents page often has a cluster of headings, even without dots.
        // Prefer omissions to an incorrect link back into the contents page.
        if(leaders>=2||candidates.size()>=3)return;
        for(Candidate c:candidates)found.putIfAbsent(c.key,new Section(c.label,page,0));
    }
    List<Section> sections(){return new ArrayList<>(found.values());}
}
