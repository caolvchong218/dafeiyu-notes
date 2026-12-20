package io.github.dafeiyu.noteask;

import java.util.regex.Pattern;

/** Download identity is the typed JM number, never the series ID or the rendered PDF bytes. */
final class JmIdentity {
    private JmIdentity(){}
    private static final Pattern FILE=Pattern.compile(
            "(?i)^JM[ \\t]*([1-9][0-9]{0,11})(?:[ \\t]*[(（][1-9][0-9]{0,5}[)）])?\\.pdf$");
    static String number(String name){
        var m=FILE.matcher(name==null?"":name.trim());
        return m.matches()?m.group(1):"";
    }
    static boolean same(String incoming,String stored,boolean bytesMatch){
        if(!incoming.isEmpty())return incoming.equals(stored);
        return bytesMatch;
    }
}
