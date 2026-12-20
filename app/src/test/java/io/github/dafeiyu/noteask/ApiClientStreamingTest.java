package io.github.dafeiyu.noteask;
import org.junit.Test;
import static org.junit.Assert.*;
import org.json.JSONObject;
import java.net.ServerSocket;
import java.net.InetAddress;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.*;
import java.nio.charset.StandardCharsets;

public class ApiClientStreamingTest {
    @Test public void consumesResponsesSseThroughRealHttpConnection()throws Exception{
        ServerSocket server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"));ExecutorService executor=Executors.newSingleThreadExecutor();
        Future<?> served=executor.submit(()->{try(var socket=server.accept()){
            BufferedReader reader=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8));int length=0;String line;while((line=reader.readLine())!=null&&!line.isEmpty())if(line.toLowerCase().startsWith("content-length:"))length=Integer.parseInt(line.substring(15).trim());for(int i=0;i<length;i++)reader.read();
            byte[] b=("event: response.output_text.delta\ndata: {\"type\":\"response.output_text.delta\",\"delta\":\"测试\"}\n\nevent: response.completed\ndata: {\"type\":\"response.completed\"}\n\n").getBytes(StandardCharsets.UTF_8);
            socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: "+b.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));socket.getOutputStream().write(b);socket.getOutputStream().flush();
        }catch(Exception e){throw new RuntimeException(e);}});
        try{StringBuilder answer=new StringBuilder();String finish=new ApiClient().run("http://127.0.0.1:"+server.getLocalPort()+"/responses","test-placeholder",new JSONObject(),(text,reasoning)->answer.append(text));assertEquals("测试",answer.toString());assertEquals("stop",finish);served.get(5,TimeUnit.SECONDS);}finally{server.close();executor.shutdownNow();}
    }
}
