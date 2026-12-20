package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import java.util.regex.Pattern;

/** A local directory of validated JM numbers. A missing chapter is only a position, not a job. */
final class JmSeries {
    static final String PREF="jm_directory_v2";
    static final int MANUAL=0, REQUESTED=1, AUTO=2;
    static final int MAX_INITIAL=5,DEFAULT_INITIAL=2;
    static int count(int n){return Math.max(1,Math.min(MAX_INITIAL,n));}
    static int initialCount(Context c){return count(prefs(c).getInt("initialChapters",DEFAULT_INITIAL));}
    static void configure(Context c,int n,boolean enable){
        prefs(c).edit().putInt("initialChapters",count(n)).putBoolean("preload",enable).apply();
    }
    private static final Pattern ID=Pattern.compile("[1-9][0-9]{0,11}");
    final String owner;
    final List<String> ids;
    JmSeries(String root,List<String> ordered){
        if(root==null||!ID.matcher(root).matches()||ordered==null||ordered.isEmpty()||ordered.size()>5000)throw new IllegalArgumentException();
        var seen=new LinkedHashSet<String>();
        for(String s:ordered)if(s==null||!ID.matcher(s).matches()||!seen.add(s))throw new IllegalArgumentException();
        owner=root;ids=Collections.unmodifiableList(new ArrayList<>(seen));
    }
    static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREF,0);}
    int index(String chapter){return ids.indexOf(chapter);}
    String adjacent(String chapter,int step){
        int index=index(chapter),n=index+step;
        return index<0||n<0||n>=ids.size()?"":ids.get(n);
    }
    List<String> initialExtras(String selected,int kind,int initial){
        if(kind!=MANUAL||!owner.equals(selected)||index(selected)!=0)return Collections.emptyList();
        return ids.subList(1,Math.min(count(initial),ids.size()));
    }
    void queueInitial(Context c,String selected,int kind){
        for(String id:initialExtras(selected,kind,initialCount(c)))enqueueMissing(c,id);
    }
    String preload(String current,int zeroBasedPage,int pageCount,boolean enabled){
        if(!enabled||zeroBasedPage<0||zeroBasedPage>=pageCount||pageCount<1)return "";
        return adjacent(current,1);
    }
    static String join(List<String> ids){return String.join(",",ids);}
    static JmSeries decode(String owner,String data){
        if(data==null||data.isEmpty()||data.length()>66000)return null;
        try{return new JmSeries(owner,Arrays.asList(data.split(",",-1)));}
        catch(IllegalArgumentException ignored){return null;}
    }
    void store(Context c){
        if(ids.size()<2)return;
        var pref=prefs(c);
        String key="directory."+owner,value=join(ids);
        if(value.equals(pref.getString(key,"")))return;
        var update=pref.edit().putString(key,value);
        for(String member:ids)update.putString("series."+member,owner);
        update.apply();
    }
    static JmSeries read(Context c,String chapter){
        if(chapter==null||!ID.matcher(chapter).matches())return null;
        var p=prefs(c);String root=p.getString("series."+chapter,"");
        if(root.isEmpty())return null;
        JmSeries series=decode(root,p.getString("directory."+root,""));
        return series!=null&&series.index(chapter)>=0&&series.ids.size()>1?series:null;
    }
    static boolean auto(Context c){return prefs(c).getBoolean("preload",true);}
    static boolean ready(Context c,String chapter){
        if(chapter==null||!ID.matcher(chapter).matches())return false;
        var f=JmQueue.pdf(c,chapter);return f.isFile()&&f.length()>=64;
    }
    static void offer(Context c,String id){
        if(auto(c))enqueueMissing(c,id);
    }
    private static void enqueueMissing(Context c,String id){
        if(id.isEmpty()||ready(c,id))return;
        if(c.getFilesDir().getUsableSpace()<350L*1024*1024)return;
        JmQueue.chapter(c,id,true);
    }
    private JmSeries(){throw new AssertionError();}
}
