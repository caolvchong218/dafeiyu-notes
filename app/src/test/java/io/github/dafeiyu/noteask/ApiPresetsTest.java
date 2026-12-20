package io.github.dafeiyu.noteask;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;

public class ApiPresetsTest {
    @Test public void includesExactlyRequestedOpenAiModels(){assertArrayEquals(new String[]{"gpt-6.2-astra","gpt-6-sol","gpt-6-astra","gpt-6.1-terra"},ApiPresets.models("OpenAI"));assertEquals("deepseek-flash",ApiPresets.models("DeepSeek")[0]);}
    @Test public void credentialsNeverShareAcrossProvidersOrProxyEndpoints(){assertNotEquals(ApiPresets.credentialKey("https://api.deepseek.com"),ApiPresets.credentialKey("https://api.openai.com/v1"));assertNotEquals(ApiPresets.credentialKey("https://api.openai.com/v1"),ApiPresets.credentialKey("https://example.com/v1"));assertEquals(ApiPresets.credentialKey("https://api.openai.com/v1/"),ApiPresets.credentialKey("https://api.openai.com/v1/chat/completions"));}
    @Test public void providerDetectionRequiresExactHost(){assertEquals("自定义",ApiPresets.provider("https://api.openai.com.example.org/v1"));assertEquals("OpenAI",ApiPresets.provider("https://api.openai.com/v1"));}
    @Test public void astraCannotDisableReasoning(){for(String m:new String[]{"gpt-6-astra","gpt-6.2-astra"}){assertFalse(Arrays.asList(ApiPresets.efforts(m)).contains("none"));try{ApiPresets.validateEffort(m,"none");fail();}catch(IllegalArgumentException expected){}}}
    @Test public void terraAndSolCanDisableReasoning(){assertEquals("none",ApiPresets.validateEffort("gpt-6.1-terra","none"));assertEquals("none",ApiPresets.validateEffort("gpt-6-sol","none"));}
    @Test public void deepseekOffersActualEfforts(){assertArrayEquals(new String[]{"none","low","high","max"},ApiPresets.efforts("deepseek-flash"));}
}
