package ru.krmonitor.app;
import java.util.*;

public final class NotificationPolicyTest {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        String cardio="Кардиология",lung="Пульмонология",surgery="Хирургия";
        Set<String> cardiology=Collections.singleton(cardio);
        NotificationPolicy all=new NotificationPolicy(null,null,false);
        check(all.matches(false,Collections.emptySet()),"default unchanged all");
        NotificationPolicy favorites=new NotificationPolicy(NotificationPolicy.SELECTED,Collections.emptySet(),true);
        check(favorites.matches(true,Collections.emptySet()),"favorite");
        check(!favorites.matches(false,cardiology),"unselected not favorite");
        NotificationPolicy profile=new NotificationPolicy(NotificationPolicy.SELECTED,Arrays.asList(cardio,"invalid"),false);
        check(profile.profiles.size()==1,"invalid profile excluded");
        check(profile.matches(false,Arrays.asList(cardio,lung)),"match any profile");
        check(!profile.matches(true,Collections.singleton(lung)),"unselected favorite excluded");
        NotificationPolicy union=new NotificationPolicy(NotificationPolicy.SELECTED,cardiology,true);
        check(union.matches(true,Collections.singleton(lung))&&union.matches(false,cardiology),"union");
        check(!union.matches(false,Collections.singleton(lung)),"unrelated excluded");
        check(!new NotificationPolicy(NotificationPolicy.OFF,cardiology,true).matches(true,cardiology),"off");
        check(!new NotificationPolicy(NotificationPolicy.SELECTED,Collections.emptySet(),false).valid(),"empty scope rejected");
        Recommendation r=new Recommendation("123","123_2","Инфаркт миокарда","KR123_2.pdf","I21");
        Set<String> replaced=NotificationPolicy.effectiveGroups(r,"REPLACE",Collections.singleton(surgery));
        check(replaced.equals(Collections.singleton(surgery)),"custom replace");
        Set<String> added=NotificationPolicy.effectiveGroups(r,"ADD",Collections.singleton(surgery));
        check(added.contains(cardio)&&added.contains(surgery),"custom add");
        check(NotificationPolicy.effectiveGroups(r,"REPLACE",Collections.singleton("invalid")).contains(cardio),"invalid replace fallback");
        System.out.println("NotificationPolicyTest OK");
    }
}
