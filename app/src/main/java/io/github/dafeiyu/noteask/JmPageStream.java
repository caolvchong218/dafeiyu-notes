package io.github.dafeiyu.noteask;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Read at most two compressed pages concurrently. Decoding and writing stay ordered and single-threaded. */
final class JmPageStream implements AutoCloseable {
    interface Source {byte[] load(int index)throws IOException;}
    private final Source source;
    private final int count;
    private int issued;
    private final ExecutorService io;
    private final ArrayDeque<Future<byte[]>> pending=new ArrayDeque<>();
    JmPageStream(int count,Source source){
        this.source=source;this.count=count;
        io=Executors.newFixedThreadPool(2,r->new Thread(r,"book-page"));
        issue();issue();
    }
    private void issue(){
        if(issued>=count)return;
        int index=issued++;pending.add(io.submit(()->source.load(index)));
    }
    byte[] next()throws IOException{
        if(pending.isEmpty())throw new EOFException();
        try{
            byte[] page=pending.element().get();
            pending.remove();issue();return page;
        }catch(InterruptedException stopped){
            Thread.currentThread().interrupt();throw new InterruptedIOException("下载已停止。");
        }catch(ExecutionException failed){
            Throwable reason=failed.getCause();
            if(reason instanceof IOException e)throw e;
            if(reason instanceof OutOfMemoryError e)throw e;
            throw new IOException("图片读取失败。",reason);
        }
    }
    @Override public void close(){
        for(var task:pending)task.cancel(true);
        pending.clear();io.shutdownNow();
    }
}
