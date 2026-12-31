package ru.krmonitor.app;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Local notification scope, independent of the catalog, PDF syncing and history. */
public final class NotificationSettingsActivity extends Activity {
    private static final int BLUE=Color.rgb(24,105,235), DARK=Color.rgb(22,35,58), MUTED=Color.rgb(91,108,132);
    private RadioGroup mode;
    private LinearLayout details;
    private CheckBox favorite;
    private final Map<String,CheckBox> profiles=new LinkedHashMap<>();
    private int allId,selectedId,offId;
    private TextView systemWarning;
    private Button systemSettings,save;
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;
    }
    private RadioButton radio(String label,int id){
        RadioButton r=new RadioButton(this);r.setId(id);r.setText(label);r.setTextSize(15);
        r.setTextColor(DARK);r.setMinHeight(dp(48));r.setButtonTintList(ColorStateList.valueOf(BLUE));
        return r;
    }
    private CheckBox check(String label,boolean checked){
        CheckBox b=new CheckBox(this);b.setText(label);b.setTextSize(15);b.setTextColor(DARK);
        b.setMinHeight(dp(44));b.setButtonTintList(ColorStateList.valueOf(BLUE));
        b.setChecked(checked);return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.rgb(38,72,115));
        NotificationPolicy initial=state==null?NotificationPreferences.read(this):
                new NotificationPolicy(state.getString("mode"),state.getStringArrayList("profiles"),state.getBoolean("favorite"));
        allId=View.generateViewId();selectedId=View.generateViewId();offId=View.generateViewId();
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(247,249,252));root.setPadding(dp(14),dp(8),dp(14),dp(8));
        if(Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(dp(14)+bars.left,dp(8)+bars.top,dp(14)+bars.right,dp(8)+bars.bottom);return insets;
        });
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        Button back=new Button(this);back.setText("‹");back.setContentDescription("Назад без сохранения");back.setOnClickListener(v->finish());
        header.addView(back,new LinearLayout.LayoutParams(dp(54),dp(48)));
        TextView head=text("Уведомления КР",20,DARK);head.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        header.addView(head,new LinearLayout.LayoutParams(0,-2,1));root.addView(header);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(4),dp(4),dp(4),dp(12));scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        TextView desc=text("Выберите, о каких новых и обновлённых КР получать уведомления. Каталог и проверка обновлений останутся полными.",14,MUTED);
        desc.setPadding(0,0,0,dp(8));body.addView(desc);
        mode=new RadioGroup(this);mode.setOrientation(RadioGroup.VERTICAL);
        mode.addView(radio("Все рекомендации",allId));
        mode.addView(radio("Выбранные профили и избранное",selectedId));
        mode.addView(radio("Не присылать уведомления",offId));body.addView(mode);
        details=new LinearLayout(this);details.setOrientation(LinearLayout.VERTICAL);details.setPadding(dp(8),dp(4),0,dp(8));
        favorite=check("Избранные КР",initial.favorites);details.addView(favorite);
        TextView profilesTitle=text("Специальности",16,DARK);profilesTitle.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        profilesTitle.setPadding(0,dp(10),0,dp(3));details.addView(profilesTitle);
        for(String profile:ProfileClassifier.PROFILES){
            CheckBox box=check(profile,initial.profiles.contains(profile));profiles.put(profile,box);details.addView(box);
        }
        body.addView(details);
        systemWarning=text("Уведомления приложения отключены в настройках Android.",14,Color.rgb(139,76,15));body.addView(systemWarning);
        systemSettings=new Button(this);systemSettings.setText("Настройки Android");systemSettings.setAllCaps(false);
        systemSettings.setOnClickListener(v->{
            Intent i=new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName());
            try{startActivity(i);}catch(ActivityNotFoundException ignored){}
        });body.addView(systemSettings);
        save=new Button(this);save.setText("Сохранить");save.setAllCaps(false);save.setTextSize(16);
        save.setBackgroundTintList(ColorStateList.valueOf(BLUE));save.setTextColor(Color.WHITE);
        root.addView(save,new LinearLayout.LayoutParams(-1,-2));setContentView(root);
        mode.setOnCheckedChangeListener((g,id)->update());
        mode.check(NotificationPolicy.SELECTED.equals(initial.mode)?selectedId:NotificationPolicy.OFF.equals(initial.mode)?offId:allId);
        save.setOnClickListener(v->{
            NotificationPolicy p=selection();
            if(!p.valid()){Toast.makeText(this,"Выберите хотя бы один профиль или избранные КР",Toast.LENGTH_LONG).show();return;}
            NotificationPreferences.save(this,p);
            if(NotificationPolicy.OFF.equals(p.mode)){
                NotificationManager nm=getSystemService(NotificationManager.class);if(nm!=null)nm.cancel(1001);
            }
            finish();
        });
        update();
    }
    private NotificationPolicy selection(){
        String value=mode.getCheckedRadioButtonId()==selectedId?NotificationPolicy.SELECTED:
                mode.getCheckedRadioButtonId()==offId?NotificationPolicy.OFF:NotificationPolicy.ALL;
        List<String> selected=new ArrayList<>();
        for(Map.Entry<String,CheckBox> row:profiles.entrySet())if(row.getValue().isChecked())selected.add(row.getKey());
        return new NotificationPolicy(value,selected,favorite.isChecked());
    }
    private void update(){
        if(mode==null||details==null)return;
        details.setVisibility(mode.getCheckedRadioButtonId()==selectedId?View.VISIBLE:View.GONE);
        NotificationManager nm=getSystemService(NotificationManager.class);
        NotificationChannel channel=nm==null?null:nm.getNotificationChannel("updates");
        boolean blocked=nm!=null&&(!nm.areNotificationsEnabled()||(channel!=null&&channel.getImportance()==NotificationManager.IMPORTANCE_NONE));
        systemWarning.setVisibility(blocked&&mode.getCheckedRadioButtonId()!=offId?View.VISIBLE:View.GONE);
        systemSettings.setVisibility(systemWarning.getVisibility());
    }
    @Override protected void onResume(){super.onResume();update();}
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        NotificationPolicy p=selection();out.putString("mode",p.mode);
        out.putStringArrayList("profiles",new ArrayList<>(p.profiles));out.putBoolean("favorite",p.favorites);
    }
}
