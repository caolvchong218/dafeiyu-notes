package io.github.dafeiyu.noteask;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

/** Per-source searches. A result either queues a local PDF or copies a player URL. */
public final class JmLookupActivity extends AppCompatActivity {
    private static final int BATCH=8;
    private static final Pattern URL_LIKE=Pattern.compile("(?i)://|(?:b23\\.tv|bilibili\\.com)/|^BV[a-z0-9]+$");
    private final ExecutorService worker=Executors.newFixedThreadPool(2);
    private Future<?> pendingSearch;
    private int searchVersion,previewAt=-1,previewSize;
    private final Set<String> submitting=new HashSet<>();
    private final ExecutorService translations=Executors.newSingleThreadExecutor();
    private final ExecutorService pageChecks=Executors.newFixedThreadPool(2);
    private final List<Future<?>> pageTasks=new ArrayList<>();
    private int pageGeneration;
    private final List<TextView> titleViews=new ArrayList<>();
    private final Map<Integer,JmTranslation.Result> translatedBatches=new LinkedHashMap<>();
    private Future<?> pendingTranslation;
    private int translationVersion;
    private boolean syncingTranslation,visible,translationDeferred;
    private final Handler main=new Handler(Looper.getMainLooper());
    private static final class Item {
        final String id,title,player;
        int pages;
        boolean checked;
        Item(String id,String title,String player){this.id=id;this.title=title;this.player=player;}
        Item(JmSearch.Hit h){this(h.id,h.title,null);pages=h.pages;}
    }
    // One in-memory snapshot of the inactive tab. A source switch never submits a search.
    private static final class InactiveSource {
        final int at,nextPage;
        final boolean more,fuzzy;
        final String keyword,player;
        final List<Item> items;
        final List<Integer> starts;
        final Map<Integer,JmTranslation.Result> translations;
        InactiveSource(JmLookupActivity current){
            at=current.at;nextPage=current.nextPage;more=current.more;fuzzy=current.fuzzy;
            keyword=current.keyword;player=current.currentPlayer;
            items=new ArrayList<>(current.loaded);starts=new ArrayList<>(current.starts);
            translations=new LinkedHashMap<>(current.translatedBatches);
        }
    }
    private InactiveSource inactive;
    private String currentPlayer;
    private final ArrayList<Item> loaded=new ArrayList<>();
    // Keep a short batch intact if the server filters or repeats rows between pages.
    private final ArrayList<Integer> starts=new ArrayList<>();
    private final Set<String> ids=new HashSet<>();
    private final Map<String,MaterialButton> actions=new HashMap<>();
    private int at, nextPage=1;
    private String keyword="",jmDraft="",biliDraft="";
    private boolean fuzzy, more, busy, bili;
    private EditText input;
    private SwitchMaterial similar,translate;
    private TextView status, batch,translationStatus,hint;
    private MaterialButton search, prev, next, jmSource, biliSource;
    private ScrollView scroll;
    private LinearLayout list, pager;

