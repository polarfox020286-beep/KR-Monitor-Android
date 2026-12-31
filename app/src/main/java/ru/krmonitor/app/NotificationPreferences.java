package ru.krmonitor.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;

final class NotificationPreferences {
    private static final String MODE="notify_scope_mode", PROFILES="notify_scope_profiles", FAVORITES="notify_scope_favorites";
    static NotificationPolicy read(Context c){
        SharedPreferences p=c.getSharedPreferences("prefs",Context.MODE_PRIVATE);
        return new NotificationPolicy(p.getString(MODE,NotificationPolicy.ALL),
                p.getStringSet(PROFILES,Collections.emptySet()),p.getBoolean(FAVORITES,false));
    }
    static void save(Context c,NotificationPolicy policy){
        if(!policy.valid())throw new IllegalArgumentException("Select at least one source");
        c.getSharedPreferences("prefs",Context.MODE_PRIVATE).edit()
                .putString(MODE,policy.mode)
                .putStringSet(PROFILES,new LinkedHashSet<>(policy.profiles))
                .putBoolean(FAVORITES,policy.favorites).apply();
    }
    static boolean matches(NotificationPolicy policy,Recommendation r,Set<String> favorites,Map<String,DbHelper.ProfileRule> rules){
        DbHelper.ProfileRule rule=rules.get(r.baseId);
        return policy.matches(favorites.contains(r.baseId),
                NotificationPolicy.effectiveGroups(r,rule==null?null:rule.mode,rule==null?null:rule.profiles));
    }
}
