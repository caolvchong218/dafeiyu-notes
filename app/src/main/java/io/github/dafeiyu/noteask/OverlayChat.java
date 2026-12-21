package io.github.dafeiyu.noteask;

import android.content.*;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.webkit.*;
import android.widget.*;
import org.json.JSONObject;

/** A real system overlay: changing focus to Notein never dismisses this panel. */
final class OverlayChat {
    private final Context context;
    private final WindowManager manager;
    private final Runnable closed;
    private final HomeActivity home;
    private final Runnable sessionChanged=this::update;
    private ImageView emptyArt;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private LinearLayout root,items;
    private HorizontalScrollView itemScroll;
    private TextView title,status,send,modelBadge;
    private boolean night;
    private int surface,accent,secondary,soft,body;
    private EditText question;
    private boolean restoringDraft;
    private final Runnable persist=this::saveDraft;
    private WebView web;
    private Session session;
    private androidx.appcompat.app.AlertDialog conversationPicker;
    private WindowManager.LayoutParams params;
    private boolean ready,wasBusy,renderPending,external,imeActive;
    private String signature="";
    private float downX,downY;
    private int startX,startY,startW,startH;
    private int heightBeforeIme,yBeforeIme;
    private final Runnable keyboardWatch=new Runnable(){@Override public void run(){
        if(root==null||(params.flags&WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)!=0)return;
        android.graphics.Rect visible=new android.graphics.Rect();root.getWindowVisibleDisplayFrame(visible);
        int full=manager.getMaximumWindowMetrics().getBounds().height();
        adjustForIme(Math.max(0,full-visible.bottom));handler.postDelayed(this,180);
    }};
    OverlayChat(Context service,Runnable closed){
        home=null;
        android.view.Display display=service.getSystemService(android.hardware.display.DisplayManager.class).getDisplay(android.view.Display.DEFAULT_DISPLAY);
        Context window=service.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null);
        context=new androidx.appcompat.view.ContextThemeWrapper(window,R.style.AppTheme);
        manager=context.getSystemService(WindowManager.class);this.closed=closed;
    }
    OverlayChat(HomeActivity activity){home=activity;context=activity;manager=activity.getSystemService(WindowManager.class);closed=()->{};}
    View content(){return root;}
    String document(){return session.documentTitle;}
    void documentLinkState(boolean connected){if(title==null)return;boolean optional=BuildConfig.PHONE_EDITION&&!new Config(context).p.getBoolean("autoDocument",false);String name=HomeThreads.display(context,session.documentTitle);String label=connected||optional||HomeThreads.standalone(session.documentTitle)?name:"文档关联已断开 · "+name;if(!label.contentEquals(title.getText()))title.setText(label);}
    void resumeEmbedded(){if(root!=null){session.listener=sessionChanged;restoreDraft();root.requestApplyInsets();update();}}
    void pauseEmbedded(){saveDraft();if(session!=null&&session.listener==sessionChanged)session.listener=null;}
    void refreshDocument(String name){if(session.documentTitle.equals(name)){restoreDraft();signature="";update();}}
    boolean isOpen(){return root!=null;}
    private int dp(float v){return Ui.dp(context,v);}
    void show(){
        if(root!=null){external=false;root.setVisibility(View.VISIBLE);switchDocument(home==null?Session.get(context).documentTitle:HomeThreads.current(context));return;}
        session=home==null?Session.get(context):Session.forDocument(context,HomeThreads.current(context));
        root=new LinearLayout(context){
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
                if(event.getActionMasked()==MotionEvent.ACTION_OUTSIDE){releaseKeyboard();return false;}
                return super.dispatchTouchEvent(event);
            }
            @Override public boolean dispatchKeyEvent(KeyEvent event){
                if(home==null&&event.getKeyCode()==KeyEvent.KEYCODE_BACK){if(event.getAction()==KeyEvent.ACTION_UP)releaseKeyboard();return true;}return super.dispatchKeyEvent(event);
            }
        };
        night=FishTheme.dark(context);surface=FishTheme.surface(context);accent=FishTheme.blue(context);
        secondary=FishTheme.muted(context);soft=night?0xff121923:0xfff5f7fb;body=FishTheme.ink(context);
        root.setForceDarkAllowed(false);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(14),dp(8),dp(14),dp(10));
        // The Activity owns embedded system-bar/IME padding. Both presentations still
        // need the keyboard state so attachments and the composer stay compact.
        root.setOnApplyWindowInsetsListener((v,insets)->{int ime=insets.getInsets(WindowInsets.Type.ime()).bottom;if(home!=null||ime>0)adjustForIme(ime);return insets;});
        root.setBackground(Ui.bg(surface,20,context));root.setElevation(home==null?dp(12):0);
        if(home==null){
        android.widget.FrameLayout dragStrip=new android.widget.FrameLayout(context);dragStrip.setContentDescription("按住顶部拖动窗口");dragStrip.setOnTouchListener(gesture(0));
        View handle=new View(context);handle.setBackground(Ui.bg(night?0xff43546e:0xffcfd8f1,2,context));android.widget.FrameLayout.LayoutParams handleLp=new android.widget.FrameLayout.LayoutParams(dp(36),dp(4),Gravity.CENTER);dragStrip.addView(handle,handleLp);root.addView(dragStrip,new LinearLayout.LayoutParams(-1,dp(16)));
        LinearLayout head=Ui.row(context);LinearLayout caption=Ui.column(context);
        TextView brand=Ui.label(context,"大肥鱼伴读",18);brand.setTextColor(accent);brand.setTypeface(null,android.graphics.Typeface.BOLD);brand.setSingleLine(true);brand.setEllipsize(android.text.TextUtils.TruncateAt.END);caption.addView(brand);
        title=Ui.label(context,HomeThreads.display(context,session.documentTitle),11);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);title.setTextColor(secondary);caption.addView(title);
        caption.setContentDescription("当前文档；拖动标题移动窗口");caption.setOnTouchListener(gesture(0));
        head.setOnTouchListener(gesture(0));
        head.addView(icon("☰","切换对话",v->showConversations()),new LinearLayout.LayoutParams(dp(36),dp(48)));
        caption.setMinimumHeight(dp(56));head.addView(caption,new LinearLayout.LayoutParams(0,BuildConfig.PHONE_EDITION?-2:dp(56),1));
        head.addView(icon("···","窗口大小与设置",v->options(v)),new LinearLayout.LayoutParams(dp(44),dp(48)));
        head.addView(icon("×","关闭对话窗口",v->close()),new LinearLayout.LayoutParams(dp(44),dp(48)));root.addView(head);
        View line=new View(context);line.setBackgroundColor(night?0xff2e394d:0xffedf0f7);root.addView(line,new LinearLayout.LayoutParams(-1,dp(1)));
        }
        web=new WebView(context);web.setBackgroundColor(Color.TRANSPARENT);web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowFileAccess(false);web.getSettings().setAllowContentAccess(false);web.getSettings().setBlockNetworkLoads(true);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
                android.net.Uri uri=request.getUrl();
                if(request.hasGesture()&&"noteask".equals(uri.getScheme())&&"copy".equals(uri.getHost()))try{
                    int index=Integer.parseInt(uri.getLastPathSegment());var message=session.display().optJSONObject(index);
                    if(message!=null&&"assistant".equals(message.optString("role"))){
                        String text=message.getString("content");context.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("DS 回答",text));
                        session.lastClip=text;session.save();toast("已复制回答");
                    }
                }catch(Exception ignored){}return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest request){
                android.net.Uri uri=request.getUrl();String path=uri.getPath();
                if("https".equals(uri.getScheme())&&"app.noteask.local".equals(uri.getHost())&&path!=null&&!path.contains(".."))try{
                    String mime=path.endsWith(".js")?"application/javascript":path.endsWith(".css")?"text/css":path.endsWith(".woff2")?"font/woff2":path.endsWith(".woff")?"font/woff":path.endsWith(".ttf")?"font/ttf":"text/html";
                    return new WebResourceResponse(mime,"utf-8",context.getAssets().open(path.substring(1)));
                }catch(Exception ignored){}
                return new WebResourceResponse("text/plain","utf-8",new java.io.ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageFinished(WebView v,String url){ready=true;render();}
        });
        if(home==null)root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        else{FrameLayout stage=new FrameLayout(context);stage.addView(web,new FrameLayout.LayoutParams(-1,-1));
            emptyArt=new ImageView(context);emptyArt.setImageResource(R.drawable.whale_girl_icon);emptyArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
            emptyArt.setBackground(Ui.bg(surface,48,context));emptyArt.setClipToOutline(true);emptyArt.setContentDescription("大肥鱼伴读");
            stage.addView(emptyArt,new FrameLayout.LayoutParams(dp(96),dp(96),Gravity.CENTER));root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));}
        web.loadUrl("https://app.noteask.local/chat.html");
        itemScroll=new HorizontalScrollView(context);itemScroll.setHorizontalScrollBarEnabled(false);items=Ui.row(context);itemScroll.addView(items);
        root.addView(itemScroll,new LinearLayout.LayoutParams(-1,dp(38)));itemScroll.setVisibility(View.GONE);
        status=Ui.label(context,"",11);status.setTextColor(secondary);status.setMaxLines(2);root.addView(status);
        question=Ui.input(context,"",1);question.setMaxLines(4);question.setContentDescription("输入问题");restoreDraft();
        question.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable s){
                if(restoringDraft||session==null||root==null)return;
                session.questionDraft=s.toString();handler.removeCallbacks(persist);handler.postDelayed(persist,520);
            }
        });
        question.setBackgroundColor(Color.TRANSPARENT);question.setTextColor(body);question.setHint("发消息");question.setHintTextColor(secondary);question.setOnTouchListener((v,e)->{if(e.getAction()==MotionEvent.ACTION_DOWN)focusInput();return false;});
        LinearLayout editor=Ui.column(context);editor.setPadding(dp(7),dp(3),dp(7),dp(7));
        var box=Ui.bg(soft,22,context);box.setStroke(Math.max(1,dp(1)),night?0xff2d3748:0xffebeff5);
        editor.setBackground(box);editor.addView(question,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout compose=Ui.row(context);
        compose.addView(new Symbol(context,"plus",home!=null&&BuildConfig.NOTES_EDITION?"添加图片、文件、书库 PDF 或选文":"添加图片、文件、原 PDF、当前页或选文",body,21,this::attachmentsMenu),new LinearLayout.LayoutParams(dp(44),dp(44)));
        modelBadge=Ui.label(context,"",12);modelBadge.setTextColor(secondary);modelBadge.setSingleLine(true);modelBadge.setEllipsize(android.text.TextUtils.TruncateAt.END);modelBadge.setGravity(Gravity.CENTER_VERTICAL);modelBadge.setPadding(dp(4),0,dp(8),0);compose.addView(modelBadge,new LinearLayout.LayoutParams(0,dp(44),1));
        modelBadge.setOnClickListener(v->{if(home!=null)home.openSettings();else options(v);});
        send=icon("↑","发送问题",v->{
            if(session.busy){session.cancel();return;}
            if(question.getText().toString().trim().isEmpty()&&session.excerpts.isEmpty()&&session.sourceDraft.isEmpty()&&session.attachments.isEmpty()){toast("请添加选文、附件或输入问题");return;}
            releaseKeyboard();saveDraft();session.send(session.sourceDraft,question.getText().toString());
        });send.setBackground(Ui.bg(Ui.GREEN,22,context));send.setTextColor(Color.WHITE);compose.addView(send,new LinearLayout.LayoutParams(dp(44),dp(44)));editor.addView(compose);root.addView(editor,new LinearLayout.LayoutParams(-1,-2));
        if(home==null){android.widget.FrameLayout edge=new android.widget.FrameLayout(context);
        View grip=new ResizeGrip(context);grip.setContentDescription("调整窗口大小：向右下拖放大，向左上拖缩小");grip.setOnTouchListener(gesture(1));
        edge.addView(grip,new android.widget.FrameLayout.LayoutParams(dp(96),dp(32),Gravity.CENTER));root.addView(edge,new LinearLayout.LayoutParams(-1,dp(32)));
        android.graphics.Point screen=screen();float d=context.getResources().getDisplayMetrics().density;var p=context.getSharedPreferences("window",0);
        float defaultWidth=BuildConfig.PHONE_EDITION?Math.min(410,(screen.x-dp(16))/d):410;
        float defaultHeight=BuildConfig.PHONE_EDITION?Math.min(600,(screen.y-dp(24))/d):620;
        int w=(int)(p.getFloat("width",defaultWidth)*d),h=(int)(p.getFloat("height",defaultHeight)*d);
        params=new WindowManager.LayoutParams(w,h,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,PixelFormat.TRANSLUCENT);
        params.gravity=Gravity.TOP|Gravity.LEFT;params.softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        fit((int)(p.getFloat("x",(screen.x-w-dp(16))/d)*d),(int)(p.getFloat("y",BuildConfig.PHONE_EDITION?12:32)*d),w,h,false);
        manager.addView(root,params);session.listener=sessionChanged;update();autoAttach();
        }else{session.listener=sessionChanged;update();autoAttach();}
    }
    private TextView icon(String text,String description,View.OnClickListener listener){
        TextView view=Ui.label(context,text,22);view.setTextColor(body);view.setGravity(Gravity.CENTER);view.setContentDescription(description);view.setOnClickListener(listener);return view;
    }
    void switchDocument(String document){
        if(root==null)return;String name=DocumentThreads.title(document);if(!HomeThreads.visible(name)||session.documentTitle.equals(name))return;
        saveDraft();if(session.listener==sessionChanged)session.listener=null;
        web.setAlpha(0);session=Session.forDocument(context,name);if(home==null)Session.selectDocument(context,name);else HomeThreads.remember(context,name);
        if(title!=null)title.setText(HomeThreads.display(context,name));restoreDraft();signature="";wasBusy=session.busy;session.listener=sessionChanged;update();render();autoAttach();
    }
    private void showConversations(){
        if(conversationPicker!=null)return;
        saveDraft();releaseKeyboard();
        // A modal overlay can temporarily hide Notein from the accessibility tree.
        String noteinBeforePicker=NoteinAccessService.currentTitle();
        java.util.List<String> titles=HomeThreads.titles(context);
        var builder=new androidx.appcompat.app.AlertDialog.Builder(context).setTitle("切换对话")
            .setNegativeButton("取消",null)
            .setPositiveButton("跟随当前 PDF",(d,w)->{
                // Wait for this dialog to dismiss so Notein's window is accessible again.
                handler.postDelayed(()->{if(root!=null&&!BubbleService.followCurrentDocument(context))toast("请在 Notein 打开 PDF，并开启文档关联服务");},250);
            });
        if(titles.isEmpty())builder.setMessage("还没有文档对话");
        else builder.setSingleChoiceItems(titles.stream().map(id->HomeThreads.display(context,id)).toArray(String[]::new),titles.indexOf(session.documentTitle),(d,which)->{
            BubbleService.selectConversation(context,titles.get(which),noteinBeforePicker);d.dismiss();
        });
        conversationPicker=builder.create();conversationPicker.setOnDismissListener(d->conversationPicker=null);
        showDialog(conversationPicker);
        conversationPicker.getWindow().setLayout(Math.min(dp(440),manager.getMaximumWindowMetrics().getBounds().width()-dp(32)),-2);
    }
    private void autoAttach(){CompanionReader.warm(session);}
    void dock(){if(root!=null){var s=screen();int width=Math.min(dp(410),s.x-dp(16));fit(s.x-width-dp(12),dp(12),width,s.y-dp(24),true);saveBounds();}}
    void external(boolean value){external=value;if(root!=null){saveDraft();releaseKeyboard();root.setVisibility(value?View.INVISIBLE:View.VISIBLE);}}
    void captureHidden(boolean value){if(root!=null){saveDraft();releaseKeyboard();root.setVisibility(value?View.INVISIBLE:View.VISIBLE);}}
    void screenLocked(boolean locked){if(root!=null&&!external)root.setVisibility(locked?View.INVISIBLE:View.VISIBLE);}
    private void restoreDraft(){
        if(session==null||question==null)return;
        String draft=session.editableDraft();if(draft.contentEquals(question.getText()))return;
        restoringDraft=true;try{question.setText(draft);question.setSelection(question.length());}finally{restoringDraft=false;}
    }
    private void saveDraft(){handler.removeCallbacks(persist);if(session!=null&&question!=null)session.save();}
    void close(){destroy();closed.run();}
    void destroy(){
        if(conversationPicker!=null)conversationPicker.dismiss();
        if(root==null)return;saveDraft();saveBounds();releaseKeyboard();if(session.listener==sessionChanged)session.listener=null;handler.removeCallbacksAndMessages(null);
        if(home==null)manager.removeView(root);else if(root.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)root.getParent()).removeView(root);
        web.destroy();root=null;ready=false;signature="";
    }
    boolean hasDraft(){return question!=null&&!question.getText().toString().isBlank();}
    void focusQuestion(){if(home!=null)focusInput();}
    private void focusInput(){
        if(root==null)return;if(home==null){params.flags&=~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;manager.updateViewLayout(root,params);
        handler.removeCallbacks(keyboardWatch);handler.postDelayed(keyboardWatch,200);}
        question.requestFocus();question.postDelayed(()->{if(root!=null)context.getSystemService(InputMethodManager.class).showSoftInput(question,InputMethodManager.SHOW_IMPLICIT);},100);
    }
    private void releaseKeyboard(){if(root==null)return;handler.removeCallbacks(keyboardWatch);context.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(),0);if(home==null){params.flags|=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;adjustForIme(0);manager.updateViewLayout(root,params);}}
    private android.graphics.Point screen(){
        if(!BuildConfig.PHONE_EDITION){android.graphics.Rect b=manager.getMaximumWindowMetrics().getBounds();return new android.graphics.Point(b.width(),b.height()-dp(32));}
        WindowMetrics metrics=manager.getCurrentWindowMetrics();android.graphics.Rect b=metrics.getBounds();
        android.graphics.Insets safe=metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
        // Overlay x/y are relative to the system's inset parent frame, not the
        // physical display. Reserve its actual bars/cutout instead of a fixed gap.
        return new android.graphics.Point(Math.max(1,b.width()-safe.left-safe.right),Math.max(1,b.height()-safe.top-safe.bottom));
    }
    private void fit(int x,int y,int w,int h,boolean update){
        var s=screen();var b=WindowGeometry.fit(x,y,w,h,s.x,s.y,dp(8),dp(320),dp(360));params.x=b.x;params.y=b.y;params.width=b.width;params.height=b.height;
        if(update&&root!=null)manager.updateViewLayout(root,params);
    }
    private void setImeVisible(boolean visible){
        if(visible==imeActive)return;imeActive=visible;question.setMaxLines(visible?2:4);status.setMaxLines(visible?1:2);resizePhotoStrip();update();
    }
    private int phoneComposerHeight(){
        int height=root.getPaddingTop()+root.getPaddingBottom()+dp(24);
        for(int i=0;i<root.getChildCount();i++){
            View child=root.getChildAt(i);LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)child.getLayoutParams();
            if(child.getVisibility()==View.GONE||lp.weight>0)continue;
            if(child==question)height+=Math.max(1,Math.min(2,question.getLineCount()))*question.getLineHeight()+question.getCompoundPaddingTop()+question.getCompoundPaddingBottom();
            else if(child==status)height+=status.getLineHeight()+status.getCompoundPaddingTop()+status.getCompoundPaddingBottom();
            else height+=lp.height>0?lp.height:child.getMeasuredHeight();
            height+=lp.topMargin+lp.bottomMargin;
        }
        return height;
    }
    private void adjustForIme(int bottom){
        if(root==null||question==null)return;
        boolean visible=bottom>dp(100);setImeVisible(visible);
        if(params==null||!root.isAttachedToWindow())return;
        int height=params.height,y=params.y;
        if(visible){
            if(heightBeforeIme==0){heightBeforeIme=params.height;yBeforeIme=params.y;}
            int fullHeight=manager.getMaximumWindowMetrics().getBounds().height();
            int minimum=dp(280);for(Attachment a:session.attachments)if(a.image){minimum=dp(332);break;}
            if(BuildConfig.PHONE_EDITION)minimum=Math.max(minimum,phoneComposerHeight());
            int[] location=new int[2];root.getLocationOnScreen(location);int displayOffset=Math.max(0,location[1]-params.y);
            var b=WindowGeometry.aboveKeyboard(params.x,yBeforeIme,params.width,heightBeforeIme,fullHeight-bottom-displayOffset,dp(12),minimum);
            height=b.height;y=b.y;
        }else if(heightBeforeIme>0){height=heightBeforeIme;y=yBeforeIme;heightBeforeIme=0;}
        if(params.height!=height||params.y!=y){params.height=height;params.y=y;manager.updateViewLayout(root,params);}
    }
    private void saveBounds(){if(params==null)return;float d=context.getResources().getDisplayMetrics().density;context.getSharedPreferences("window",0).edit().putFloat("x",params.x/d).putFloat("y",(heightBeforeIme>0?yBeforeIme:params.y)/d).putFloat("width",params.width/d).putFloat("height",(heightBeforeIme>0?heightBeforeIme:params.height)/d).apply();}
    private View.OnTouchListener gesture(int corner){return (v,e)->{
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:releaseKeyboard();v.setPressed(true);if(corner!=0)v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);downX=e.getRawX();downY=e.getRawY();startX=params.x;startY=params.y;startW=params.width;startH=params.height;return true;
            case MotionEvent.ACTION_MOVE:int dx=(int)(e.getRawX()-downX),dy=(int)(e.getRawY()-downY);
                if(corner==0)fit(startX+dx,startY+dy,startW,startH,true);
                else {int w=Math.max(dp(320),startW+(corner<0?-dx:dx));fit(corner<0?startX+startW-w:startX,startY,w,startH+dy,true);}return true;
            case MotionEvent.ACTION_UP:v.setPressed(false);saveBounds();v.performClick();return true;
            case MotionEvent.ACTION_CANCEL:v.setPressed(false);saveBounds();return true;
            default:return true;
        }
    };}
    private void options(View anchor){
        PopupMenu menu=new PopupMenu(context,anchor);for(String s:new String[]{"紧凑窗口","阅读窗口","侧边栏","API 与联动设置"})menu.getMenu().add(s);
        menu.setOnMenuItemClickListener(item->{String s=item.getTitle().toString();var size=screen();
            if(s.equals("API 与联动设置")){external(true);context.startActivity(new Intent(context,ChatActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("action","settings"));return true;}
            int w=s.equals("紧凑窗口")?dp(360):s.equals("阅读窗口")?dp(580):dp(410);int h=s.equals("紧凑窗口")?dp(470):size.y-dp(32);
            fit(size.x-w-dp(16),dp(16),w,h,true);saveBounds();return true;
        });menu.show();
    }
    private void attachmentsMenu(View anchor){
        PopupMenu menu=new PopupMenu(context,anchor);
        menu.getMenu().add("图片");menu.getMenu().add("文件");
        boolean local=home!=null&&BuildConfig.NOTES_EDITION;
        if(local)menu.getMenu().add("从书库添加 PDF");
        if(!local||!HomeThreads.standalone(session.documentTitle)){
            menu.getMenu().add("当前文档原 PDF");menu.getMenu().add("截取当前页");
        }
        menu.getMenu().add("从剪贴板暂存选文");
        menu.setOnMenuItemClickListener(item->{
            if(session.busy||session.importing){toast("请等当前操作完成");return true;}
            String s=item.getTitle().toString();
            if(s.equals("当前文档原 PDF")){session.attachCurrentDocument(session.documentTitle,false);return true;}
            if(home!=null){saveDraft();home.attachment(s,session);return true;}
            if(s.equals("截取当前页")){if(!NoteinAccessService.captureCurrentPage())toast("请在设置中开启 Notein 文档关联服务");return true;}
            saveDraft();external(true);
            context.startActivity(new Intent(context,ChatActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("action",s.equals("图片")?"image":s.equals("文件")?"file":"clipboard").putExtra("document",session.documentTitle));return true;
        });menu.show();
    }
    private void showDialog(androidx.appcompat.app.AlertDialog dialog){if(home==null)dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);dialog.show();}
    private void update(){
        if(home!=null&&session!=null)home.updateTitle();
        if(root==null)return;status.setText(session.status);send.setText(session.busy?"■":"↑");send.setContentDescription(session.busy?"停止回答":"发送问题");send.setEnabled(!session.importing);
        {Config c=new Config(context);String modelLabel=ApiPresets.label(c.model()).replace("V4.1 Flash","Flash")+"  ·  "+ApiPresets.effortLabel(c.effort()).split(" · ")[0];modelBadge.setText(modelLabel);modelBadge.setContentDescription("当前模型与思考强度："+modelLabel);}
        if(home!=null)emptyArt.setVisibility(session.history.length()==0&&session.pendingQuestion.isEmpty()&&!session.busy?View.VISIBLE:View.GONE);
        String message=session.status;boolean routine=message.isEmpty()||message.startsWith("已恢复上次对话")||message.startsWith("回答完成")||message.startsWith("已暂存 ")||message.startsWith("已关联原 PDF")||message.startsWith("当前原 PDF 已在对话中")||message.startsWith("附件已就绪");
        if(BuildConfig.PHONE_EDITION&&message.startsWith("复制选文后"))routine=true;
        boolean statusNeeded=session.busy||session.importing||!routine;
        status.setVisibility(statusNeeded&&!session.busy&&!message.isEmpty()?View.VISIBLE:View.GONE);
        if(wasBusy!=session.busy)restoreDraft();wasBusy=session.busy;
        StringBuilder attachmentPaths=new StringBuilder();for(Attachment a:session.attachments)attachmentPaths.append(a.path);
        String next=session.excerpts.toString()+session.sourceDraft+attachmentPaths;
        if(!next.equals(signature)){signature=next;items.removeAllViews();
            for(int i=0;i<session.excerpts.size();i++){final int index=i;String text=session.excerpts.get(i);
                chip("选文 "+(i+1)+" · "+(text.length()>12?text.substring(0,12)+"…":text),()->showDialog(new androidx.appcompat.app.AlertDialog.Builder(context).setTitle("临时选文 "+(index+1)).setMessage(text).setNegativeButton("保留",null).setPositiveButton("移除",(d,w)->{if(!session.busy){session.excerpts.remove(index);session.save();update();}}).create()));
            }
            if(!session.sourceDraft.isEmpty())chip("已有选文",()->showDialog(new androidx.appcompat.app.AlertDialog.Builder(context).setTitle("已有选文").setMessage(session.sourceDraft).setNegativeButton("保留",null).setPositiveButton("移除",(d,w)->{if(!session.busy){session.sourceDraft="";session.save();update();}}).create()));
            boolean photos=false;for(Attachment a:session.attachments){if(a.image){photo(a,session);photos=true;}else chip("文件 · "+(a.name.length()>16?a.name.substring(0,16)+"…":a.name),()->showDialog(new androidx.appcompat.app.AlertDialog.Builder(context).setTitle(a.name).setMessage("待发送附件；点发送后上传。").setNegativeButton("保留",null).setPositiveButton("移除",(d,w)->{if(!session.busy&&!session.importing){session.attachments.remove(a);session.save();update();}}).create()));}
            resizePhotoStrip();
            itemScroll.setVisibility(items.getChildCount()==0?View.GONE:View.VISIBLE);
        }
        if(!renderPending){renderPending=true;handler.postDelayed(()->{renderPending=false;render();},120);}
    }
    private void resizePhotoStrip(){
        boolean photos=false;for(int n=0;n<items.getChildCount();n++){View child=items.getChildAt(n);if("photo".equals(child.getTag())){photos=true;int size=imeActive?60:76;child.getLayoutParams().height=dp(size);child.getLayoutParams().width=dp(size);View picture=((FrameLayout)child).getChildAt(0);picture.getLayoutParams().width=dp(size-10);picture.getLayoutParams().height=dp(size-10);child.requestLayout();}}
        itemScroll.getLayoutParams().height=dp(photos?(imeActive?60:76):38);itemScroll.requestLayout();
    }
    private void removePhoto(Attachment attachment,Session owner){
        if(owner.busy||owner.importing){toast("请等当前操作完成后再移除");return;}
        owner.attachments.remove(attachment);owner.save();owner.changed();
    }
    private void photo(Attachment attachment,Session owner){
        FrameLayout tile=new FrameLayout(context);tile.setTag("photo");LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(76),dp(76));lp.setMargins(0,0,dp(8),0);items.addView(tile,lp);
        ImageView image=new ImageView(context);image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setBackground(Ui.bg(FishTheme.pale(context),12,context));image.setClipToOutline(true);
        image.setContentDescription("预览图片："+attachment.name);FrameLayout.LayoutParams picture=new FrameLayout.LayoutParams(dp(66),dp(66),Gravity.LEFT|Gravity.BOTTOM);picture.bottomMargin=dp(4);tile.addView(image,picture);
        ImagePreview.load(image,attachment.path,dp(100));image.setOnClickListener(v->previewPhoto(attachment,owner));
        TextView remove=icon("×","移除图片："+attachment.name,v->removePhoto(attachment,owner));remove.setTextSize(20);remove.setTextColor(Color.WHITE);remove.setBackground(Ui.bg(0xCC33415C,20,context));
        tile.addView(remove,new FrameLayout.LayoutParams(dp(32),dp(32),Gravity.RIGHT|Gravity.TOP));
    }
    private void previewPhoto(Attachment attachment,Session owner){
        releaseKeyboard();ImageView image=new ImageView(context);image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setAdjustViewBounds(true);image.setContentDescription("图片预览："+attachment.name);
        FrameLayout frame=new FrameLayout(context);frame.setPadding(dp(12),dp(8),dp(12),dp(8));
        int height=Math.min(dp(480),(int)(manager.getMaximumWindowMetrics().getBounds().height()*.62));frame.addView(image,new FrameLayout.LayoutParams(-1,height));ImagePreview.load(image,attachment.path,1600);
        var dialog=new androidx.appcompat.app.AlertDialog.Builder(context).setTitle("图片预览").setView(frame).setNegativeButton("关闭",null).setPositiveButton("移除图片",(d,w)->removePhoto(attachment,owner)).create();showDialog(dialog);
        dialog.getWindow().setLayout(Math.min(dp(620),manager.getMaximumWindowMetrics().getBounds().width()-dp(32)),-2);
    }
    private void chip(String text,Runnable click){TextView view=Ui.label(context,text,11);view.setTextColor(accent);view.setPadding(dp(10),dp(6),dp(10),dp(6));view.setBackground(Ui.bg(FishTheme.pale(context),10,context));view.setOnClickListener(v->click.run());LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(32));lp.setMargins(0,0,dp(6),0);items.addView(view,lp);}
    private void render(){if(ready&&root!=null){
        var shown=session;var target=web;
        target.evaluateJavascript("document.body.classList.toggle('night',"+night+");window.renderChat("+session.display()+","+JSONObject.quote(session.reasoning)+","+session.busy+")",
                v->{if(root!=null&&web==target&&session==shown&&target.getAlpha()==0)target.setAlpha(1);});
    }}
    private void toast(String message){Toast.makeText(context,message,Toast.LENGTH_SHORT).show();}
}
