package ru.krmonitor.app;

import java.util.*;

/** Immutable local notification preferences; never filters the catalog itself. */
final class NotificationPolicy {
    static final String ALL="ALL", SELECTED="SELECTED", OFF="OFF";
    final String mode;
    final Set<String> profiles;
    final boolean favorites;

    NotificationPolicy(String mode,Collection<String> profiles,boolean favorites){
        this.mode=SELECTED.equals(mode)||OFF.equals(mode)?mode:ALL;
        LinkedHashSet<String> clean=new LinkedHashSet<>();
        if(profiles!=null)for(String profile:profiles)
            if(ProfileClassifier.PROFILES.contains(profile))clean.add(profile);
        this.profiles=Collections.unmodifiableSet(clean);
        this.favorites=favorites;
    }
    boolean matches(boolean favorite,Collection<String> groups){
        if(ALL.equals(mode))return true;
        if(OFF.equals(mode))return false;
        if(favorites&&favorite)return true;
        if(groups!=null)for(String profile:groups)if(profiles.contains(profile))return true;
        return false;
    }
    boolean valid(){return !SELECTED.equals(mode)||favorites||!profiles.isEmpty();}
    static Set<String> effectiveGroups(Recommendation r,String ruleMode,Collection<String> custom){
        LinkedHashSet<String> groups=new LinkedHashSet<>(ProfileClassifier.groupsFor(r));
        LinkedHashSet<String> valid=new LinkedHashSet<>();
        if(custom!=null)for(String p:custom)if(ProfileClassifier.PROFILES.contains(p))valid.add(p);
        if("REPLACE".equals(ruleMode)&&!valid.isEmpty())return valid;
        groups.addAll(valid);
        return groups;
    }
    String summary(){
        if(ALL.equals(mode))return "Все КР";
        if(OFF.equals(mode))return "Выключены";
        if(profiles.isEmpty()&&favorites)return "Только избранные КР";
        return "Профилей: "+profiles.size()+(favorites?" + избранное":"");
    }
}
