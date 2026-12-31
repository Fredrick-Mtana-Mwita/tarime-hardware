package africa.finishers;

import africa.finishers.identity.domain.StaffRole;
import africa.finishers.identity.domain.Totp;
import africa.finishers.identity.infrastructure.StaffSecretVault;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import java.time.Clock;
import java.util.Base64;
import java.util.UUID;

/**
 * Creates synthetic staff accounts for integration tests. Every staff member needs an authenticator, so by default the
 * account is created with an enrolled one (a random secret encrypted with the test key) and a matching current code is
 * available through {@link Account#code}. Pass {@code enrolled=false} for the new-account / reset state.
 */
final class StaffFixtures {
    private StaffFixtures(){}
    /** Test-only key; real keys come from FPA_STAFF_MFA_KEY and are never committed. */
    static final String MFA_KEY=Base64.getEncoder().encodeToString(new byte[32]);
    static final StaffSecretVault VAULT=new StaffSecretVault(MFA_KEY);

    static void configure(DynamicPropertyRegistry registry){registry.add("FPA_STAFF_MFA_KEY",()->MFA_KEY);}

    record Account(UUID id,String username,StaffRole role,byte[] secret,JdbcTemplate jdbc,Clock clock) {
        boolean enrolled(){return secret!=null;}
        /**
         * A currently valid code. A used code is rejected as a replay, so the stored counter is cleared first; this lets a test
         * sign the same account in several times. Tests of replay protection call {@link #rawCode()} instead.
         */
        String code(){jdbc.update("UPDATE app.staff_accounts SET mfa_last_step=-1 WHERE id=?",id);return rawCode();}
        String rawCode(){return Totp.code(secret,clock.instant().getEpochSecond()/30,6);}
        String code(long stepOffset){return Totp.code(secret,clock.instant().getEpochSecond()/30+stepOffset,6);}
    }

    /** "finance-" becomes "Finance", so a role reads "Finance OWNER" as the suites expect. */
    private static String label(String prefix){String word=prefix.replaceAll("-$","");return Character.toUpperCase(word.charAt(0))+word.substring(1);}
    static Account insert(JdbcTemplate jdbc,PasswordEncoder passwords,Clock clock,String prefix,StaffRole role,String password,boolean temporaryPassword,boolean enrolled){
        UUID id=UUID.randomUUID();String username=prefix+id;byte[] secret=enrolled?Totp.newSecret():null;
        jdbc.update("INSERT INTO app.staff_accounts(id,username,name,role,password_hash,password_change_required,mfa_secret_encrypted) VALUES(?,?,?,?,?,?,?)",
                id,username,label(prefix)+" "+role,role.name(),passwords.encode(password),temporaryPassword,enrolled?VAULT.encrypt(id,secret):null);
        return new Account(id,username,role,secret,jdbc,clock);
    }
    /** An account with a changed password and an enrolled authenticator: full access once it signs in with a code. */
    static Account insert(JdbcTemplate jdbc,PasswordEncoder passwords,Clock clock,String prefix,StaffRole role,String password){
        return insert(jdbc,passwords,clock,prefix,role,password,false,true);
    }
}
