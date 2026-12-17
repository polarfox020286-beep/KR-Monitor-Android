package ru.krmonitor.app;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.os.Bundle;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;

public final class FullTextActivity extends Activity {
    private final Map<String,Recommendation> catalog=new LinkedHashMap<>();
    private final Map<String,Set<String>> profiles=new HashMap<>();
    private EditText query; private TextView status; private Button submit,update;
    private Spinner filter; private ListView list;
    private final ArrayList<Hit> hits=new ArrayList<>();
    private boolean busy; private int generation;
    static final class Hit{
        Recommendation rec;int page;String excerpt,hash;
        Hit(Recommendation r,int p,String t,String h){rec=r;page=p;excerpt=t;hash=h;}
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        DbHelper db=new DbHelper(this);
        for(Recommendation r:db.all()){
            catalog.put(r.id,r); Set<String> group=new LinkedHashSet<>(ProfileClassifier.groupsFor(r));
            DbHelper.ProfileRule rule=db.getProfileRule(r.baseId);
            if(rule!=null){if("REPLACE".equals(rule.mode)&&!rule.profiles.isEmpty())group.clear();group.addAll(rule.profiles);}
            profiles.put(r.id,group);
        }
        db.close();
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(12),dp(10),dp(12),dp(8));root.setBackgroundColor(0xfff7f9fc);
        if(android.os.Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(a.left+dp(12),a.top+dp(8),a.right+dp(12),a.bottom+dp(8));return i;});
        }
        LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER_VERTICAL);
        Button back=new Button(this);back.setText("‹ Назад");back.setOnClickListener(v->finish());head.addView(back);
        TextView title=new TextView(this);title.setText("Поиск по текстам КР");title.setTextColor(0xff123f8e);title.setTextSize(19);title.setTypeface(null,1);head.addView(title,new LinearLayout.LayoutParams(0,-2,1));root.addView(head);
        LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER_VERTICAL);
        query=new EditText(this);query.setSingleLine(true);query.setHint("Слово или фраза");query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        query.setText(state==null?getIntent().getStringExtra("query"):state.getString("q",""));
        controls.addView(query,new LinearLayout.LayoutParams(0,-2,1));submit=new Button(this);submit.setText("Найти");controls.addView(submit);root.addView(controls);
        LinearLayout options=new LinearLayout(this);options.setGravity(Gravity.CENTER_VERTICAL);
        filter=new Spinner(this);ArrayList<String> groups=new ArrayList<>();groups.add("Все профили");groups.addAll(ProfileClassifier.PROFILES);
        ArrayAdapter<String> fa=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,groups);filter.setAdapter(fa);
        options.addView(filter,new LinearLayout.LayoutParams(0,-2,1));update=new Button(this);update.setText("Обновить индекс");options.addView(update);root.addView(options);
        status=new TextView(this);status.setPadding(0,dp(4),0,dp(5));status.setTextColor(0xff536c84);root.addView(status);
        list=new ListView(this);list.setDividerHeight(dp(1));root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);root.requestApplyInsets();
        if(state!=null) filter.setSelection(state.getInt("profile",0));
        submit.setOnClickListener(v->search());
        query.setOnEditorActionListener((v,a,e)->{search();return true;});
        update.setOnClickListener(v->refresh(true));
        filter.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(android.widget.AdapterView<?> x){}
            public void onItemSelected(android.widget.AdapterView<?> x,View v,int position,long id){if(!busy&&FullTextIndex.available(FullTextActivity.this)&&query.length()>0)search();}
        });
        list.setOnItemClickListener((p,v,pos,id)->openHit(hits.get(pos)));
        list.setOnItemLongClickListener((p,v,pos,id)->{ShareRecommendation.show(this,hits.get(pos).rec);return true;});
        if(FullTextIndex.available(this)) {refresh(false);if(query.length()>0)search();}
        else {status.setText("Для поиска без интернета один раз загрузите индекс всех КР.");update.setText("Загрузить индекс");submit.setEnabled(false);}
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putString("q",query.getText().toString());b.putInt("profile",filter.getSelectedItemPosition());}
    private boolean alive(){return !isFinishing()&&!isDestroyed();}
    private void refresh(boolean force){
        if(busy)return;busy=true;update.setEnabled(false);status.setText("Проверка и загрузка индекса…");
        FullTextIndex.WORK.execute(()->{
            String warning="";
            try{FullTextIndex.refresh(getApplicationContext(),force);}catch(Exception e){warning="Не удалось обновить индекс. ";}
            final String w=warning;
            runOnUiThread(()->{
                if(!alive())return;busy=false;update.setEnabled(true);
                boolean ready=FullTextIndex.available(this);submit.setEnabled(ready);update.setText(ready?"Обновить индекс":"Загрузить индекс");
                if(ready){if(query.length()>0)search(w);else coverage(w);}
                else status.setText(w+"Индекс пока недоступен. Повторите позже.");
            });
        });
    }
    private String coverageText(SQLiteDatabase db){
        int count=0,partial=0;
        try(Cursor c=db.rawQuery("SELECT id,page_count,text_pages FROM documents",null)){
            while(c.moveToNext())if(catalog.containsKey(c.getString(0))){if(c.getInt(2)>0)count++;if(c.getInt(2)<c.getInt(1))partial++;}
        }
        return "Тексты доступны: "+count+" из "+catalog.size()+" КР"+(partial>0?" • неполный текст: "+partial:"")+". ";
    }
    private void coverage(String prefix){
        FullTextIndex.WORK.execute(()->{String s;
            try(SQLiteDatabase db=FullTextIndex.open(this)){s=coverageText(db);}
            catch(Exception e){s="Индекс недоступен.";}
            final String t=s;runOnUiThread(()->{if(alive())status.setText(prefix+t);});
        });
    }
    private void search(){search("");}
    private void search(String prefix){
        if(!FullTextIndex.available(this))return;
        final String q=query.getText().toString().trim(), match=RussianSearch.match(q);
        int request=++generation;
        if(match.isEmpty()){hits.clear();list.setAdapter(null);coverage(prefix);return;}
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(query.getWindowToken(),0);
        final String group=filter.getSelectedItemPosition()==0?null:String.valueOf(filter.getSelectedItem());
        status.setText("Поиск…");
        FullTextIndex.WORK.execute(()->{
            ArrayList<Hit> found=new ArrayList<>();String message;
            try(SQLiteDatabase db=FullTextIndex.open(this)){
                String coverage=coverageText(db);
                try(Cursor c=db.rawQuery("SELECT pages.doc_id,pages.page,pages.body,documents.hash FROM pages JOIN documents ON documents.id=pages.doc_id WHERE pages MATCH ? ORDER BY pages.doc_id,pages.page",new String[]{match})){
                    while(c.moveToNext()){
                        Recommendation r=catalog.get(c.getString(0));
                        if(r==null||group!=null&&!profiles.get(r.id).contains(group))continue;
                        found.add(new Hit(r,c.getInt(1),RussianSearch.excerpt(c.getString(2),q),c.getString(3)));
                        if(found.size()>=300)break;
                    }
                }
                message=coverage+(found.size()>=300?"Первые 300 совпадений; уточните запрос.":"Найдено страниц: "+found.size());
            }catch(Exception e){message="Не удалось выполнить поиск. Попробуйте обновить индекс.";}
            final String m=message;
            runOnUiThread(()->{
                if(!alive()||request!=generation)return;
                hits.clear();hits.addAll(found);ArrayList<String> rows=new ArrayList<>();
                for(Hit h:hits)rows.add(h.rec.title+" • стр. "+(h.page+1)+"\n"+h.excerpt);
                list.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,rows));status.setText(prefix+m);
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
                if(matches) PdfManager.open(this,h.rec,h.page);
                else new AlertDialog.Builder(this).setTitle("PDF отличается от индекса").setMessage("Номер страницы может не соответствовать тексту. Открыть документ без перехода к совпадению?").setPositiveButton("Открыть",(d,w)->PdfManager.open(this,h.rec)).setNegativeButton("Отмена",null).show();
            });
        });
    }
}
