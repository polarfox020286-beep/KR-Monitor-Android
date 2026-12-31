package ru.krmonitor.app;
import java.util.*;
public final class PdfSectionDetectorTest {
    public static void main(String[] args) {
        PdfSectionDetector d=new PdfSectionDetector();
        d.acceptPage("Оглавление\n1. Краткая информация ........ 5\n2. Диагностика ........ 9",0);
        d.acceptPage("1. Краткая информация\n2. Диагностика\n3. Лечение",1);
        d.acceptPage("2. Диагностика 13\n3. Лечение 25",2);
        d.acceptPage("1. Краткая информация по заболеванию или состоянию\nТестовая строка.",4);
        d.acceptPage("2.1. Жалобы и анамнез\nТекст в котором упоминается лечение",5);
        d.acceptPage("2. Диагностика заболевания или состояния (группы заболеваний)\nТестовая строка.",8);
        d.acceptPage("3. Лечение, включая медикаментозное лечение\nТестовая строка.",12);
        d.acceptPage("3. Лечение",13);
        d.acceptPage("4. Медицинская реабилитация и санаторно-курортное лечение",15);
        d.acceptPage("5. Профилактика и диспансерное наблюдение",16);
        d.acceptPage("6. Организация оказания медицинской помощи",17);
        d.acceptPage("7. Дополнительная информация (в том числе факторы)",18);
        d.acceptPage("Критерии оценки качества медицинской помощи",20);
        d.acceptPage("Приложение Б. Алгоритмы действий врача",23);
        List<PdfSectionDetector.Section> s=d.sections();
        int[] expected={4,8,12,15,16,17,18,20,23};
        if(s.size()!=expected.length)throw new AssertionError("count "+s.size());
        for(int i=0;i<expected.length;i++)if(s.get(i).page!=expected[i])throw new AssertionError(s.get(i).title+" @ "+s.get(i).page);
        if(!s.get(2).title.equals("Лечение"))throw new AssertionError("wrong title");
        PdfSectionDetector empty=new PdfSectionDetector();empty.acceptPage("Обсуждается лечение пациента.\n3.1. Лечение осложнений",0);
        if(!empty.sections().isEmpty())throw new AssertionError("false positive");
        System.out.println("PDF heading detector tests passed");
    }
}
