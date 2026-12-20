package io.github.dafeiyu.noteask;

import java.util.*;
import org.json.*;

/** Layer order is bottom to top, then highlighting under ink within a layer.
 * Stable tie order follows creation, so hit testing traverses the result in reverse. */
final class LayerOrder implements Comparator<InkMark> {
    private final HashMap<String,Integer> index=new HashMap<>();
    LayerOrder(JSONArray layers){
        if(layers!=null)for(int i=0;i<layers.length();i++){
            var data=layers.optJSONObject(i);if(data!=null)index.put(data.optString("id"),i);
        }
    }
    @Override public int compare(InkMark a,InkMark b){
        int result=Integer.compare(index.getOrDefault(a.layer,0),index.getOrDefault(b.layer,0));
        if(result!=0)return result;
        return Boolean.compare(b.marker(),a.marker());
    }
    void sort(List<InkMark> page){if(page.size()>1)page.sort(this);}
    List<InkMark> sorted(List<InkMark> page){
        if(page.size()<2)return page;
        var copy=new ArrayList<>(page);sort(copy);return copy;
    }
}
