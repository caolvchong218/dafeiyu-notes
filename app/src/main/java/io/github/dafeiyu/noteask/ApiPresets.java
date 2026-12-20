package io.github.dafeiyu.noteask;

import java.net.URI;
import java.util.Arrays;

/** Verified against provider documentation on 2026-11-26. */
final class ApiPresets {
    static final String[] PROVIDERS={"DeepSeek","OpenAI","自定义"};
    static String provider(String base){try{String h=URI.create(base.trim()).getHost();if("api.deepseek.com".equalsIgnoreCase(h))return "DeepSeek";if("api.openai.com".equalsIgnoreCase(h))return "OpenAI";}catch(Exception ignored){}return "自定义";}
    static String base(String provider){return provider.equals("DeepSeek")?"https://api.deepseek.com":provider.equals("OpenAI")?"https://api.openai.com/v1":"";}
    static String[] models(String provider){return provider.equals("DeepSeek")?new String[]{"deepseek-flash","deepseek-v4-pro"}:provider.equals("OpenAI")?new String[]{"gpt-6.2-astra","gpt-6-sol","gpt-6-astra","gpt-6.1-terra"}:new String[0];}
    static String label(String model){return switch(model){case "deepseek-flash"->"DeepSeek V4.1 Flash";case "deepseek-v4-pro"->"DeepSeek V4 Pro";case "gpt-6.2-astra"->"GPT-6.2 Astra";case "gpt-6-sol"->"GPT-6 Sol";case "gpt-6-astra"->"GPT-6 Astra";case "gpt-6.1-terra"->"GPT-6.1 Terra";default->model;};}
    static String[] efforts(String model){
        if(model.startsWith("deepseek-"))return new String[]{"none","low","high","max"};
        if(model.equals("gpt-6.2-astra")||model.equals("gpt-6-astra"))return new String[]{"low","medium","high","xhigh","max"};
        if(model.equals("gpt-6-sol")||model.equals("gpt-6.1-terra"))return new String[]{"none","low","medium","high","xhigh","max"};
        return new String[]{"default","none","low","medium","high","xhigh","max"};
    }
    static String defaultEffort(String model){return model.startsWith("deepseek-")?"high":model.startsWith("gpt-6")?"medium":"default";}
    static String effortLabel(String effort){return switch(effort){case "none"->"关闭思考";case "low"->"轻量 · Low";case "medium"->"标准 · Medium";case "high"->"深入 · High";case "xhigh"->"更深入 · XHigh";case "max"->"最大 · Max";default->"模型默认";};}
    static String validateEffort(String model,String effort){if(!Arrays.asList(efforts(model)).contains(effort))throw new IllegalArgumentException("该模型不支持所选思考强度，请重新选择");return effort;}
    static String credentialKey(String base){return "token_"+DocumentThreads.key(ApiProtocol.endpoint(base));}
}
