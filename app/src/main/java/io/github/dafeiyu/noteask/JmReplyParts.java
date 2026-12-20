package io.github.dafeiyu.noteask;

import java.util.ArrayList;
import java.util.List;

/** Fit QQ's text confirmation view without losing the end of a search result. */
final class JmReplyParts {
    private static final int LIMIT=350;
    private JmReplyParts(){}

    static List<String> split(String message){
        if(message.length()<=LIMIT || !(message.startsWith("搜索结果 · 第 ") ||
                message.startsWith("模糊搜索 · 第 ") || message.startsWith("B 站搜索 · 第 ")))
            return List.of(message);
        int first=message.indexOf('\n'),last=message.lastIndexOf('\n');
        if(first<0||first>=last)return List.of(message);
        String head=message.substring(0,first),footer=message.substring(last);
        int budget=LIMIT-head.length()-footer.length()-12;
        if(budget<100||message.length()>4608)
            return List.of("这批标题长度异常，请在资源中心查看完整列表。");
        List<String> pages=new ArrayList<>();
        StringBuilder current=new StringBuilder();
        for(String row:message.substring(first+1,last).split("\n")){
            if(current.length()>0&&current.length()+1+row.length()>budget){
                pages.add(current.toString());
                current.setLength(0);
            }
            // Only a single oversized title can cross a message boundary.
            while(row.length()>budget){
                int cut=Character.isHighSurrogate(row.charAt(budget-1))?budget-1:budget;
                pages.add(row.substring(0,cut).trim());
                row=row.substring(cut).trim();
            }
            if(current.length()>0)current.append('\n');
            current.append(row);
        }
        if(current.length()>0)pages.add(current.toString());
        List<String> out=new ArrayList<>();
        for(int i=0;i<pages.size();i++)
            out.add(head+"（"+(i+1)+"/"+pages.size()+"）\n"+pages.get(i)+(i+1==pages.size()?footer:""));
        return out;
    }
}
