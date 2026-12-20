package io.github.dafeiyu.noteask;

import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.SSLException;
import org.json.*;

/** Metadata-only connectivity check; never uploads notes or requests generation. */
final class ConnectionProbe {
    static String tlsFailure(SSLException error){
        String detail="TLS 握手未完成。可能与代理分流、节点连接或服务器握手有关；仅凭此错误不能确定是 VPN 故障。";
        Throwable cause=error;
        for(int depth=0;cause!=null&&depth<12;depth++,cause=cause.getCause()){
            if(cause instanceof java.security.cert.CertificateExpiredException||cause instanceof java.security.cert.CertificateNotYetValidException){detail="证书有效期校验失败。请先核对平板日期和时间，再检查服务器证书。";break;}
            if(cause instanceof javax.net.ssl.SSLPeerUnverifiedException){detail="服务器身份验证失败。请检查 API 地址、代理或网络拦截。";break;}
            if(cause instanceof java.security.cert.CertPathValidatorException||cause instanceof java.security.cert.CertificateException)detail="服务器证书未通过系统信任校验。可能是证书链、设备时间或网络拦截，不能直接归因于 VPN。";
            if(cause instanceof java.net.SocketException||cause instanceof java.io.EOFException)detail="TLS 握手期间连接被中断。请检查代理是否覆盖本应用、分流规则与当前节点。";
        }
        // Report categories only: exception messages may contain untrusted server data.
        return "TLS 安全连接失败 · "+error.getClass().getSimpleName()+"\n"+detail+"\n尚未完成 API 鉴权，不能据此判断密钥是否有效。";
    }
    static String result(int status,String body,String model,boolean hasKey)throws Exception{
        if(status==401)return hasKey?"网络已连通；密钥未通过验证（HTTP 401）。请检查当前服务商的密钥。":"网络已连通；尚未填写密钥。填写后可继续验证账户和模型。";
        if(status==403)return "网络已连通；服务拒绝访问（HTTP 403）。请检查账户权限、服务地区或网络出口限制。";
        if(status==429)return "网络已连通；接口限流或额度受限（HTTP 429）。";
        if(status>=300&&status<400)return "服务器返回重定向，未跟随跳转。请检查 API 地址或网络登录页面。";
        if(status!=200)return "服务器有响应（HTTP "+status+"），模型列表接口未成功。请检查 API 地址和服务状态。";
        JSONArray models=new JSONObject(body).optJSONArray("data");if(models==null)return "服务器有响应，但内容不是预期的模型列表。请检查 API 地址或网络拦截。";
        for(int i=0;i<models.length();i++)if(model.equals(models.getJSONObject(i).optString("id")))return "连接成功 · 密钥验证通过 · 当前模型可见。\n模型："+ApiPresets.label(model)+"\n未执行生成；实际调用仍取决于余额和模型权限。";
        return "网络与密钥验证通过；当前模型未出现在账户模型列表中，请检查模型权限或选择其他模型。";
    }
    static String run(String base,String model,String token){
        long start=System.nanoTime();HttpURLConnection c=null;String host="";
        try{
            String endpoint=ApiProtocol.filesEndpoint(ApiProtocol.selectedEndpoint(base)).replaceFirst("/files$","/models");URL url=new URL(endpoint);host=url.getHost();
            c=(HttpURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestProperty("Accept","application/json");if(!token.isEmpty())c.setRequestProperty("Authorization","Bearer "+token);
            int status=c.getResponseCode();StringBuilder body=new StringBuilder();
            if(status==200)try(Reader reader=new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8)){char[] b=new char[4096];int n;while((n=reader.read(b))!=-1){body.append(b,0,n);if(body.length()>4*1024*1024)throw new IOException("Response too large");}}
            return host+" · "+((System.nanoTime()-start)/1000000)+" ms\n"+result(status,body.toString(),model,!token.isEmpty());
        }catch(UnknownHostException e){return "无法解析 API 域名。请检查网络、DNS 或代理设置。";}
        catch(SSLException e){return host+" · "+((System.nanoTime()-start)/1000000)+" ms\n"+tlsFailure(e);}
        catch(SocketTimeoutException e){return "连接超时。请检查当前网络是否能访问 "+host+"，或稍后再试。";}
        catch(ConnectException e){return "无法连接服务器。请检查网络出口或代理是否正常。";}
        catch(IllegalArgumentException e){return e.getMessage();}
        catch(Exception e){return "连接测试未完成，请检查网络和 API 地址后重试。";}
        finally{if(c!=null)c.disconnect();}
    }
}
