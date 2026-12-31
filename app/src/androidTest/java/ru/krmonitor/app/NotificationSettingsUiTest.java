package ru.krmonitor.app;

import static org.junit.Assert.*;
import android.content.Context;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.*;

@RunWith(AndroidJUnit4.class)
public class NotificationSettingsUiTest {
    private static TextView find(View v,String label){
        if(v instanceof TextView && label.contentEquals(((TextView)v).getText()))return (TextView)v;
        if(v instanceof ViewGroup){ViewGroup group=(ViewGroup)v;for(int i=0;i<group.getChildCount();i++){
            TextView found=find(group.getChildAt(i),label);if(found!=null)return found;
        }}
        return null;
    }
    private static TextView get(NotificationSettingsActivity a,String label){
        TextView v=find(a.getWindow().getDecorView(),label);assertNotNull(label,v);return v;
    }
    @Test public void filterSelectionRotationAndPersistence(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        NotificationPolicy before=NotificationPreferences.read(c);
        NotificationPreferences.save(c,new NotificationPolicy(NotificationPolicy.ALL,Collections.emptySet(),false));
        try{
            try(ActivityScenario<NotificationSettingsActivity> scenario=ActivityScenario.launch(NotificationSettingsActivity.class)){
                scenario.onActivity(a->{
                    assertTrue(((RadioButton)get(a,"Все рекомендации")).isChecked());
                    get(a,"Выбранные профили и избранное").performClick();
                    ((CheckBox)get(a,"Избранные КР")).setChecked(true);
                    ((CheckBox)get(a,"Кардиология")).setChecked(true);
                    assertEquals(NotificationPolicy.ALL,NotificationPreferences.read(c).mode);
                });
                scenario.recreate();
                scenario.onActivity(a->{
                    assertTrue(((RadioButton)get(a,"Выбранные профили и избранное")).isChecked());
                    assertTrue(((CheckBox)get(a,"Избранные КР")).isChecked());
                    assertTrue(((CheckBox)get(a,"Кардиология")).isChecked());
                    TextView save=get(a,"Сохранить");
                    assertTrue(save.isShown());
                    android.graphics.Rect rect=new android.graphics.Rect();
                    assertTrue("Save button visible",save.getGlobalVisibleRect(rect));
                    assertEquals("Save button not clipped",save.getHeight(),rect.height());
                    save.performClick();
                });
            }
            NotificationPolicy chosen=NotificationPreferences.read(c);
            assertEquals(NotificationPolicy.SELECTED,chosen.mode);
            assertTrue(chosen.favorites);assertEquals(Collections.singleton("Кардиология"),chosen.profiles);
            assertTrue(chosen.matches(true,Collections.singleton("Пульмонология")));
            assertTrue(chosen.matches(false,Collections.singleton("Кардиология")));
            assertFalse(chosen.matches(false,Collections.singleton("Пульмонология")));
            try(ActivityScenario<NotificationSettingsActivity> scenario=ActivityScenario.launch(NotificationSettingsActivity.class)){
                scenario.onActivity(a->{
                    get(a,"Не присылать уведомления").performClick();
                    get(a,"Сохранить").performClick();
                });
            }
            assertEquals(NotificationPolicy.OFF,NotificationPreferences.read(c).mode);
            assertFalse(NotificationPreferences.read(c).matches(true,Collections.singleton("Кардиология")));
        }finally{NotificationPreferences.save(c,before);}
    }
}
