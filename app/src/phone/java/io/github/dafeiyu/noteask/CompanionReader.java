package io.github.dafeiyu.noteask;

// Keep the optional phone build independent of the tablet PDF engine and local OCR models.
final class CompanionReader {
    static void warm(Session session){
        if(new Config(session.context).p.getBoolean("autoDocument",false)&&!"未关联文档".equals(session.documentTitle))
            session.attachCurrentDocument(session.documentTitle,true);
    }
    static void release(){}
    static ReadingPlan.Factory factory(Session s,String selection){return null;}
}
