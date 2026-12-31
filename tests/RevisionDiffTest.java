package ru.krmonitor.app;
import java.util.*;
public class RevisionDiffTest {
    static List<RevisionDiff.Token> tokens(String... pages){
        List<RevisionDiff.Token> out=new ArrayList<>();
        for(int p=0;p<pages.length;p++)RevisionDiff.appendPage(out,pages[p],p);
        return out;
    }
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    public static void main(String[] args){
        check(RevisionDiff.compare(tokens("один  два","три"),tokens("один два три")).total==0,"whitespace and pagination");
        RevisionDiff.Result r=RevisionDiff.compare(tokens("заголовок","вариант 5 единиц"),tokens("заголовок","вариант 10 единиц"));
        check(r.total==1&&r.changes.get(0).before.contains("⟦5⟧")&&r.changes.get(0).after.contains("⟦10⟧"),"numeric change");
        check(r.changes.get(0).oldPage==1&&r.changes.get(0).newPage==1,"source pages");
        r=RevisionDiff.compare(tokens("a b c"),tokens("a new b c"));
        check(r.total==1&&r.changes.get(0).oldPage==-1&&r.changes.get(0).after.contains("⟦new⟧"),"insertion");
        r=RevisionDiff.compare(tokens("a deleted b c"),tokens("a b c"));
        check(r.total==1&&r.changes.get(0).newPage==-1,"deletion");
        String middle="un one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen end";
        r=RevisionDiff.compare(tokens("old "+middle+" oldend"),tokens("new "+middle+" newend"));
        check(r.total==2,"separate changes");
        StringBuilder many=new StringBuilder();for(int i=0;i<100;i++)many.append("token").append(i).append(' ');
        r=RevisionDiff.compare(tokens(many.toString()),tokens("changed"));
        check(r.total==1&&r.changes.get(0).oldTruncated,"large block explicit truncation");
        System.out.println("RevisionDiffTest OK");
    }
}
