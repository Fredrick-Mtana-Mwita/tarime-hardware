package africa.finishers.identity.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;

/** Eight characters that are easy to read out over the phone: no 0, 1, I, L or O. */
public final class ResetCode {
    private static final String LETTERS="23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final SecureRandom RANDOM=new SecureRandom();
    private ResetCode(){}
    public static String generate(){
        var code=new StringBuilder();
        for(int i=0;i<8;i++){if(i==4)code.append('-');code.append(LETTERS.charAt(RANDOM.nextInt(LETTERS.length())));}
        return code.toString();
    }
    /** Small letters, spaces and dashes do not matter. */
    public static String hash(String code){
        String plain=code==null?"":code.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]","");
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(plain.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException exception){throw new IllegalStateException(exception);}
    }
}
