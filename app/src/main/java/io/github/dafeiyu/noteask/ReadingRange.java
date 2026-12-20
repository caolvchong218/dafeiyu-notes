package io.github.dafeiyu.noteask;

import java.util.*;
import java.util.regex.*;

/** Interpret local page references only. Excludes plain dates, equation numbers and variable names. */
final class ReadingRange {
    private static final String NUMBER="[0-9]{1,6}";
    private static final String SEPARATOR="(?:至|到|[-~–—～]|\\bto\\b)";
    private static final String JOIN="(?:[，,、和与及]|\\band\\b)";
    private static final String RANGE=NUMBER+"(?:\\s*页?\\s*"+SEPARATOR+"\\s*第?\\s*"+NUMBER+")?";
    private static final String LIST=RANGE+"(?:\\s*"+JOIN+"\\s*第?\\s*"+RANGE+")*";
    private static final Pattern PAGES=Pattern.compile(
        "(?i)(?<![0-9])(?:第\\s*)?("+LIST+")\\s*页(?!\\s*码)|(?<![\\p{L}0-9_])(?:pages?|pp?|Ｐ)\\.?\\s*("+LIST+")(?![0-9a-z_])");
    private static final Pattern INTERVAL=Pattern.compile("(?i)("+NUMBER+")(?:\\s*页?\\s*"+SEPARATOR+"\\s*第?\\s*("+NUMBER+"))?");
    private static final Pattern ONLY=Pattern.compile("(?i)(?:只|仅)(?:需(?:要)?|可以|能|限于?)?(?:读|阅读|用|看|参考|依据|根据|分析|翻译|查|解释|限|考虑|提取|结合|讨论)|限定在|不要看其他|不要参考其[它他]|不允许看其[它他]|\\bonly\\b|\\b(?:limited|restrict(?:ed)?) to\\b");
    private static final Pattern EXCERPT=Pattern.compile("\\[第\\s*(\\d{1,6})\\s*页\\]");
    static boolean strict(String q){return ONLY.matcher(q).find();}
    static BitSet pages(String q,int max,boolean strict){
        var result=new BitSet();
        Matcher spans=PAGES.matcher(q);
        while(spans.find()){
            var nums=INTERVAL.matcher(spans.group(1)!=null?spans.group(1):spans.group(2));
            while(nums.find()){
                int a=Integer.parseInt(nums.group(1)),b=nums.group(2)==null?a:Integer.parseInt(nums.group(2));
                if(a<1||b<a||b>max){
                    if(strict)throw new IllegalArgumentException("指定的页码不在这份文档中");
                    continue;
                }
                result.set(a,b+1);
            }
        }
        return result;
    }
    static String label(BitSet pages){
        var spans=new ArrayList<String>();
        for(int p=pages.nextSetBit(1);p>0;){
            int end=pages.nextClearBit(p)-1;
            spans.add(p==end?Integer.toString(p):p+"–"+end);
            p=pages.nextSetBit(end+1);
        }
        return spans.isEmpty()?"":"第"+String.join("、",spans)+"页";
    }
    static Set<Integer> explicitlyQuoted(String text){
        var selected=new LinkedHashSet<Integer>();Matcher p=EXCERPT.matcher(text);
        while(p.find())selected.add(Integer.parseInt(p.group(1)));
        return selected;
    }
}
