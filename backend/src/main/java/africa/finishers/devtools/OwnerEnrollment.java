package africa.finishers.devtools;

import africa.finishers.identity.domain.RecoveryCodes;
import africa.finishers.identity.domain.Totp;
import africa.finishers.identity.infrastructure.StaffSecretVault;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import java.io.Console;
import java.sql.Connection;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

/** First-Owner enrollment shared by the development and production setup modes. Writes no files itself. */
final class OwnerEnrollment {
    private OwnerEnrollment(){}
    /**
     * @param keySupplier called once the password is accepted; returns the base64 MFA key (validated here)
     * @param beforeCommit run after everything is saved but before commit; a failure rolls the transaction back
     */
    static void run(Console console,Connection connection,Supplier<String> keySupplier,Runnable beforeCommit)throws Exception{
        connection.setAutoCommit(false);
        try{
            try(var lock=connection.createStatement()){lock.execute("SELECT pg_advisory_xact_lock(735492001)");}
            try(var query=connection.createStatement();var rows=query.executeQuery("SELECT count(*) FROM app.staff_accounts")){
                rows.next();if(rows.getLong(1)!=0)throw new IllegalStateException("Staff accounts already exist. Enrollment stopped; existing accounts and credentials were preserved.");
            }
            console.printf("Create the first named Owner. Secrets are shown only in this terminal; do not record or share this session.%n");
            String name=required(console.readLine("Owner full name: ")),username=required(console.readLine("Staff username (3–60 lowercase letters/digits/dot/underscore/hyphen): ")).toLowerCase(Locale.ROOT);
            if(name.length()<2||name.length()>100||name.chars().anyMatch(Character::isISOControl)||!username.matches("[a-z0-9][a-z0-9._-]{2,59}"))throw new IllegalArgumentException("Invalid Owner name or username.");
            char[] entered=console.readPassword("Create a private password (12–128 characters): "),again=console.readPassword("Repeat password: ");
            if(entered==null||again==null)throw new IllegalStateException("Setup cancelled.");
            String hash;
            try{
                if(entered.length<12||entered.length>128||!Arrays.equals(entered,again))throw new IllegalArgumentException("Passwords do not match or have invalid length.");
                var passwords=new DelegatingPasswordEncoder("pbkdf2",Map.of("pbkdf2",Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8()));
                hash=passwords.encode(new String(entered));
            }finally{Arrays.fill(entered,'\0');Arrays.fill(again,'\0');}
            // Approved setup policy: authenticator plus ten single-use offline codes.
            console.printf("Owner recovery uses ten offline codes, each usable once with your password, expiring after 365 days.%n");
            UUID id=UUID.randomUUID();byte[] secret=Totp.newSecret();
            String key=keySupplier.get();
            if(!OwnerSetupChecks.validKey(key))throw new IllegalStateException("The configured MFA encryption key is invalid; it was not overwritten.");
            String encoded=new StaffSecretVault(key).encrypt(id,secret);
            console.printf("%nAdd an authenticator entry: Tarime Hardware / %s%nManual setup key: %s%nTime based, SHA1, 6 digits, 30-second interval.%n",username,Totp.base32(secret));
            char[] typed=console.readPassword("Enter the current six-digit authenticator code to finish enrollment: ");
            long step;
            try{step=Totp.match(secret,typed==null?"":new String(typed),Instant.now().getEpochSecond(),-1);}
            finally{Arrays.fill(secret,(byte)0);if(typed!=null)Arrays.fill(typed,'\0');}
            if(step<0)throw new IllegalArgumentException("Authenticator verification failed. No Owner account was created.");
            try(var statement=connection.prepareStatement("INSERT INTO app.staff_accounts(id,username,name,role,password_hash,password_change_required,mfa_secret_encrypted,mfa_last_step) VALUES(?,?,?,'OWNER',?,false,?,?)")){
                statement.setObject(1,id);statement.setString(2,username);statement.setString(3,name);statement.setString(4,hash);statement.setString(5,encoded);statement.setLong(6,step);statement.executeUpdate();
            }
            List<String> codes=RecoveryCodes.generate();
            for(String code:codes)try(var statement=connection.prepareStatement("INSERT INTO app.staff_recovery_codes(staff_id,code_hash,expires_at) VALUES(?,?,now()+interval '365 days')")){
                statement.setObject(1,id);statement.setString(2,RecoveryCodes.hash(code));statement.executeUpdate();
            }
            try(var statement=connection.prepareStatement("INSERT INTO app.audit_events(event_id,occurred_at,actor_id,actor_type,event_type,target_type,target_reference) VALUES(?,now(),?,'STAFF','OWNER_ENROLLED','STAFF_ACCOUNT',?)")){
                statement.setObject(1,UUID.randomUUID());statement.setObject(2,id);statement.setString(3,id.toString());statement.executeUpdate();
            }
            console.printf("%nSave these recovery codes in a private offline location. Each code works once, together with your password:%n");
            codes.forEach(code->console.printf("%s%n",code));
            if(!"SAVED".equals(console.readLine("Type SAVED after securely saving the codes; any other response cancels enrollment: ")))throw new IllegalStateException("Enrollment cancelled. No Owner was created; discard the displayed codes.");
            beforeCommit.run();
            connection.commit();
        }catch(Exception exception){connection.rollback();throw exception;}
    }
    private static String required(String value){if(value==null)throw new IllegalStateException("Setup cancelled.");return value.strip();}
}
