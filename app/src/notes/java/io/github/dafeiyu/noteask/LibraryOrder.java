package io.github.dafeiyu.noteask;

import java.util.HashMap;
import java.util.Map;

/** One ordering for files and directories. A folder inherits recency from every live descendant. */
final class LibraryOrder {
    static final int MODIFIED=0,READ=1,TITLE=2,CREATED=3,TRASH=4;
    static final class Entry {
        final String name,key;
        long read,modified,created,trash;
        int count;
        Entry(String name,String key){this.name=name;this.key=key;}
        long time(int mode){
            return mode==READ?read:mode==CREATED?created:mode==TRASH?trash:modified;
        }
        void include(long opened,long changed,long added){
            count++;read=Math.max(read,opened);modified=Math.max(modified,changed);created=Math.max(created,added);
        }
    }
    private final Map<String,Entry> files=new HashMap<>(),dirs=new HashMap<>();
    Entry folder(String path){
        return dirs.computeIfAbsent(path,p->new Entry(p.substring(p.lastIndexOf('/')+1),p));
    }
    Entry document(String id){return files.get(id);}
    void add(String id,String name,String folder,long read,long modified,long created,long trash){
        Entry file=new Entry(name,id);file.trash=trash;
        file.include(read,modified,created);files.put(id,file);
        if(trash!=0)return;
        for(String p=folder;!p.isEmpty();){
            folder(p).include(read,modified,created);
            int slash=p.lastIndexOf('/');
            if(slash<0)break;
            p=p.substring(0,slash);
        }
    }
    static int compare(Entry a,Entry b,int mode){
        int n=mode==TITLE?0:Long.compare(b.time(mode),a.time(mode));
        if(n==0&&mode==READ)n=Long.compare(b.created,a.created);
        if(n==0)n=a.name.compareToIgnoreCase(b.name);
        return n==0?a.key.compareTo(b.key):n;
    }
}
