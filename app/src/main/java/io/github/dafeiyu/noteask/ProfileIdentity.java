package io.github.dafeiyu.noteask;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Date;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;

/** Each profile retains its own private signing key. Only public fingerprints are paired. */
final class ProfileIdentity {
    private static final String ALIAS="noteask-intake-peer-v2";
    private static SSLContext cached;
    static void prepare(Context c){
        Thread t=new Thread(()->{
            try{context(c);}catch(Exception e){android.util.Log.w("NoteIntake","Profile identity unavailable "+e.getClass().getSimpleName());}
        },"notein-pair-identity");t.setDaemon(true);t.start();
    }
    static synchronized SSLContext context(Context c)throws GeneralSecurityException,IOException{
        if(cached!=null)return cached;
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(!store.containsAlias(ALIAS)){
            KeyPairGenerator gen=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore");
            gen.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                .setCertificateSubject(new X500Principal("CN=NoteAsk Local "+ProfileIntake.user()))
                .setCertificateNotBefore(new Date(1577836800000L)).setCertificateNotAfter(new Date(2524608000000L))
                // Conscrypt hashes the TLS transcript before invoking the KeyStore signer.
                .setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA384,KeyProperties.DIGEST_SHA512).build());
            gen.generateKeyPair();
        }
        var entry=(KeyStore.PrivateKeyEntry)store.getEntry(ALIAS,null);
        X509Certificate own=(X509Certificate)entry.getCertificate();
        File publicFile=new File(c.getFilesDir(),"profile-public.sha256");
        Files.write(publicFile.toPath(),pin(own));
        var identity=new Identity(entry.getPrivateKey(),own);
        TrustManager peers=new Pin(new File(c.getFilesDir(),"profile-peer.sha256"));
        SSLContext tls=SSLContext.getInstance("TLSv1.3");
        tls.init(new KeyManager[]{identity},new TrustManager[]{peers},new SecureRandom());
        cached=tls;return tls;
    }
    static boolean paired(Context c){return new File(c.getFilesDir(),"profile-peer.sha256").length()==64;}
    static byte[] pin(X509Certificate leaf)throws GeneralSecurityException{
        return ImportDraft.hex(MessageDigest.getInstance("SHA-256").digest(leaf.getPublicKey().getEncoded())).getBytes(StandardCharsets.US_ASCII);
    }
    private static final class Pin implements X509TrustManager {
        private final File trusted;
        Pin(File file){trusted=file;}
        private void check(X509Certificate[] chain)throws CertificateException{
            if(chain==null||chain.length==0||chain[0]==null||trusted.length()!=64)throw new CertificateException("Peer not paired");
            try{
                chain[0].checkValidity();
                if(!MessageDigest.isEqual(pin(chain[0]),Files.readAllBytes(trusted.toPath())))
                    throw new CertificateException("Unknown peer");
            }catch(IOException|GeneralSecurityException e){throw new CertificateException("Pair verification failed",e);}
        }
        @Override public void checkClientTrusted(X509Certificate[] chain,String auth)throws CertificateException{check(chain);}
        @Override public void checkServerTrusted(X509Certificate[] chain,String auth)throws CertificateException{check(chain);}
        @Override public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
    }
    private static final class Identity extends X509ExtendedKeyManager {
        private final PrivateKey key;
        private final X509Certificate own;
        Identity(PrivateKey key,X509Certificate cert){this.key=key;own=cert;}
        private String alias(String type){return type!=null&&type.startsWith("EC")?ALIAS:null;}
        private String choose(String[] types){if(types!=null)for(String type:types)if(alias(type)!=null)return ALIAS;return null;}
        @Override public String[] getClientAliases(String type,Principal[] issuers){return alias(type)==null?null:new String[]{ALIAS};}
        @Override public String[] getServerAliases(String type,Principal[] issuers){return getClientAliases(type,issuers);}
        @Override public String chooseServerAlias(String type,Principal[] issuers,Socket socket){return alias(type);}
        @Override public String chooseClientAlias(String[] types,Principal[] issuers,Socket socket){return choose(types);}
        @Override public String chooseEngineServerAlias(String type,Principal[] issuers,SSLEngine engine){return alias(type);}
        @Override public String chooseEngineClientAlias(String[] types,Principal[] issuers,SSLEngine engine){return choose(types);}
        @Override public X509Certificate[] getCertificateChain(String alias){return ALIAS.equals(alias)?new X509Certificate[]{own}:null;}
        @Override public PrivateKey getPrivateKey(String alias){return ALIAS.equals(alias)?key:null;}
    }
}