    @Override protected void onCreate(Bundle state){
        if(FishTheme.dark(this))setTheme(R.style.FishNight);
        super.onCreate(state);Palette.window(this);
        BackgroundControl.hideOwnCards(this);
        LinearLayout page=Ui.column(this);
        page.setBackgroundColor(FishTheme.base(this));
        LinearLayout header=Ui.row(this);
        header.setBackgroundColor(FishTheme.surface(this));
        header.setPadding(dp(10),dp(7),dp(16),dp(7));
        TextView back=Palette.label(this,"‹",30);
        back.setGravity(Gravity.CENTER);back.setContentDescription("返回");
        back.setOnClickListener(v->finish());
        header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        TextView title=Palette.label(this,"搜索与播放",21);title.setTypeface(null,Typeface.BOLD);
        header.addView(title,weight());page.addView(header);
        FrameLayout stage=new FrameLayout(this);
        page.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        scroll=new ScrollView(this);
        stage.addView(scroll,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER_HORIZONTAL));
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int w=Math.min(dp(708),r-l);
            if(w>0&&scroll.getLayoutParams().width!=w){scroll.getLayoutParams().width=w;scroll.requestLayout();}
        });
        LinearLayout body=Ui.column(this);
        body.setPadding(dp(18),dp(18),dp(18),dp(30));scroll.addView(body);
        LinearLayout card=box(body);
        LinearLayout sources=Ui.row(this);
        jmSource=button("JM 作品",true,v->selectSource(false));
        biliSource=button("B 站视频",false,v->selectSource(true));
        sources.addView(jmSource,weight());
        var biliLayout=weight();biliLayout.setMarginStart(dp(8));
        sources.addView(biliSource,biliLayout);
        card.addView(sources);Ui.gap(card,6);
        LinearLayout line=Ui.row(this);
        input=Palette.input(this,"作品名、关键词、BV 号或 B 站链接",1);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setSingleLine(true);input.setGravity(Gravity.CENTER_VERTICAL);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setMinHeight(dp(48));input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4097)});
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setOnEditorActionListener((v,action,event)->{
            if(action!=EditorInfo.IME_ACTION_SEARCH)return false;
            submit();return true;
        });
        line.addView(input,weight());
        search=button("查询",true,v->submit());
        var lp=new LinearLayout.LayoutParams(-2,-2);lp.setMarginStart(dp(10));line.addView(search,lp);
        card.addView(line);
        LinearLayout options=Ui.row(this);
        similar=new SwitchMaterial(this);
        similar.setText("模糊搜索");similar.setTextColor(FishTheme.ink(this));similar.setTextSize(15);
        similar.setMinHeight(dp(48));options.addView(similar,weight());
        input.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){updateSearchButton();}
            public void afterTextChanged(android.text.Editable e){}
        });
        similar.setOnCheckedChangeListener((button,checked)->updateSearchButton());
        translate=new SwitchMaterial(this);
        translate.setText("AI 翻译成中文");translate.setTextColor(FishTheme.ink(this));translate.setTextSize(15);
        translate.setMinHeight(dp(48));translate.setChecked(JmTranslation.enabled(this));
        var toggleLayout=weight();toggleLayout.setMarginStart(dp(18));
        options.addView(translate,toggleLayout);
        card.addView(options,new LinearLayout.LayoutParams(-1,-2));
        if(state!=null){
            bili=state.getBoolean("bili");jmDraft=state.getString("jmDraft","");biliDraft=state.getString("biliDraft","");
            input.setText(state.getString("query",""));similar.setChecked(state.getBoolean("fuzzy"));
        }
        hint=Palette.label(this,"",13);
        hint.setTextColor(Palette.tone(this,Palette.SOFT));hint.setLineSpacing(dp(2),1);card.addView(hint);
        styleSource();
        translationStatus=Palette.label(this,"",13);
        translationStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        translationStatus.setVisibility(View.GONE);card.addView(translationStatus);
        translate.setOnCheckedChangeListener((v,on)->{
            if(syncingTranslation)return;
            JmTranslation.setEnabled(this,on);
            syncTranslationSwitch();
            translateBatch();
        });
        status=Palette.label(this,"",14);status.setTextColor(Palette.tone(this,Palette.SOFT));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(status);Ui.gap(body,6);
        list=Ui.column(this);body.addView(list);
        pager=Ui.row(this);
        prev=button("上一批",false,v->{
            int i=starts.indexOf(at);if(i>0&&!busy)display(starts.get(i-1));
        });
        next=button("换一批",true,v->nextBatch());
        batch=Palette.label(this,"",14);batch.setGravity(Gravity.CENTER);
        pager.addView(prev);pager.addView(batch,weight());pager.addView(next);
        pager.setVisibility(View.GONE);body.addView(pager);
        setContentView(page);
    }

    private void selectSource(boolean useBili){
        if(bili==useBili)return;
        if(bili)biliDraft=input.getText().toString();else jmDraft=input.getText().toString();
        InactiveSource previous=inactive;
        inactive=new InactiveSource(this);
        clearResults();bili=useBili;styleSource();
        input.setText(bili?biliDraft:jmDraft);input.setSelection(input.length());input.setError(null);
        status.setText("");status.setTextColor(Palette.tone(this,Palette.SOFT));scroll.scrollTo(0,0);
        if(previous!=null){
            keyword=previous.keyword;fuzzy=previous.fuzzy;more=previous.more;nextPage=previous.nextPage;
            loaded.addAll(previous.items);starts.addAll(previous.starts);
            for(Item h:loaded)ids.add(h.id);
            translatedBatches.putAll(previous.translations);
            if(previous.player!=null)showPlayer(previous.player);
            else if(!loaded.isEmpty())display(previous.at);
        }
        updateControls();
    }
    private void styleSource(){
        styleTab(jmSource,!bili);styleTab(biliSource,bili);
        similar.setVisibility(bili?View.GONE:View.VISIBLE);
        input.setHint(bili?"视频关键词、BV 号或 B 站链接":"作品名、关键词、BV 号或 B 站链接");
        hint.setText((bili?"关键词发往 B 站。点「复制播放链接」即可分享网页播放器。":
                "关键词发往 JM，下载只保存到本机。输入 BV 号或 B 站网址也可获取播放链接。")
                +"开启翻译后，DeepSeek 会将标题译成简体中文，QQ 回复也同步生效。");
    }
    private void styleTab(MaterialButton tab,boolean selected){
        tab.setSelected(selected);
        tab.setBackgroundTintList(ColorStateList.valueOf(selected?0xff365ee2:FishTheme.pale(this)));
        tab.setTextColor(selected?Color.WHITE:Palette.tone(this,Palette.BLUE));
    }
    private void clearResults(){
        cancelPageChecks();
        searchVersion++;
        if(pendingSearch!=null)pendingSearch.cancel(true);
        pendingSearch=null;busy=false;more=false;at=0;nextPage=1;keyword="";currentPlayer=null;
        cancelTranslation();titleViews.clear();translatedBatches.clear();
        loaded.clear();starts.clear();ids.clear();actions.clear();list.removeAllViews();pager.setVisibility(View.GONE);
    }
    private boolean repeat(){return keyword.equals(input.getText().toString().trim())&&(bili||similar.isChecked()==fuzzy);}
    private void updateSearchButton(){search.setText(busy&&repeat()?"取消":"查询");}
    private void submit(){
        String raw=input.getText().toString().trim();
        if(busy&&repeat()){
            ++searchVersion;if(pendingSearch!=null)pendingSearch.cancel(true);
            pendingSearch=null;busy=false;
            if(previewAt>=0){previewAt=-1;nextPage++;}
            if(loaded.isEmpty()){status.setText("已取消");more=false;}
            else display(at);
            updateControls();return;
        }
        if(raw.isEmpty()||raw.length()>4096){input.setError("请填写关键词或一个视频地址");return;}
        boolean video=BiliPlayer.accepts(raw);
        if(!video&&URL_LIKE.matcher(raw).find()){input.setError("请粘贴一个有效的 BV 号、B 站网址或短链接");return;}
        int length=raw.codePointCount(0,raw.length());
        int minLength=bili?1:2;
        if(!video&&(length<minLength||length>80||raw.chars().anyMatch(Character::isISOControl))){
            input.setError("请输入 "+minLength+" 至 80 个字符的单行关键词");return;
        }
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
        input.clearFocus();
        clearResults();
        keyword=raw;fuzzy=!bili&&similar.isChecked();more=!video;
        request(video,0);
    }
    private void nextBatch(){
        if(busy)return;
        int i=starts.indexOf(at);
        if(i>=0&&i+1<starts.size()){display(starts.get(i+1));return;}
        int target=Math.min(loaded.size(),at+BATCH);
        if(target<loaded.size())display(target);
        else if(more)request(false,target);
    }
    private void request(boolean video,int target){
        previewAt=-1;busy=true;updateControls();status.setTextColor(Palette.tone(this,Palette.SOFT));
        status.setText(video?"正在解析视频地址…":"正在搜索…");
        // The request retains no Activity, View or Context while waiting on the network.
        WeakReference<JmLookupActivity> ref=new WeakReference<>(this);
        String q=keyword;int page=nextPage,version=++searchVersion;boolean mode=fuzzy,useBili=bili;
        pendingSearch=worker.submit(()->fetch(ref,q,page,mode,video,useBili,target,version));
    }
    private static void fetch(WeakReference<JmLookupActivity> ref,String q,int page,boolean fuzzy,
                              boolean video,boolean bili,int target,int version){
        List<Item> items=new ArrayList<>();
        boolean more=false;
        String url=null,reason=null;
        try{
            if(video)url=BiliPlayer.url(q);
            else if(bili){
                BiliSearch.Page result=BiliApp.manual(q,page,ref.get());
                more=result.more;
                for(BiliSearch.Hit h:result.hits){
                    if(h.id!=null&&h.id.matches("BV[A-Za-z0-9]{10}")&&h.title!=null&&!h.title.trim().isEmpty())
                        items.add(new Item(h.id,h.title,BiliPlayer.url(h.id)));
                }
            }else{
                JmSearch.Page result=JmSearch.search(q,page,fuzzy,first->{
                    if(page!=1||Thread.currentThread().isInterrupted())return;
                    new Handler(Looper.getMainLooper()).post(()->{
                        var a=ref.get();
                        if(a==null||a.isFinishing()||a.isDestroyed()||a.bili||!a.busy||a.searchVersion!=version||!a.loaded.isEmpty())return;
                        for(var hit:first.hits)if(a.ids.add(hit.id))a.loaded.add(new Item(hit));
                        if(a.loaded.isEmpty())return;
                        a.previewAt=target;a.previewSize=a.loaded.size();a.more=first.more;a.display(target);
                    });
                });
                more=result.more;
                for(JmSearch.Hit h:result.hits){
                    if(h.id!=null&&h.id.matches("[1-9][0-9]{0,11}")&&h.title!=null&&!h.title.trim().isEmpty())
                        items.add(new Item(h));
                }
            }
        }catch(IOException | RuntimeException e){
            String message=e.getMessage();
            reason=message!=null&&message.matches("[\\p{IsHan}a-zA-Z0-9 ，。、（）/：·]{1,96}")
                &&message.matches(".*[\\p{IsHan}].*")?message:"查询暂时失败，请检查网络并重试。";
        }
        if(Thread.currentThread().isInterrupted())return;
        boolean hasMore=more;String player=url,error=reason;
        new Handler(Looper.getMainLooper()).post(()->{
            JmLookupActivity screen=ref.get();
            if(screen!=null&&!screen.isFinishing()&&!screen.isDestroyed()&&screen.searchVersion==version&&screen.bili==bili)
                screen.receive(items,hasMore,player,error,target);
        });
    }
    boolean startBiliLookup(){
        if(!visible||!busy||!bili||isFinishing()||isDestroyed())return false;
        status.setText("正在用 B 站 App 查找视频。完成后会返回此页。");
        try{
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        }catch(RuntimeException unavailable){return false;}
    }
    private void receive(List<Item> items,boolean hasMore,String player,String error,int target){
        pendingSearch=null;busy=false;
        if(error!=null){
            if(target<loaded.size())display(target);
            status.setTextColor(Palette.tone(this,0xffa23635));status.setText(error);
        }else if(player!=null)showPlayer(player);
        else{
            nextPage++;more=hasMore;
            for(Item h:items)if(ids.add(h.id))loaded.add(h);
            if(target<loaded.size()){
                if(previewAt!=target||previewSize<BATCH&&previewSize<loaded.size()){
                    if(previewAt==target)translatedBatches.remove(target);
                    display(target);
                }
                previewAt=-1;
            }
            else status.setText(more?"这一页没有新的结果，可继续换一批。":loaded.isEmpty()?"没有找到匹配的结果，请换个关键词。":"已经是最后一批。");
        }
        updateControls();
    }
    private void showPlayer(String player){
        currentPlayer=player;
        status.setText("B 站网页播放器");
        LinearLayout card=box(list);
        TextView link=Palette.label(this,player,15);link.setTextColor(Palette.tone(this,Palette.BLUE));link.setTextIsSelectable(true);
        card.addView(link);Ui.gap(card,6);
        card.addView(button("复制链接",true,v->copyPlayer(player)));
    }
    private void copyPlayer(String link){
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("B 站网页播放器",link));
        toast("已复制播放器链接");
    }
    private void display(int first){
        if(first<0||first>=loaded.size())return;
        cancelPageChecks();
        at=first;
        if(!starts.contains(first))starts.add(first);
        int iBatch=starts.indexOf(first);
        int end=iBatch+1<starts.size()?starts.get(iBatch+1):Math.min(at+BATCH,loaded.size());
        actions.clear();titleViews.clear();list.removeAllViews();status.setTextColor(Palette.tone(this,Palette.SOFT));
        status.setText((bili?"B 站视频":fuzzy?"模糊搜索":"作品搜索")+"  ·  "+keyword+"    "+(at+1)+"–"+end);
        for(int i=at;i<end;i++){
            Item h=loaded.get(i);
            LinearLayout card=box(list);
            TextView title=Palette.label(this,h.title,16);
            title.setTypeface(null,Typeface.BOLD);title.setTextIsSelectable(true);card.addView(title);
            titleViews.add(title);
            LinearLayout line=Ui.row(this);
            TextView id=Palette.label(this,bili?h.id:"JM"+h.id,14);id.setTextColor(Palette.tone(this,Palette.SOFT));id.setTextIsSelectable(true);
            line.addView(id,weight());
            if(bili)line.addView(button("复制播放链接",false,v->copyPlayer(h.player)));
            else{
                if(h.pages==0)h.pages=JmDetails.read(this,h.id,JmSeries.read(this,h.id)).pages;
                if(h.pages>0)showCount(h,id);
                else if(visible&&!h.checked)checkCount(h,id);
                else showCount(h,id);
                MaterialButton action=button("下载 PDF",false,v->{
                    JmDetails.save(this,h.id,h.title,h.pages);
                    select(h.id);
                });
                actions.put(h.id,action);line.addView(action);
            }
            card.addView(line);
        }
        updateControls();scroll.scrollTo(0,0);translateBatch();
    }
    private void cancelPageChecks(){
        pageGeneration++;
        for(var task:pageTasks)task.cancel(true);
        pageTasks.clear();
    }
    private void showCount(Item h,TextView label){
        label.setText("JM"+h.id+"  ·  "+(h.pages>0?"全书 "+h.pages+" 页":"查页数"));
        if(h.pages==0){
            label.setTextColor(Palette.tone(this,Palette.BLUE));
            label.setOnClickListener(v->checkCount(h,label));
        }else{
            label.setTextColor(Palette.tone(this,Palette.SOFT));
            label.setOnClickListener(null);
        }
    }
    private void checkCount(Item h,TextView label){
        label.setText("JM"+h.id+"  ·  查询页数…");label.setOnClickListener(null);
        int version=pageGeneration;
        String id=h.id;
        var ref=new WeakReference<>(this);
        var target=new WeakReference<>(label);
        pageTasks.add(pageChecks.submit(()->{
            if(Thread.currentThread().isInterrupted())return;
            int pages=0;
            try{pages=JmMeta.lookup(id).pages;}catch(IOException|RuntimeException ignored){}
            if(Thread.currentThread().isInterrupted())return;
            int total=pages;
            new Handler(Looper.getMainLooper()).post(()->{
                var a=ref.get();var view=target.get();
                if(a==null||view==null||a.isDestroyed()||a.isFinishing()||a.pageGeneration!=version)return;
                h.checked=true;h.pages=total;
                a.showCount(h,view);
                // Keep searches in memory. Only persist details for a requested download.
                if(total>0&&(a.submitting.contains(id)||JmQueue.local(a,id)!=null))
                    JmDetails.save(a,id,h.title,total);
            });
        }));
    }
    private void syncTranslationSwitch(){
        syncingTranslation=true;
        translate.setChecked(JmTranslation.enabled(this));
        syncingTranslation=false;
    }
    private void translationMessage(String text,boolean warning){
        translationStatus.setTextColor(Palette.tone(this,warning?0xff96521a:Palette.SOFT));
        translationStatus.setText(text);
        translationStatus.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);
    }
    private void cancelTranslation(){
        translationVersion++;
        if(pendingTranslation!=null)pendingTranslation.cancel(true);
        pendingTranslation=null;translationDeferred=false;
        translationMessage("",false);
    }
    private void translateBatch(){
        cancelTranslation();
        if(titleViews.isEmpty())return;
        List<String> originals=new ArrayList<>(titleViews.size());
        for(int i=0;i<titleViews.size();i++){
            String raw=loaded.get(at+i).title;
            originals.add(raw);
            if(!raw.contentEquals(titleViews.get(i).getText()))titleViews.get(i).setText(raw);
        }
        if(!translate.isChecked())return;
        if(!visible){translationDeferred=true;return;}
        JmTranslation.Result cached=translatedBatches.get(at);
        if(cached!=null&&cached.titles.size()==originals.size()){
            showTranslation(cached,true);return;
        }
        List<String> requests=new ArrayList<>();
        List<Integer> positions=new ArrayList<>();
        for(int i=0;i<originals.size();i++){
            String title=originals.get(i);
            if(alreadyChinese(title))continue;
            requests.add(title);positions.add(i);
        }
        if(requests.isEmpty())return;
        translationMessage("正在翻译本批标题…",false);
        // A slow translation must never block paging, retain the activity, or change the next batch.
        int version=translationVersion;
        Context app=getApplicationContext();
        WeakReference<JmLookupActivity> screen=new WeakReference<>(this);
        pendingTranslation=translations.submit(()->translateTitles(screen,app,originals,requests,positions,version));
    }
    private static boolean alreadyChinese(String title){
        int han=0,latin=0;
        for(int i=0;i<title.length();){
            int cp=title.codePointAt(i);i+=Character.charCount(cp);
            if(!Character.isLetter(cp))continue;
            if(Character.UnicodeScript.of(cp)==Character.UnicodeScript.HAN)han++;
            else if(Character.UnicodeScript.of(cp)==Character.UnicodeScript.LATIN)latin++;
            else return false; // Includes kana and Korean letters.
        }
        return han>=2&&latin<=Math.max(3,han);
    }
    private static void translateTitles(WeakReference<JmLookupActivity> ref,Context app,
                                        List<String> originals,List<String> requests,List<Integer> positions,int version){
        JmTranslation.Result result=null;
        boolean configured=false;
        try{
            if(Thread.currentThread().isInterrupted())return;
            configured=JmTranslation.enabled(app)&&JmTranslation.configured(app);
            if(configured){
                JmTranslation.Result subset=JmTranslation.translateResult(app,requests);
                if(subset.titles.size()==positions.size()){
                    List<String> full=new ArrayList<>(originals);
                    for(int i=0;i<positions.size();i++)full.set(positions.get(i),subset.titles.get(i));
                    result=new JmTranslation.Result(full,subset.translated,subset.attempted);
                }
            }
        }catch(RuntimeException ignored){/* The original titles are already visible. */}
        if(Thread.currentThread().isInterrupted())return;
        JmTranslation.Result done=result;
        boolean ready=configured;
        new Handler(Looper.getMainLooper()).post(()->{
            JmLookupActivity screen=ref.get();
            if(screen!=null&&!screen.isFinishing()&&!screen.isDestroyed()&&screen.translationVersion==version)
                screen.showTranslation(done,ready);
        });
    }
    private void showTranslation(JmTranslation.Result result,boolean configured){
        pendingTranslation=null;
        if(!JmTranslation.enabled(this)){syncTranslationSwitch();translateBatch();return;}
        if(!configured){translationMessage("请在伴读设置中配置 DeepSeek，当前显示原题。",true);return;}
        if(result==null||result.titles.size()!=titleViews.size()){
            translationMessage("翻译暂时不可用，已保留原题。",true);return;
        }
        for(int i=0;i<titleViews.size();i++){
            String title=result.titles.get(i);
            if(title!=null&&!title.trim().isEmpty()&&!title.contentEquals(titleViews.get(i).getText()))
                titleViews.get(i).setText(title);
        }
        int failed=result.attempted-result.translated;
        if(failed==0&&result.translated>0){
            translatedBatches.put(at,result);
            if(translatedBatches.size()>8)translatedBatches.remove(translatedBatches.keySet().iterator().next());
        }
        translationMessage(failed>0?failed+" 条标题未能翻译，已保留原题。":
                result.translated>0?"本批已翻译 "+result.translated+" 条标题。":"",failed>0);
    }
    private void select(String id){
        if(submitting.contains(id))return;
        for(JmQueue.Row row:JmQueue.rows(this)){
            if(!row.id.equals(id))continue;
            if(JmQueue.READY.equals(row.state)&&JmQueue.pdf(this,id).isFile()){
                if(JmHistory.restore(this,id))JmFiling.recover(this);
                startActivity(new Intent(this,JmReader.class).putExtra("id",id));return;
            }
            if(JmQueue.WAIT.equals(row.state)){
                JmSeries series=JmSeries.read(this,id);
                if(series!=null)JmChapters.show(this,series,id,selected->JmChapters.request(this,selected,
                    ()->startActivity(new Intent(this,JmReader.class).putExtra("id",selected))));
                updateActions();return;
            }
        }
        submitting.add(id);updateActions();
        var app=getApplicationContext();
        JmChapters.enqueue(app,id,message->{
            if(isFinishing()||isDestroyed())return;
            submitting.remove(id);toast(message);updateActions();
        });
    }
    private void updateControls(){
        updateSearchButton();
        pager.setVisibility(!loaded.isEmpty()||more&&nextPage>1?View.VISIBLE:View.GONE);
        int index=starts.indexOf(at);
        prev.setEnabled(!busy&&at>0);next.setEnabled(!busy&&(more||index+1<starts.size()||at+BATCH<loaded.size()));
        batch.setText(loaded.isEmpty()?"":"第 "+(index+1)+" 批");
        updateActions();
    }
    private void updateActions(){
        main.removeCallbacks(refresh);
        if(actions.isEmpty())return;
        boolean pending=false;
        List<JmQueue.Row> queue=JmQueue.rows(this);
        for(var item:actions.entrySet()){
            String id=item.getKey(),label="下载 PDF";boolean enabled=true;
            for(JmQueue.Row r:queue){
                if(!id.equals(r.id))continue;
                if(JmQueue.WAIT.equals(r.state)){
                    pending=true;
                    String text=JmQueue.progress(r);label=text.isEmpty()?"已排队":text;
                    enabled=JmSeries.read(this,id)!=null;
                    if(enabled)label+=" · 目录";
                }else if(JmQueue.READY.equals(r.state)&&JmQueue.pdf(this,id).isFile())label="打开阅读";
                else label="重新下载";
                break;
            }
            if(submitting.contains(id)){enabled=false;label="正在加入…";}
            MaterialButton button=item.getValue();
            if(!label.contentEquals(button.getText()))button.setText(label);
            button.setEnabled(enabled);
        }
        if(pending&&visible)main.postDelayed(refresh,1500);
    }
    private final Runnable refresh=this::updateActions;
    @Override protected void onResume(){
        super.onResume();visible=true;refresh.run();
        if(translationDeferred||translate.isChecked()!=JmTranslation.enabled(this)){
            syncTranslationSwitch();translateBatch();
        }
    }
    @Override protected void onPause(){visible=false;main.removeCallbacks(refresh);super.onPause();}
    @Override protected void onStop(){
        if(pendingTranslation!=null){cancelTranslation();translationDeferred=true;}
        super.onStop();
    }
    @Override protected void onDestroy(){
        cancelPageChecks();pageChecks.shutdownNow();
        cancelTranslation();translations.shutdownNow();worker.shutdownNow();super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        state.putString("query",input.getText().toString());state.putBoolean("fuzzy",similar.isChecked());
        state.putBoolean("bili",bili);state.putString("jmDraft",jmDraft);state.putString("biliDraft",biliDraft);
        super.onSaveInstanceState(state);
    }
    private int dp(int n){return Ui.dp(this,n);}
    private void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
    private static LinearLayout.LayoutParams weight(){return new LinearLayout.LayoutParams(0,-2,1);}
    private LinearLayout box(LinearLayout parent){
        LinearLayout card=Ui.column(this);
        card.setPadding(dp(16),dp(12),dp(16),dp(12));
        card.setBackground(Ui.bg(FishTheme.surface(this),16,this));parent.addView(card);Ui.gap(parent,12);
        return card;
    }
    private MaterialButton button(String text,boolean primary,View.OnClickListener action){
        MaterialButton b=Ui.button(this,text,action);
        b.setMinHeight(dp(52));b.setElevation(0);
        b.setBackgroundTintList(ColorStateList.valueOf(primary?0xff365ee2:FishTheme.pale(this)));
        b.setTextColor(primary?Color.WHITE:Palette.tone(this,Palette.BLUE));return b;
    }
}
