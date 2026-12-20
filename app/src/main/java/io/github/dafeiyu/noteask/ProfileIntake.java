package io.github.dafeiyu.noteask;

import android.content.Context;
import android.content.Intent;
import android.net.*;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import javax.net.ssl.*;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntConsumer;

/** Direct, short-lived transfers over loopback, with mutual TLS and per-profile pinned keys.
 * No shared storage, clipboard, QQ account access, remote relay or LAN binding. */
final class ProfileIntake {
    static final int PROFILE=128, STRIDE=100000;
    private static final int MAGIC=0x57484931, CHUNK=65536;
    private static final Map<String,ImportDraft> pending=new ConcurrentHashMap<>();
    private static final int PORT=39758;
    private static volatile SSLServerSocket server;
    private static int generation;
    private static boolean starting;
    static int user(){return Process.myUid()/STRIDE;}
    private static java.net.InetAddress local()throws IOException{return InetAddress.getByAddress(new byte[]{127,0,0,1});}
    static synchronized void start(Context source){
        if(BuildConfig.PHONE_EDITION||user()!=0||server!=null||starting||!BackgroundControl.enabled(source))return;
        Context app=source.getApplicationContext();int current=++generation;starting=true;
        Thread t=new Thread(()->{
            try(SSLServerSocket listener=(SSLServerSocket)ProfileIdentity.context(app).getServerSocketFactory().createServerSocket()){
                synchronized(ProfileIntake.class){
                    if(current!=generation)return;
                    listener.setReuseAddress(true);listener.setEnabledProtocols(new String[]{"TLSv1.3"});
                    listener.setNeedClientAuth(true);listener.bind(new InetSocketAddress(local(),PORT),3);
                    server=listener;starting=false;
                }
                while(server==listener){
                    try(SSLSocket sock=(SSLSocket)listener.accept()){
                        if(!sock.getInetAddress().isLoopbackAddress())continue;
                        sock.setSoTimeout(4500);sock.setNeedClientAuth(true);sock.startHandshake();
                        sock.setSoTimeout(90000);receive(app,sock);
                    }catch(Exception e){
                        if(server==listener)android.util.Log.i("NoteIntake","Relay ended: "+e.getClass().getSimpleName());
                    }
                }
            }catch(Exception e){android.util.Log.w("NoteIntake","Relay unavailable "+e.getClass().getSimpleName());}
            finally{synchronized(ProfileIntake.class){if(current==generation){starting=false;server=null;}}}
        },"notein-share-bridge");
        t.setDaemon(true);t.start();
    }
    static synchronized void stop(){
        generation++;starting=false;SSLServerSocket old=server;server=null;
        if(old!=null)try{old.close();}catch(IOException ignored){}
    }
    static boolean listening(){return server!=null;}
    static ImportDraft consume(String nonce){return nonce==null?null:pending.remove(nonce);}
    private static void receive(Context c,SSLSocket sock)throws Exception{
        var in=new DataInputStream(new BufferedInputStream(sock.getInputStream()));
        var out=new DataOutputStream(sock.getOutputStream());
        if(in.readInt()!=MAGIC)return;
        int count=in.readInt();if(count<=0||count>IntakeFormats.LIMIT)return;
        out.writeInt(MAGIC);out.flush();
        ImportDraft draft=new ImportDraft();draft.toNotes=ReadingBridge.newTarget(c);
        for(int i=0;i<count;i++){
            String title=in.readUTF();
            if(title.isEmpty()){draft.errors.add("第 "+(i+1)+" 份无法从 QQ 读取");continue;}
            ChunkReader frame=new ChunkReader(in);
            try{draft.read(c,title,frame);}catch(Exception e){
                draft.errors.add("第 "+(i+1)+" 份 · "+IntakeFormats.error(e));
                if(!frame.ended)frame.drain();
            }
        }
        if(!BackgroundControl.enabled(c))throw new IOException("阅读助手已暂停");
        String nonce=UUID.randomUUID().toString();
        pending.put(nonce,draft);
        new Handler(Looper.getMainLooper()).post(()->present(c,nonce,draft));
        for(int tick=0;tick<65&&pending.containsKey(nonce);tick++)Thread.sleep(110);
        out.writeInt(pending.containsKey(nonce)?0:MAGIC);out.flush();
    }
    /** Only after a paired, user-initiated share. A visible, tappable progress chip also handles OEM launch restrictions. */
    private static void present(Context c,String nonce,ImportDraft draft){
        Handler h=new Handler(Looper.getMainLooper());
        if(!BackgroundControl.enabled(c)){pending.remove(nonce);return;}
        var window=c.getSystemService(android.view.WindowManager.class);
        var chip=new android.widget.TextView(c);int pad=Ui.dp(c,16);
        chip.setPadding(pad,Ui.dp(c,11),pad,Ui.dp(c,11));
        chip.setTextSize(15);chip.setTextColor(android.graphics.Color.WHITE);chip.setBackground(Ui.bg(0xff3667e9,20,c));
        chip.setText("正在导入 "+Math.max(1,draft.items.size())+" 份文件");
        var attrs=new android.view.WindowManager.LayoutParams(-2,-2,android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            android.graphics.PixelFormat.TRANSLUCENT);
        attrs.gravity=android.view.Gravity.TOP|android.view.Gravity.CENTER_HORIZONTAL;attrs.y=Ui.dp(c,62);
        Runnable clear=()->{if(chip.isAttachedToWindow())try{window.removeViewImmediate(chip);}catch(Exception ignored){}};
        Runnable open=()->{
            if(!pending.containsKey(nonce)||!BackgroundControl.enabled(c)){clear.run();return;}
            try{c.startActivity(new Intent(c,FileInboxActivity.class).setAction("io.github.dafeiyu.noteask.RELAY")
                .putExtra("relay",nonce).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK|Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));}
            catch(Exception e){android.util.Log.i("NoteIntake","Waiting for user to open prepared share");}
        };
        chip.setOnClickListener(v->open.run());
        try{if(android.provider.Settings.canDrawOverlays(c))window.addView(chip,attrs);}catch(Exception ignored){}
        h.postDelayed(open,260);
        h.postDelayed(new Runnable(){
            int count=0;
            @Override public void run(){
                if(!pending.containsKey(nonce)||!BackgroundControl.enabled(c)||++count>110){clear.run();pending.remove(nonce);return;}
                if(count==4)chip.setText("点此打开刚收到的文件");
                h.postDelayed(this,200);
            }
        },430);
    }
    static void send(Context c,List<Uri> uris,IntConsumer progress)throws IOException{
        if(user()!=PROFILE)throw new IOException("当前空间无法连接主空间的 Notein");
        if(!ProfileIdentity.paired(c))throw new IOException("分身尚未配对，请在主空间完成本机配对");
        try(SSLSocket sock=(SSLSocket)ProfileIdentity.context(c).getSocketFactory().createSocket()){
            sock.setEnabledProtocols(new String[]{"TLSv1.3"});sock.connect(new InetSocketAddress(local(),PORT),3500);
            sock.setSoTimeout(7000);sock.startHandshake();sock.setSoTimeout(90000);
            var out=new DataOutputStream(new BufferedOutputStream(sock.getOutputStream()));
            var in=new DataInputStream(sock.getInputStream());
            out.writeInt(MAGIC);out.writeInt(uris.size());out.flush();
            if(in.readInt()!=MAGIC)throw new IOException("连接验证失败");
            int pos=0;
            for(Uri u:uris){
                progress.accept(++pos);
                String title;InputStream input;
                try{title=IntakeFormats.name(c,u);input=IntakeFormats.open(c,u);}
                catch(Exception e){out.writeUTF("");continue;}
                try(input){out.writeUTF(title);sendChunks(input,out,InboxFiles.MAX_BYTES);}
            }
            out.flush();if(in.readInt()!=MAGIC)throw new IOException("接收回执异常");
        }catch(Exception e){
            android.util.Log.i("NoteIntake","Clone relay: "+e.getClass().getSimpleName());
            throw new IOException("主空间未接通。请在大肥鱼伴读中启动阅读助手，并开启「文档关联」后重试");
        }
    }
    static void sendChunks(InputStream in,DataOutputStream out,long maximum)throws IOException{
        byte[] buf=new byte[CHUNK];long size=0;
        for(;;){
            int n;
            try{n=in.read(buf);}catch(IOException e){out.writeInt(-1);return;}
            if(n<0){out.writeInt(0);return;}
            if(n==0)continue;
            size+=n;if(size>maximum){out.writeInt(-1);return;}
            out.writeInt(n);out.write(buf,0,n);
        }
    }
    static final class ChunkReader extends InputStream {
        private final DataInputStream in;
        private int left;
        private long total;
        boolean ended;
        ChunkReader(DataInputStream source){in=source;}
        @Override public int read()throws IOException{byte[] one=new byte[1];return read(one,0,1)==-1?-1:one[0]&255;}
        @Override public int read(byte[] b,int start,int length)throws IOException{
            if(length==0)return 0;
            if(ended)return -1;
            if(left==0){
                left=in.readInt();
                if(left==0){ended=true;return -1;}
                if(left==-1){ended=true;throw new IOException("文件读取中断或超过 200 MiB");}
                if(left<0||left>CHUNK||(total+=left)>InboxFiles.MAX_BYTES)throw new IOException("传输数据超出范围");
            }
            int n=Math.min(length,left);in.readFully(b,start,n);left-=n;return n;
        }
        void drain()throws IOException{byte[] scratch=new byte[CHUNK];while(read(scratch)!=-1){/* Finish only this frame. */}}
    }
}
