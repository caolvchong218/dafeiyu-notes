package io.github.dafeiyu.noteask;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import org.junit.Test;
import static org.junit.Assert.*;

public class RootlessClockLabelTest {
    private static final TimeZone SHANGHAI=TimeZone.getTimeZone("Asia/Shanghai");

    private static long time(TimeZone zone,int day,int hour,int minute,int second){
        Calendar calendar=Calendar.getInstance(zone,Locale.ROOT);
        calendar.clear();
        calendar.set(2026,Calendar.DECEMBER,day,hour,minute,second);
        return calendar.getTimeInMillis();
    }
    private static long time(int day,int hour,int minute){return time(SHANGHAI,day,hour,minute,0);}

    @Test public void actualMorningLabelMatchesTheNotificationMinute(){
        long notification=time(SHANGHAI,12,11,37,49);
        long now=time(12,13,20);
        assertTrue(RootlessClockLabel.matches("上午11:37",notification,now,SHANGHAI));
        assertTrue(RootlessClockLabel.matches("今天 上午11:37",notification,now,SHANGHAI));
        assertTrue(RootlessClockLabel.matches("今天11:37",notification,now,SHANGHAI));
        assertTrue(RootlessClockLabel.matches("  上午11:37  ",notification,now,SHANGHAI));
        assertFalse(RootlessClockLabel.matches("下午11:37",notification,now,SHANGHAI));
    }

    @Test public void afternoonAndEveningConvertToTwentyFourHourTime(){
        assertTrue(RootlessClockLabel.matches("下午1:07",time(12,13,7),time(12,14,0),SHANGHAI));
        assertTrue(RootlessClockLabel.matches("今天下午01:07",time(12,13,7),time(12,14,0),SHANGHAI));
        assertTrue(RootlessClockLabel.matches("晚上9:08",time(12,21,8),time(12,22,0),SHANGHAI));
        assertFalse(RootlessClockLabel.matches("上午1:07",time(12,13,7),time(12,14,0),SHANGHAI));
    }

    @Test public void noonTwelveStaysTwelveAndMidnightTwelveBecomesZero(){
        assertTrue(RootlessClockLabel.matches("中午12:00",time(12,12,0),time(12,13,0),SHANGHAI));
        assertTrue(RootlessClockLabel.matches("下午12:00",time(12,12,0),time(12,13,0),SHANGHAI));
        assertFalse(RootlessClockLabel.matches("中午12:00",time(12,0,0),time(12,13,0),SHANGHAI));
        assertTrue(RootlessClockLabel.matches("凌晨12:05",time(12,0,5),time(12,2,0),SHANGHAI));
        assertTrue(RootlessClockLabel.matches("凌晨0:05",time(12,0,5),time(12,2,0),SHANGHAI));
        assertTrue(RootlessClockLabel.matches("凌晨3:09",time(12,3,9),time(12,5,0),SHANGHAI));
    }

    @Test public void unqualifiedClockLabelsUseTwentyFourHourTime(){
        assertTrue(RootlessClockLabel.matches("23:59",time(12,23,59),time(12,23,59),SHANGHAI));
        assertTrue(RootlessClockLabel.matches("今天 0:05",time(12,0,5),time(12,2,0),SHANGHAI));
        assertTrue(RootlessClockLabel.matches("09:08",time(12,9,8),time(12,10,0),SHANGHAI));
        assertFalse(RootlessClockLabel.matches("9:08",time(12,21,8),time(12,22,0),SHANGHAI));
    }

    @Test public void eitherAdjacentMinuteOrAnHourDifferenceIsRejected(){
        long notification=time(12,11,37),now=time(12,12,0);
        assertFalse(RootlessClockLabel.matches("上午11:36",notification,now,SHANGHAI));
        assertFalse(RootlessClockLabel.matches("上午11:38",notification,now,SHANGHAI));
        assertFalse(RootlessClockLabel.matches("上午10:37",notification,now,SHANGHAI));
        assertTrue(RootlessClockLabel.matches("上午11:37",notification,now,SHANGHAI));
    }

    @Test public void notificationMustBelongToTheCurrentLocalDate(){
        assertFalse(RootlessClockLabel.matches("23:59",time(11,23,59),time(12,0,0),SHANGHAI));
        assertFalse(RootlessClockLabel.matches("11:37",time(11,11,37),time(12,11,37),SHANGHAI));
        assertFalse(RootlessClockLabel.matches("11:37",time(13,11,37),time(12,11,37),SHANGHAI));
        Calendar priorYear=Calendar.getInstance(SHANGHAI,Locale.ROOT);
        priorYear.setTimeInMillis(time(12,11,37));
        priorYear.add(Calendar.YEAR,-1);
        assertFalse(RootlessClockLabel.matches("11:37",priorYear.getTimeInMillis(),time(12,11,37),SHANGHAI));
    }

    @Test public void suppliedTimeZoneControlsDateAndHourMatching(){
        TimeZone utc=TimeZone.getTimeZone("UTC");
        long notification=time(12,0,5),now=time(12,1,0);
        assertTrue(RootlessClockLabel.matches("0:05",notification,now,SHANGHAI));
        assertTrue(RootlessClockLabel.matches("16:05",notification,now,utc));
        assertFalse(RootlessClockLabel.matches("0:05",notification,now,utc));
        long beforeLocalMidnight=time(11,23,59),afterLocalMidnight=time(12,0,1);
        assertFalse(RootlessClockLabel.matches("23:59",beforeLocalMidnight,afterLocalMidnight,SHANGHAI));
        assertTrue(RootlessClockLabel.matches("15:59",beforeLocalMidnight,afterLocalMidnight,utc));
    }

    @Test public void datesYesterdayAndSurroundingMessageTextAreRejected(){
        long notification=time(12,11,37),now=time(12,12,0);
        for(String label:new String[]{"昨天上午11:37","昨天 11:37","明天11:37","12月12日 11:37",
                "2026-12-12 11:37","刚刚 上午11:37","上午11:37 已读","文件 上午11:37 文件",
                "今天今天11:37","星期六 11:37","上午11:37\n消息","上午11:37\n"})
            assertFalse(label,RootlessClockLabel.matches(label,notification,now,SHANGHAI));
    }

    @Test public void invalidClockSyntaxAndOutOfRangeValuesAreRejected(){
        long notification=time(12,11,37),now=time(12,12,0);
        for(String label:new String[]{""," ","11","11:7","11:037","111:37","24:00","11:60",
                "-1:37","上午13:37","下午0:37","中午0:00","上午00:37","上午 11 :37",
                "上午11: 37","上午11:37:00","上午11：37","AM11:37","今天上午下午11:37"})
            assertFalse(label,RootlessClockLabel.matches(label,notification,now,SHANGHAI));
        assertFalse(RootlessClockLabel.matches(null,notification,now,SHANGHAI));
        assertFalse(RootlessClockLabel.matches("11:37",notification,now,null));
    }
}
