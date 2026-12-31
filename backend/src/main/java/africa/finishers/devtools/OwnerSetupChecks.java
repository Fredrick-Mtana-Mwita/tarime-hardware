package africa.finishers.devtools;

import java.util.*;
import java.util.regex.Pattern;

/** Pure, side-effect-free checks for production owner setup. Messages never contain secret values. */
public final class OwnerSetupChecks {
    private OwnerSetupChecks(){}
    public static final List<String> REQUIRED=List.of("FPA_DB_URL","FPA_DB_USER","FPA_DB_PASSWORD","FPA_STAFF_MFA_KEY");
    private static final Set<String> LOOPBACK=Set.of("127.0.0.1","localhost","::1");
    private static final Set<String> SAFE_SSL=Set.of("require","verify-ca","verify-full");
    private static final Pattern URL=Pattern.compile("jdbc:postgresql://(\\[[0-9A-Fa-f:]+\\]|[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?)(:([0-9]{1,5}))?/([A-Za-z0-9_.-]+)(\\?(.*))?");

    /** A validated connection target. Holds no credentials. */
    public record Target(String url,String host,int port,String database,boolean loopback,String sslMode){}

    /** Names of required variables that are absent or blank, in declaration order. */
    public static List<String> missing(Map<String,String> env){
        List<String> out=new ArrayList<>();
        for(String name:REQUIRED){String value=env.get(name);if(value==null||value.isBlank())out.add(name);}
        return out;
    }
    public static void requireAll(Map<String,String> env){
        var gone=missing(env);
        if(!gone.isEmpty())throw new IllegalStateException("Missing required environment variable(s): "+String.join(", ",gone)+". Production setup reads configuration from environment variables only.");
    }
    /** FPA_STAFF_MFA_KEY must be base64 of exactly 32 bytes. */
    public static boolean validKey(String key){
        if(key==null)return false;
        try{return Base64.getDecoder().decode(key).length==32;}catch(IllegalArgumentException e){return false;}
    }
    public static void requireValidKey(String key){
        if(!validKey(key))throw new IllegalStateException("FPA_STAFF_MFA_KEY is not valid: it must be base64 of exactly 32 bytes and equal the key the live application uses.");
    }
    /** Parses jdbc:postgresql://host[:port]/database[?options] and enforces the SSL rule for non-loopback hosts. */
    public static Target parseTarget(String url){
        if(url==null||!url.equals(url.strip()))throw new IllegalArgumentException("FPA_DB_URL must look like jdbc:postgresql://host[:port]/database[?options].");
        var m=URL.matcher(url);
        if(!m.matches())throw new IllegalArgumentException("FPA_DB_URL must look like jdbc:postgresql://host[:port]/database[?options], without credentials in it.");
        String host=m.group(1);if(host.startsWith("["))host=host.substring(1,host.length()-1);
        int port=5432;
        if(m.group(4)!=null){port=Integer.parseInt(m.group(4));if(port<1||port>65535)throw new IllegalArgumentException("FPA_DB_URL has an invalid port.");}
        String database=m.group(5);
        Map<String,String> options=new HashMap<>();
        if(m.group(7)!=null){
            if(m.group(7).isEmpty())throw new IllegalArgumentException("FPA_DB_URL has an empty options list.");
            for(String pair:m.group(7).split("&",-1)){
                int eq=pair.indexOf('=');
                if(eq<=0)throw new IllegalArgumentException("FPA_DB_URL has a malformed option.");
                String name=pair.substring(0,eq).toLowerCase(Locale.ROOT);
                if(name.equals("user")||name.equals("password"))throw new IllegalArgumentException("FPA_DB_URL must not contain credentials; use FPA_DB_USER and FPA_DB_PASSWORD.");
                if(name.equals("sslfactory")||name.equals("sslfactoryarg"))throw new IllegalArgumentException("FPA_DB_URL must not override the SSL factory.");
                if(options.put(name,pair.substring(eq+1))!=null)throw new IllegalArgumentException("FPA_DB_URL repeats the option '"+name+"'.");
            }
        }
        boolean loopback=LOOPBACK.contains(host.toLowerCase(Locale.ROOT));
        String ssl=options.get("sslmode");
        if(!loopback&&(ssl==null||!SAFE_SSL.contains(ssl)))
            throw new IllegalArgumentException("Refusing a non-local database without TLS: FPA_DB_URL must contain sslmode=require, sslmode=verify-ca or sslmode=verify-full.");
        return new Target(url,host,port,database,loopback,ssl);
    }
}
