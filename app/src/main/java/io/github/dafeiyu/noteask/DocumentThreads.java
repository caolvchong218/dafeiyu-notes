package io.github.dafeiyu.noteask;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.List;

/** Pure rules for document isolation and temporary excerpt batches. */
final class DocumentThreads {
    static String title(String value) {
        return value == null || value.trim().isEmpty() ? "未关联文档" : Normalizer.normalize(value.trim(), Normalizer.Form.NFC);
    }
    static String key(String title) {
        try {
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(title(title).getBytes(StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder("conversation_");
            for(byte b:hash)out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            return out.toString();
        } catch(Exception e){throw new IllegalStateException(e);}
    }
    static boolean add(List<String> excerpts,String text) {
        String value=text==null?"":text.trim();
        if(value.isEmpty())return false;
        if(value.length()>50000)throw new IllegalArgumentException("这段选文太长，请缩短到五万字以内。");
        if(excerpts.contains(value))return false;
        if(excerpts.size()>=20)throw new IllegalArgumentException("一次最多暂存 20 段，请先发送。");
        int total=value.length();for(String s:excerpts)total+=s.length();
        if(total>80000)throw new IllegalArgumentException("暂存选文过长，请先发送已有内容。");
        excerpts.add(value);return true;
    }
    static String combine(List<String> excerpts,String draft) {
        StringBuilder out=new StringBuilder();int number=1;
        for(String text:excerpts){if(out.length()>0)out.append("\n\n");out.append("【选文 ").append(number++).append("】\n").append(text);}
        if(draft!=null&&!draft.trim().isEmpty()&&!excerpts.contains(draft.trim())){
            if(out.length()>0)out.append("\n\n");out.append(draft.trim());
        }
        return out.toString();
    }
}
