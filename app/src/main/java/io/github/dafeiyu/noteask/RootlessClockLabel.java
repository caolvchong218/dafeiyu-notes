package io.github.dafeiyu.noteask;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Exact same-day QQ clock labels; never extracts a time from surrounding message text. */
final class RootlessClockLabel {
    private static final String SPACE="[ \\t\\u00a0\\u3000]*";
    private static final Pattern CLOCK=Pattern.compile(SPACE+"(?:今天"+SPACE+")?"
        +"(凌晨|上午|中午|下午|晚上)?"+SPACE+"([0-9]{1,2}):([0-9]{2})"+SPACE);

    private RootlessClockLabel(){ }

    static boolean matches(String label,long notificationTime,long now,TimeZone zone){
        if(label==null||zone==null)return false;
        Matcher match=CLOCK.matcher(label);
        if(!match.matches())return false;
        int hour=Integer.parseInt(match.group(2));
        int minute=Integer.parseInt(match.group(3));
        if(minute>59)return false;
        String period=match.group(1);
        if(period==null){
            if(hour>23)return false;
        }else{
            // Explicit periods use a 12-hour clock; QQ can show midnight as 凌晨0:mm.
            if(hour==0){if(!"凌晨".equals(period))return false;}
            else if(hour>12)return false;
            hour%=12;
            if("中午".equals(period)||"下午".equals(period)||"晚上".equals(period))hour+=12;
        }
        Calendar notification=Calendar.getInstance(zone,Locale.ROOT);
        notification.setTimeInMillis(notificationTime);
        Calendar current=Calendar.getInstance(zone,Locale.ROOT);
        current.setTimeInMillis(now);
        return notification.get(Calendar.ERA)==current.get(Calendar.ERA)
            &&notification.get(Calendar.YEAR)==current.get(Calendar.YEAR)
            &&notification.get(Calendar.DAY_OF_YEAR)==current.get(Calendar.DAY_OF_YEAR)
            &&notification.get(Calendar.HOUR_OF_DAY)==hour
            &&notification.get(Calendar.MINUTE)==minute;
    }
}
