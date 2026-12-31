package ru.krmonitor.app;

import java.util.*;
import java.util.regex.*;

/** Text-only comparison. Tokens retain their PDF page; whitespace is ignored. */
final class RevisionDiff {
    static final int MAX_TOKENS=150000, MAX_CHANGES=100;
    private static final int ANCHOR=6;
    static final class Token {
        final String text; final int page;
        Token(String t,int p){text=t;page=p;}
    }
    static final class Change {
        final String before,after; final int oldPage,newPage,oldEnd,newEnd;
        final boolean oldTruncated,newTruncated;
        Change(List<Token> a,int i,int j,List<Token> b,int k,int l){
            before=excerpt(a,i,j);after=excerpt(b,k,l);
            oldPage=page(a,i,j,false);oldEnd=page(a,i,j,true);
            newPage=page(b,k,l,false);newEnd=page(b,k,l,true);
            oldTruncated=j-i>80;newTruncated=l-k>80;
        }
    }
    static final class Result {
        final List<Change> changes=new ArrayList<>(); int total;
        final RevisionOverview overview;
        Result(List<PdfSectionDetector.Section> oldSections,List<PdfSectionDetector.Section> newSections){overview=new RevisionOverview(oldSections,newSections);}
    }
    private static final Pattern WORD=Pattern.compile("\\S+");
    static void appendPage(List<Token> out,String text,int page){
        Matcher m=WORD.matcher(text);
        while(m.find()){
            if(out.size()>=MAX_TOKENS)throw new IllegalArgumentException("Слишком большой документ");
            out.add(new Token(m.group(),page));
        }
    }
    private static boolean eq(List<Token>a,int i,List<Token>b,int j){return a.get(i).text.equals(b.get(j).text);}
    private static int page(List<Token>a,int i,int j,boolean end){return i==j?-1:a.get(end?j-1:i).page;}
    private static String excerpt(List<Token>a,int i,int j){
        if(i==j)return "—";
        // Surround changed words with explicitly marked context.
        StringBuilder s=new StringBuilder();
        for(int x=Math.max(0,i-8);x<i;x++)s.append(a.get(x).text).append(' ');
        s.append("⟦");
        for(int x=i;x<Math.min(j,i+80);x++){
            if(x>i)s.append(' ');
            s.append(a.get(x).text);
        }
        if(j-i>80)s.append(" …");
        s.append("⟧");
        if(j-i<=80)for(int x=j;x<Math.min(a.size(),j+8);x++)s.append(' ').append(a.get(x).text);
        return s.toString();
    }
    private static String key(List<Token>a,int i){
        StringBuilder s=new StringBuilder();
        for(int x=i;x<i+ANCHOR;x++)s.append(a.get(x).text).append(' ');
        return s.toString();
    }
    private static void gap(Result r,List<Token>a,int i,int j,List<Token>b,int k,int l){
        while(i<j&&k<l&&eq(a,i,b,k)){i++;k++;}
        while(i<j&&k<l&&eq(a,j-1,b,l-1)){j--;l--;}
        if(i==j&&k==l)return;
        r.total++;
        Change change=new Change(a,i,j,b,k,l);
        r.overview.accept(change);
        if(r.changes.size()<MAX_CHANGES)r.changes.add(change);
    }
    static Result compare(List<Token>a,List<Token>b){
        return compare(a,b,Collections.emptyList(),Collections.emptyList());
    }
    static Result compare(List<Token>a,List<Token>b,List<PdfSectionDetector.Section> oldSections,List<PdfSectionDetector.Section> newSections){
        Result r=new Result(oldSections,newSections);
        int i=0,k=0,j=a.size(),l=b.size();
        while(i<j&&k<l&&eq(a,i,b,k)){i++;k++;}
        while(i<j&&k<l&&eq(a,j-1,b,l-1)){j--;l--;}
        if(i==j||k==l){gap(r,a,i,j,b,k,l);return r;}
        // Unique exact six-token anchors, then longest increasing subsequence.
        // Repeated anchors are excluded rather than guessed. Unaligned text is
        // shown as a block, not silently discarded.
        Map<String,Integer> old=new HashMap<>();
        for(int x=i;x+ANCHOR<=j;x+=ANCHOR){String s=key(a,x);old.put(s,old.containsKey(s)?-1:x);}
        Map<Integer,Integer> matches=new HashMap<>();
        for(int y=k;y+ANCHOR<=l;y++){
            Integer x=old.get(key(b,y));
            if(x!=null&&x>=0)matches.put(x,matches.containsKey(x)?-1:y);
        }
        List<int[]> pairs=new ArrayList<>();
        for(int x=i;x+ANCHOR<=j;x+=ANCHOR){
            Integer y=matches.get(x);if(y!=null&&y>=0)pairs.add(new int[]{x,y});
        }
        int n=pairs.size(),len=0;int[] tails=new int[n],prev=new int[n];
        Arrays.fill(prev,-1);
        for(int z=0;z<n;z++){
            int y=pairs.get(z)[1],lo=0,hi=len;
            while(lo<hi){int m=(lo+hi)/2;if(pairs.get(tails[m])[1]<y)lo=m+1;else hi=m;}
            if(lo>0)prev[z]=tails[lo-1];tails[lo]=z;if(lo==len)len++;
        }
        List<int[]> anchors=new ArrayList<>();
        if(len>0)for(int z=tails[len-1];z>=0;z=prev[z])anchors.add(pairs.get(z));
        Collections.reverse(anchors);
        for(int[] anchor:anchors){
            if(anchor[0]<i||anchor[1]<k)continue;
            gap(r,a,i,anchor[0],b,k,anchor[1]);
            i=anchor[0]+ANCHOR;k=anchor[1]+ANCHOR;
        }
        gap(r,a,i,j,b,k,l);return r;
    }
}
