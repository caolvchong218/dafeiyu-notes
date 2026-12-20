package io.github.dafeiyu.noteask;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import org.json.JSONArray;
import java.io.File;
import java.util.ArrayList;

final class CurrentDocument {
    static final class Candidate{Uri uri;String name;long modified,size;String digest="";File local;}
    static Candidate migrated(Context c,String title){
        if(BuildConfig.NOTES_EDITION||BuildConfig.PHONE_EDITION||ProfileIntake.user()!=0||!ReadingBridge.installed(c,ReadingBridge.NOTES))return null;
        try{
            Uri provider=Uri.parse("content://"+ReadingBridge.NOTES+".original");
            var result=c.getContentResolver().call(provider,"match",title,null);if(result==null)return null;
            String ticket=result.getString("ticket",""),hash=result.getString("hash","");
            if(!ticket.matches("[0-9a-f-]{36}")||!hash.matches("[a-f0-9]{64}"))return null;
            Candidate f=new Candidate();f.uri=provider.buildUpon().appendPath(ticket).build();
            f.name=expectedName(title);f.digest=hash;f.size=result.getLong("length");f.modified=result.getLong("modified");
            return f;
        }catch(Exception ignored){return null;}
    }
    static String expectedName(String title){return title.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")?title:title+".pdf";}
    static void remember(Context c,Attachment a){if(a.sourceUri.isEmpty())return;try{c.getSharedPreferences("document_cache",0).edit().putString(a.sourceUri,a.json().toString()).apply();}catch(Exception ignored){}}
    static Candidate find(Context c,String title)throws Exception{
        String tree=new Config(c).p.getString("libraryTree","");ArrayList<Candidate> found=new ArrayList<>();
        received(c,expectedName(title),found);
        if(!tree.isEmpty()){
            ArrayList<Candidate> folderMatches=new ArrayList<>();
            try{Uri root=Uri.parse(tree);search(c,root,DocumentsContract.getTreeDocumentId(root),expectedName(title),0,folderMatches,new int[]{0});found.addAll(folderMatches);}
            catch(SecurityException|IllegalStateException e){if(found.isEmpty())throw e;}
        }
        if(found.isEmpty()){
            Candidate original=migrated(c,title);if(original!=null)return original;
            if(tree.isEmpty())throw new IllegalArgumentException("未匹配到原件。可选择文件，或在设置中关联 PDF 文件夹。");
        }
        if(found.size()>1)throw new IllegalArgumentException("存在多份同名 PDF，请用「文件」明确选择本次需要的原件。");
        if(found.isEmpty())throw new IllegalArgumentException("已识别「"+title+"」，但授权文件夹中没有同名原 PDF。可点「文件」选择；不会猜测或使用其他文件。");
        return found.get(0);
    }
    private static void received(Context c,String expected,ArrayList<Candidate> found)throws Exception{
        var jobs=ManualInboxStore.jobs(c);var hashes=new java.util.HashSet<String>();File base=new File(c.getFilesDir(),"inbox").getCanonicalFile();
        for(int i=0;i<jobs.length();i++){var job=jobs.getJSONObject(i);
            if(!expected.equals(job.optString("name"))||!java.util.Set.of("handed","confirmed","duplicate").contains(job.optString("state")))continue;
            File file=new File(job.optString("path")).getCanonicalFile();String hash=job.optString("hash");
            if(!file.isFile()||file.getParentFile()==null||!base.equals(file.getParentFile().getParentFile())||hash.isEmpty()||!hashes.add(hash))continue;
            Candidate f=new Candidate();f.uri=androidx.core.content.FileProvider.getUriForFile(c,c.getPackageName()+".inbox",file);f.name=file.getName();f.modified=file.lastModified();f.size=file.length();f.local=file;f.digest=hash;found.add(f);
        }
    }
    static boolean hasReceivedCandidate(Context c,String title){
        try{return hasReceivedCandidate(ManualInboxStore.jobs(c),title);}catch(Exception ignored){return false;}
    }
    // A cheap index check; the IO path above still validates the actual file and rejects ambiguity.
    static boolean hasReceivedCandidate(JSONArray jobs,String title){
        if(title==null||title.isEmpty())return false;
        String expected=expectedName(title);
        for(int i=0;i<jobs.length();i++){var job=jobs.optJSONObject(i);if(job==null)continue;
            if(expected.equals(job.optString("name"))&&java.util.Set.of("handed","confirmed","duplicate").contains(job.optString("state"))
                &&!job.optString("hash").isEmpty()&&!job.optString("path").isEmpty())return true;
        }
        return false;
    }
    private static void search(Context c,Uri tree,String parent,String expected,int depth,ArrayList<Candidate> found,int[] visited)throws Exception{
        String[] columns={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_LAST_MODIFIED,DocumentsContract.Document.COLUMN_SIZE};
        ArrayList<String> dirs=new ArrayList<>();
        try(Cursor cursor=c.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(tree,parent),columns,null,null,null)){
            if(cursor==null)throw new IllegalStateException("无法读取已授权文件夹，请重新授权。");
            while(cursor.moveToNext()){
                if(++visited[0]>5000)throw new IllegalArgumentException("文件夹文件过多，请选择更具体的 PDF 文件夹。");
                String id=cursor.getString(0),name=cursor.getString(1),mime=cursor.getString(2);
                if(DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)){if(depth<2)dirs.add(id);continue;}
                if(expected.equals(name)){Candidate f=new Candidate();f.uri=DocumentsContract.buildDocumentUriUsingTree(tree,id);f.name=name;f.modified=cursor.getLong(3);f.size=cursor.getLong(4);found.add(f);}
            }
        }
        for(String dir:dirs)search(c,tree,dir,expected,depth+1,found,visited);
    }
    static Attachment load(Context c,Candidate f)throws Exception{
        String cached=c.getSharedPreferences("document_cache",0).getString(f.uri.toString(),"");
        if(!cached.isEmpty()&&f.modified>0){try{Attachment a=Attachment.from(new org.json.JSONObject(cached));if(a.sourceModified==f.modified&&a.size==f.size&&new File(a.path).isFile())return a;}catch(Exception ignored){}}
        Attachment a=Attachment.importUri(c,f.uri);a.sourceUri=f.uri.toString();a.sourceModified=f.modified;remember(c,a);return a;
    }
    static boolean present(JSONArray history,ArrayList<Attachment> pending,Attachment candidate)throws Exception{
        for(Attachment a:pending)if(same(a,candidate))return true;
        for(int i=0;i<history.length();i++)for(Attachment a:Attachment.readList(history.getJSONObject(i).optJSONArray("attachments")))if(same(a,candidate))return true;
        return false;
    }
    private static boolean same(Attachment a,Attachment b){return !a.sourceUri.isEmpty()&&a.sourceUri.equals(b.sourceUri)&&a.sourceModified==b.sourceModified&&a.size==b.size&&a.path.equals(b.path);}
}
