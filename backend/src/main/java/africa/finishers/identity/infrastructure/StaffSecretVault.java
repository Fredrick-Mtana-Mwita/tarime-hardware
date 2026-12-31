package africa.finishers.identity.infrastructure;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import africa.finishers.identity.application.AuthProblem;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

/**
 * Encrypts staff authenticator secrets with the key in {@code FPA_STAFF_MFA_KEY} (32 random bytes, base64).
 * In the {@code prod} profile the server refuses to start without a valid key, so a mistake in the host's settings is found
 * at deploy time instead of when the first person tries to sign in.
 */
@Component
public class StaffSecretVault implements africa.finishers.identity.application.StaffSecrets {
    private final String key;
    @Autowired
    public StaffSecretVault(Environment environment,@Value("${FPA_STAFF_MFA_KEY:}") String key){
        this.key=key;
        if(environment.acceptsProfiles(Profiles.of("prod"))&&!validKey(key))
            throw new IllegalStateException("FPA_STAFF_MFA_KEY must be set to 32 random bytes encoded as base64. See docs/deployment.md.");
    }
    /** For tools and tests that supply a key themselves. */
    public StaffSecretVault(String key){this.key=key;}
    /** True only for a base64 text that decodes to exactly 32 bytes. */
    public static boolean validKey(String value){
        if(value==null||value.isBlank())return false;
        try{return Base64.getDecoder().decode(value.strip()).length==32;}catch(IllegalArgumentException e){return false;}
    }
    @Override public String encrypt(UUID staff,byte[] secret){
        byte[] nonce=new byte[12];new SecureRandom().nextBytes(nonce);
        byte[] encrypted=crypt(Cipher.ENCRYPT_MODE,staff,nonce,secret);
        return Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length+encrypted.length).put(nonce).put(encrypted).array());
    }
    @Override public byte[] decrypt(UUID staff,String stored){
        try{
            byte[] bytes=Base64.getDecoder().decode(stored);
            if(bytes.length<29)throw new IllegalArgumentException();
            byte[] nonce=java.util.Arrays.copyOfRange(bytes,0,12);
            return crypt(Cipher.DECRYPT_MODE,staff,nonce,java.util.Arrays.copyOfRange(bytes,12,bytes.length));
        }catch(IllegalArgumentException e){throw unavailable();}
    }
    private byte[] crypt(int mode,UUID staff,byte[] nonce,byte[] value){
        try{
            if(!validKey(key))throw new IllegalArgumentException();
            byte[] decoded=Base64.getDecoder().decode(key.strip());
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode,new SecretKeySpec(decoded,"AES"),new GCMParameterSpec(128,nonce));
            cipher.updateAAD(staff.toString().getBytes(StandardCharsets.US_ASCII));return cipher.doFinal(value);
        }catch(java.security.GeneralSecurityException|IllegalArgumentException e){throw unavailable();}
    }
    private AuthProblem unavailable(){return new AuthProblem(503,"Staff security setup is unavailable. Contact the system administrator.");}
}
