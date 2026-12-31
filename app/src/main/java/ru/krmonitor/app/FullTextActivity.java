package ru.krmonitor.app;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.StyleSpan;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;

public final class FullTextActivity extends Activity {
    private static final int BG=0xfff7f9fc, CARD=Color.WHITE, BLUE=0xff1869eb, DARK=0xff123f8e,
        SOFT=0xffe1efff, TEXT=0xff16233a, MUTED=0xff5b6c84, LINE=0xffcfddf1, WARN=0xff965300;
    private final Map<String,Recommendation> catalog=new LinkedHashMap<>();
    private final Map<String,Set<String>> profiles=new HashMap<>();
    private final ArrayList<String> filters=new ArrayList<>();
    private final ArrayList<Group> groups=new ArrayList<>();
    private EditText query;
    private TextView indexStatus,resultStatus;
    private Button submit,indexButton,filterButton;
    private ListView list;
    private boolean busy;
    private int generation,profileIndex=0,restorePosition=0,restoreOffset=0;
    private String resultQuery="",indexWarning="",activeGroupId="",restoreGroupId="";
    private Coverage currentCoverage;
    static final class Hit{
        Recommendation rec;int page;String excerpt,hash,matchedQuery;
        Hit(Recommendation r,int p,String t,String h,String q){rec=r;page=p;excerpt=t;hash=h;matchedQuery=q;}
    }
    static final class Group{
        final Recommendation rec;final Hit preview;int pages,directPages;
        Group(Recommendation r,Hit h){rec=r;preview=h;}
    }
    static final class Coverage{
        final int count,total,partial,blank,unreadable;
        final boolean enhanced;
        final List<String> missing;
        Coverage(int a,int b,int c,int blank,int unreadable,boolean enhanced,List<String> missing){
            count=a;total=b;partial=c;this.blank=blank;this.unreadable=unreadable;
            this.enhanced=enhanced;this.missing=missing;
        }
        boolean hasGaps(){return count<total||partial>0;}
        String summary(){return "Поиск: "+count+" из "+total+" КР";}
        String details(){
            StringBuilder message=new StringBuilder("Доступно для поиска: "+count+" из "+total+" КР.\n\n");
            message.append("Поисковый индекс необходим для поиска слов и фраз по текстам всех КР. После загрузки поиск работает с интернетом и без него. PDF для просмотра без интернета скачиваются отдельно.");
            if(count<total)message.append("\n\nНекоторые КР пока недоступны для поиска.");
            if(partial>0)message.append("\n\nТекст на отдельных страницах может не находиться.");
            return message.toString();
        }
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable rounded(int fill,int border,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;
    }
    private void ripple(View v,int fill,int border,int radius){
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x221869eb),rounded(fill,border,radius),null));
    }
    private TextView label(String t,int size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;
    }
    private Button button(String t,boolean primary){
        Button b=new Button(this);b.setText(t);b.setAllCaps(false);b.setTextSize(14);b.setTextColor(primary?Color.WHITE:DARK);
        b.setMinHeight(0);b.setMinimumHeight(0);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(13),dp(8),dp(13),dp(8));ripple(b,primary?BLUE:SOFT,0,12);return b;
    }
    private LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);return r;}
    private LinearLayout column(){LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.VERTICAL);return r;}
    private LinearLayout.LayoutParams lp(int w,int h,int top){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,h);p.topMargin=dp(top);return p;}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        DbHelper db=new DbHelper(this);
        db.reconcileEndometrialPolyps();
        for(Recommendation r:db.all()){
            catalog.put(r.id,r);Set<String> group=new LinkedHashSet<>(ProfileClassifier.groupsFor(r));
            DbHelper.ProfileRule rule=db.getProfileRule(r.baseId);
            if(rule!=null){if("REPLACE".equals(rule.mode)&&!rule.profiles.isEmpty())group.clear();group.addAll(rule.profiles);}
            profiles.put(r.id,group);
        }
        db.close();filters.add("Все профили");filters.addAll(ProfileClassifier.PROFILES);
        if(state!=null){profileIndex=Math.min(filters.size()-1,Math.max(0,state.getInt("profile",0)));restorePosition=state.getInt("position",0);restoreOffset=state.getInt("offset",0);restoreGroupId=state.getString("group","");}
        LinearLayout root=column();root.setPadding(dp(12),dp(10),dp(12),dp(5));root.setBackgroundColor(BG);
        if(android.os.Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(a.left+dp(12),a.top+dp(8),a.right+dp(12),a.bottom+dp(5));return i;});
        }
        LinearLayout header=row();
        ImageButton back=new ImageButton(this);
        back.setImageResource(R.drawable.ic_fulltext_back);back.setScaleType(ImageView.ScaleType.FIT_CENTER);
        back.setPadding(dp(10),dp(10),dp(10),dp(10));
        ripple(back,SOFT,0,12);back.setContentDescription("Назад");back.setOnClickListener(v->finish());
        header.addView(back,new LinearLayout.LayoutParams(dp(44),dp(44)));
        TextView title=label("Поиск по текстам КР",20,DARK,true);
        LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(0,-2,1);titleLp.leftMargin=dp(12);header.addView(title,titleLp);root.addView(header);
        LinearLayout controls=row();
        query=new EditText(this);query.setTextSize(16);query.setTextColor(TEXT);query.setHintTextColor(MUTED);query.setSingleLine(true);query.setHint("Слово или фраза");query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        query.setPadding(dp(13),dp(7),dp(13),dp(7));query.setBackground(rounded(CARD,LINE,12));query.setText(state==null?getIntent().getStringExtra("query"):state.getString("q",""));
        controls.addView(query,new LinearLayout.LayoutParams(0,dp(48),1));submit=button("Найти",true);LinearLayout.LayoutParams findLp=new LinearLayout.LayoutParams(-2,dp(48));findLp.leftMargin=dp(8);controls.addView(submit,findLp);root.addView(controls,lp(-1,-2,10));
        LinearLayout options=row();
        filterButton=button(filters.get(profileIndex)+" ▾",false);filterButton.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);filterButton.setSingleLine(true);filterButton.setEllipsize(TextUtils.TruncateAt.END);filterButton.setContentDescription("Профиль: "+filters.get(profileIndex));options.addView(filterButton,new LinearLayout.LayoutParams(0,dp(42),1));
        indexButton=button("Индекс",false);LinearLayout.LayoutParams indLp=new LinearLayout.LayoutParams(-2,dp(42));indLp.leftMargin=dp(8);options.addView(indexButton,indLp);root.addView(options,lp(-1,-2,8));
        indexStatus=label("",12,MUTED,false);indexStatus.setPadding(dp(2),dp(5),dp(2),dp(2));root.addView(indexStatus,lp(-1,-2,3));
        resultStatus=label("",15,TEXT,true);resultStatus.setPadding(dp(2),dp(5),dp(2),dp(5));resultStatus.setVisibility(View.GONE);root.addView(resultStatus);
        list=new ListView(this);list.setDivider(null);list.setDividerHeight(0);list.setPadding(0,dp(2),0,dp(4));list.setClipToPadding(false);list.setAdapter(new GroupAdapter());root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);root.requestApplyInsets();root.setFocusableInTouchMode(true);root.requestFocus();
        submit.setOnClickListener(v->search());query.setOnEditorActionListener((v,a,e)->{search();return true;});
        indexButton.setOnClickListener(v->{if(FullTextIndex.available(this))showIndex();else confirmDownload(false);});
        indexStatus.setOnClickListener(v->{if(busy)return;if(FullTextIndex.available(this))showIndex();else confirmDownload(false);});
        filterButton.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Медицинский профиль")
            .setSingleChoiceItems(filters.toArray(new String[0]),profileIndex,(d,which)->{
                profileIndex=which;filterButton.setText(filters.get(which)+" ▾");filterButton.setContentDescription("Профиль: "+filters.get(which));d.dismiss();if(FullTextIndex.available(this)&&query.length()>0)search();
            }).setNegativeButton("Отмена",null).show());
        list.setOnItemClickListener((parent,v,pos,id)->{if(pos<groups.size())choose(groups.get(pos));});
        list.setOnItemLongClickListener((parent,v,pos,id)->{if(pos<groups.size())ShareRecommendation.show(this,groups.get(pos).rec);return true;});
        boolean ready=FullTextIndex.available(this);submit.setEnabled(ready);submit.setAlpha(ready?1f:0.5f);
        if(ready){indexStatus.setText("Проверка индекса…");if(query.length()>0)search();else coverage();refresh(false);}
        else {indexStatus.setText("Чтобы искать слова и фразы по текстам всех КР, скачайте поисковый индекс (около 126 МБ).");indexButton.setText("Загрузить индекс");}
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putString("q",query.getText().toString());b.putInt("profile",profileIndex);
        b.putInt("position",list.getFirstVisiblePosition());b.putInt("offset",list.getChildCount()>0?list.getChildAt(0).getTop():0);b.putString("group",activeGroupId);
    }
    private boolean alive(){return !isFinishing()&&!isDestroyed();}
    private void showIndex(){
        String body=currentCoverage!=null?currentCoverage.details():"Поисковый индекс необходим для поиска слов и фраз по текстам всех КР. Проверяем охват поиска…";
        
        if(!indexWarning.isEmpty())body+="\n\nНе удалось проверить обновление. Поиск работает по сохранённому индексу.";
        new AlertDialog.Builder(this).setTitle("Поисковый индекс").setMessage(body).setPositiveButton("Обновить",(d,w)->confirmDownload(true)).setNegativeButton("Закрыть",null).show();
    }
    private AlertDialog downloadDialog;
    static String downloadExplanation(boolean update,String size){
        return (update?"Обновление поискового индекса.":"Для поиска слов и фраз по текстам всех клинических рекомендаций необходимо скачать поисковый индекс.")
            +"\n\nРазмер загрузки: "+size+"."
            +"\n\nПосле загрузки поиск работает с интернетом и без него. PDF для просмотра без интернета скачиваются отдельно."
            +"\n\nПри распаковке потребуется дополнительное место на устройстве. Рекомендуем использовать Wi-Fi.";
    }
    private void confirmDownload(boolean update){
        if(busy||!alive()||(downloadDialog!=null&&downloadDialog.isShowing()))return;
        // Only a small metadata request is made prior to the user's confirmation.
        AlertDialog dialog=new AlertDialog.Builder(this)
            .setTitle(update?"Обновить поисковый индекс?":"Загрузить поисковый индекс?")
            .setMessage(downloadExplanation(update,"уточняется (ориентировочно 126 МБ)"))
            .setNegativeButton("Отмена",null)
            .setPositiveButton(update?"Обновить":"Загрузить",(d,w)->refresh(true)).create();
        downloadDialog=dialog;
        dialog.setOnDismissListener(d->{if(downloadDialog==dialog)downloadDialog=null;});
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        FullTextIndex.WORK.execute(()->{
            long bytes=-1;
            try{bytes=FullTextIndex.downloadSize(getApplicationContext());}
            catch(Exception e){/* Keep the existing index when metadata is unavailable. */}
            final long size=bytes;
            runOnUiThread(()->{
                if(!alive()||!dialog.isShowing())return;
                if(size==0){
                    dialog.dismiss();
                    indexWarning="";
                    setCoverage(currentCoverage);
                    new AlertDialog.Builder(this).setTitle("Индекс актуален")
                        .setMessage("Установлена последняя версия поискового индекса. Повторная загрузка не требуется.")
                        .setPositiveButton("Закрыть",null).show();
                    return;
                }
                if(size<0){
                    dialog.setMessage("Не удалось проверить актуальность индекса."+ (FullTextIndex.available(this)?" Сохранённый индекс доступен для поиска без интернета.":" Проверьте подключение к интернету и повторите попытку."));
                    return;
                }
                dialog.setMessage(downloadExplanation(update,String.format(new Locale("ru","RU"),"%.1f МБ",size/1000000.0)));
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
            });
        });
    }
    private void setCoverage(Coverage c){
        if(c!=null)currentCoverage=c;
        if(!FullTextIndex.available(this)){indexStatus.setText("Индекс недоступен. Нажмите «Загрузить индекс».");indexStatus.setTextColor(WARN);return;}
        if(busy){indexStatus.setText("Проверка обновления индекса…");indexStatus.setTextColor(MUTED);return;}
        String info=currentCoverage==null?"Индекс доступен":currentCoverage.summary();
        indexStatus.setText(info);
        indexStatus.setTextColor(currentCoverage!=null&&currentCoverage.count<currentCoverage.total?WARN:MUTED);
    }
    private void refresh(boolean force){
        if(busy)return;busy=true;indexButton.setEnabled(false);indexStatus.setText(FullTextIndex.available(this)?"Проверка обновления индекса…":"Загрузка индекса…");
        FullTextIndex.WORK.execute(()->{
            String warning="";boolean changed=false;
            try{changed=FullTextIndex.refresh(getApplicationContext(),force,status->runOnUiThread(()->{if(alive()&&busy)indexStatus.setText(status);}));}catch(Exception e){warning=FullTextIndex.reason(e)+(FullTextIndex.available(this)?" Поиск работает по сохранённому индексу.":"");}
            final String w=warning;final boolean updated=changed;
            runOnUiThread(()->{
                if(!alive())return;busy=false;indexWarning=w;indexButton.setEnabled(true);
                boolean ready=FullTextIndex.available(this);submit.setEnabled(ready);submit.setAlpha(ready?1f:0.5f);indexButton.setText(ready?"Индекс":"Загрузить индекс");
                setCoverage(null);
                if(force)Toast.makeText(this,!w.isEmpty()?w:updated?"Индекс обновлён.":"Индекс актуален.",Toast.LENGTH_LONG).show();
                if(ready){if(updated)currentCoverage=null;if(query.length()>0&&(updated||force||groups.isEmpty()))search();else coverage();}
                else {indexStatus.setText(w.isEmpty()?"Не удалось загрузить индекс. Повторите позже.":w+" Повторите загрузку.");indexStatus.setTextColor(WARN);}
            });
        });
    }
    private Coverage coverageData(SQLiteDatabase db){
        int count=0,partial=0,blank=0,unreadable=0;
        boolean enhanced=false;
        try(Cursor schema=db.rawQuery("PRAGMA table_info(documents)",null)){
            while(schema.moveToNext())if("blank_pages".equals(schema.getString(1)))enhanced=true;
        }
        Set<String> searchable=new HashSet<>();
        try(Cursor c=db.rawQuery(enhanced?"SELECT id,page_count,text_pages,blank_pages,unreadable_pages FROM documents":"SELECT id,page_count,text_pages FROM documents",null)){
            while(c.moveToNext())if(catalog.containsKey(c.getString(0))){
                if(c.getInt(2)>0){count++;searchable.add(c.getString(0));}
                int empty=enhanced?c.getInt(3):0;
                int gap=enhanced?c.getInt(4):c.getInt(1)-c.getInt(2);
                blank+=empty;unreadable+=gap;if(gap>0)partial++;
            }
        }
        List<String> missing=new ArrayList<>();
        for(Recommendation r:catalog.values())if(!searchable.contains(r.id))missing.add(r.title+" ("+r.id+")");
        return new Coverage(count,catalog.size(),partial,blank,unreadable,enhanced,missing);
    }
    private void coverage(){
        FullTextIndex.WORK.execute(()->{try(SQLiteDatabase db=FullTextIndex.open(this)){Coverage c=coverageData(db);runOnUiThread(()->{if(alive())setCoverage(c);});}catch(Exception ignored){}});
    }
    private void search(){
        if(!FullTextIndex.available(this))return;
        final String q=query.getText().toString().trim();final List<FullTextQuery.Variant> variants=FullTextQuery.variants(q);int request=++generation;
        resultStatus.setOnClickListener(null);resultStatus.setClickable(false);
        if(variants.isEmpty()){groups.clear();resultQuery="";list.setAdapter(new GroupAdapter());resultStatus.setVisibility(View.GONE);coverage();return;}
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(query.getWindowToken(),0);query.clearFocus();
        final String filter=profileIndex==0?null:filters.get(profileIndex);
        resultStatus.setVisibility(View.VISIBLE);resultStatus.setText("Поиск…");resultStatus.setTextColor(MUTED);
        FullTextIndex.WORK.execute(()->{
            LinkedHashMap<String,Group> found=new LinkedHashMap<>();Coverage covered=null;String error="";int pages=0,expandedPages=0;
            Map<String,Set<Integer>> seen=new HashMap<>();
            try(SQLiteDatabase db=FullTextIndex.open(this)){
                covered=coverageData(db);
                for(int v=0;v<variants.size();v++){
                    FullTextQuery.Variant variant=variants.get(v);
                    try(Cursor c=db.rawQuery("SELECT pages.doc_id,pages.page,pages.body,documents.hash FROM pages JOIN documents ON documents.id=pages.doc_id WHERE pages MATCH ? ORDER BY pages.doc_id,pages.page",new String[]{variant.match})){
                        while(c.moveToNext()){
                            Recommendation r=catalog.get(c.getString(0));
                            if(r==null||filter!=null&&!profiles.get(r.id).contains(filter))continue;
                            int page=c.getInt(1);
                            if(!seen.computeIfAbsent(r.id,k->new HashSet<>()).add(page))continue;
                            Group group=found.get(r.id);
                            if(group==null){group=new Group(r,new Hit(r,page,RussianSearch.excerpt(c.getString(2),variant.text,36,110),c.getString(3),variant.text));found.put(r.id,group);}
                            group.pages++;pages++;
                            if(v==0)group.directPages++;else expandedPages++;
                        }
                    }
                }
            }catch(Exception e){error="Не удалось выполнить поиск. Попробуйте обновить индекс.";found.clear();}
            ArrayList<Group> sorted=new ArrayList<>(found.values());sorted.sort((a,b)->{int direct=Boolean.compare(b.directPages>0,a.directPages>0);if(direct!=0)return direct;int cmp=Integer.compare(b.pages,a.pages);return cmp!=0?cmp:a.rec.title.compareToIgnoreCase(b.rec.title);});
            final Coverage c=covered;final int n=pages,expanded=expandedPages;final String message=error;
            runOnUiThread(()->{
                if(!alive()||request!=generation)return;
                setCoverage(c);groups.clear();groups.addAll(sorted);resultQuery=q;list.setAdapter(new GroupAdapter());
                resultStatus.setTextColor(message.isEmpty()?TEXT:WARN);
                resultStatus.setText(!message.isEmpty()?message:groups.isEmpty()?"Ничего не найдено":"Найдено: "+groups.size()+" КР · "+n+" стр."+ (expanded>0?"\nУчтены сокращения и синонимы":""));
                if(message.isEmpty()&&groups.isEmpty()){
                    String suggested=FullTextQuery.suggest(q);
                    if(!suggested.isEmpty()){
                        resultStatus.setText("Ничего не найдено. Искать «"+suggested+"»?");
                        resultStatus.setTextColor(BLUE);
                        resultStatus.setOnClickListener(v->{if(!query.getText().toString().trim().equals(q))return;query.setText(suggested);search();});
                    }
                }
                if(restorePosition>0||restoreOffset!=0){list.setSelectionFromTop(Math.min(restorePosition,Math.max(0,groups.size()-1)),restoreOffset);restorePosition=0;restoreOffset=0;}
                if(!restoreGroupId.isEmpty()){String id=restoreGroupId;restoreGroupId="";for(Group group:groups)if(group.rec.id.equals(id)){choose(group);break;}}
            });
        });
    }
    private CharSequence highlight(String text,String q){
        SpannableString span=new SpannableString(text);
        for(int[] range:RussianSearch.matchingRanges(text,q)){
            span.setSpan(new BackgroundColorSpan(0xffffe39b),range[0],range[1],Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            span.setSpan(new StyleSpan(Typeface.BOLD),range[0],range[1],Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return span;
    }
    private LinearLayout card(){
        LinearLayout outer=column();outer.setPadding(dp(1),dp(3),dp(1),dp(5));
        return outer;
    }
    private LinearLayout innerCard(){
        LinearLayout box=column();box.setPadding(dp(13),dp(10),dp(13),dp(10));box.setBackground(rounded(CARD,LINE,14));return box;
    }
    private final class GroupAdapter extends BaseAdapter{
        public int getCount(){return groups.size();}public Object getItem(int i){return groups.get(i);}public long getItemId(int i){return i;}
        public View getView(int pos,View recycled,android.view.ViewGroup parent){
            Group g=groups.get(pos);LinearLayout outer=card(),box=innerCard();outer.addView(box,new LinearLayout.LayoutParams(-1,-2));
            TextView title=label(g.rec.title,16,DARK,true);box.addView(title);
            TextView meta=label(g.pages==1?"Найдено на 1 странице":"Найдено на "+g.pages+" стр.",12,MUTED,false);box.addView(meta,lp(-1,-2,4));
            TextView excerpt=label("",14,TEXT,false);excerpt.setText(highlight(g.preview.excerpt,g.preview.matchedQuery));excerpt.setMaxLines(3);excerpt.setEllipsize(TextUtils.TruncateAt.END);box.addView(excerpt,lp(-1,-2,6));
            TextView action=label(g.pages==1?"Открыть стр. "+(g.preview.page+1)+"  ›":"Показать найденные страницы  ›",13,BLUE,true);box.addView(action,lp(-1,-2,8));
            return outer;
        }
    }
    private void choose(Group group){
        if(group.pages==1){openHit(group.preview);return;}
        final String q=resultQuery;final List<FullTextQuery.Variant> variants=FullTextQuery.variants(q);
        activeGroupId=group.rec.id;
        ProgressDialog p=new ProgressDialog(this);p.setMessage("Подбираю страницы…");p.setCancelable(false);p.show();
        FullTextIndex.WORK.execute(()->{
            ArrayList<Hit> pages=new ArrayList<>();
            try(SQLiteDatabase db=FullTextIndex.open(this)){
                Set<Integer> seen=new HashSet<>();
                for(FullTextQuery.Variant variant:variants){
                    try(Cursor c=db.rawQuery("SELECT pages.page,pages.body,documents.hash FROM pages JOIN documents ON documents.id=pages.doc_id WHERE pages MATCH ? AND pages.doc_id=? ORDER BY pages.page",new String[]{variant.match,group.rec.id})){
                        while(c.moveToNext()){
                            int page=c.getInt(0);
                            if(seen.add(page))pages.add(new Hit(group.rec,page,RussianSearch.excerpt(c.getString(1),variant.text,42,170),c.getString(2),variant.text));
                        }
                    }
                }
            }catch(Exception ignored){pages.clear();}
            runOnUiThread(()->{
                if(!alive())return;p.dismiss();
                if(pages.isEmpty()){activeGroupId="";Toast.makeText(this,"Не удалось получить страницы",Toast.LENGTH_SHORT).show();return;}
                ListView rows=new ListView(this);rows.setDividerHeight(dp(1));
                rows.setAdapter(new BaseAdapter(){
                    public int getCount(){return pages.size();}public Object getItem(int i){return pages.get(i);}public long getItemId(int i){return i;}
                    public View getView(int i,View v,android.view.ViewGroup parent){
                        Hit hit=pages.get(i);LinearLayout box=column();box.setPadding(dp(17),dp(10),dp(17),dp(10));
                        box.addView(label("Страница "+(hit.page+1)+"  ›",15,BLUE,true));
                        TextView text=label("",14,TEXT,false);text.setText(highlight(hit.excerpt,hit.matchedQuery));box.addView(text,lp(-1,-2,5));return box;
                    }
                });
                AlertDialog dialog=new AlertDialog.Builder(this).setTitle(group.rec.title).setView(rows).setNegativeButton("Закрыть",null).create();
                dialog.setOnDismissListener(d->activeGroupId="");rows.setOnItemClickListener((parent,v,pos,id)->{dialog.dismiss();openHit(pages.get(pos));});dialog.show();
            });
        });
    }
    private void openHit(Hit h){
        ProgressDialog p=new ProgressDialog(this);p.setMessage("Открываю PDF…");p.setCancelable(false);p.show();
        FullTextIndex.WORK.execute(()->{
            boolean ok=PdfManager.download(getApplicationContext(),h.rec);boolean exact=false;
            if(ok)try{exact=FullTextIndex.sha(PdfManager.file(this,h.rec)).equalsIgnoreCase(h.hash);}catch(Exception ignored){}
            final boolean matches=exact;
            runOnUiThread(()->{
                if(!alive())return;p.dismiss();
                if(!ok){Toast.makeText(this,"PDF недоступен. Поиск работает без интернета, для открытия нужен скачанный PDF.",Toast.LENGTH_LONG).show();return;}
                if(matches)PdfManager.open(this,h.rec,h.page);
                else new AlertDialog.Builder(this).setTitle("PDF отличается от индекса").setMessage("Номер страницы может не соответствовать тексту. Открыть документ без перехода к совпадению?").setPositiveButton("Открыть",(d,w)->PdfManager.open(this,h.rec)).setNegativeButton("Отмена",null).show();
            });
        });
    }
}
