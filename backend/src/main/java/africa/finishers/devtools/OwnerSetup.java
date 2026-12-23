package africa.finishers.devtools;

import africa.finishers.identity.domain.Totp;
import africa.finishers.identity.domain.RecoveryCodes;
import africa.finishers.identity.infrastructure.StaffSecretVault;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.flywaydb.core.Flyway;
import java.io.Console;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/**
 * Interactive first-Owner enrollment, for the local development database or, when asked for explicitly, for the
 * hosted Neon database. No HTTP bootstrap, default password or loggable secret arguments.
 */
public final class OwnerSetup {
    private OwnerSetup(){}

    /** The private terminal; tests supply their own answers. */
    interface Terminal { void print(String format,Object... values); String ask(String prompt); char[] askHidden(String prompt); }
    /** Where the authenticator encryption key comes from. Local setup may save a new one; hosted setup never writes a file. */
    interface KeySource { String get() throws java.io.IOException; }
    record Hosted(String url,String user,String password) { @Override public String toString(){return "Hosted[redacted]";} }

    private static Terminal terminal(Console console){
        return new Terminal(){
            public void print(String format,Object... values){console.printf(format,values);}
            public String ask(String prompt){return console.readLine("%s",prompt);}
            public char[] askHidden(String prompt){return console.readPassword("%s",prompt);}
        };
    }

    /**
     * Turns Neon's connection string into the settings the server uses. Only Neon addresses are accepted, the pooled
     * address is swapped for the direct one that migrations need, and the server's certificate is always verified.
     */
    static Hosted hosted(String connectionString){
        var problem=new IllegalArgumentException("That is not a Neon connection string. In Neon press Connect and copy the text starting with postgresql://");
        String text=connectionString==null?"":connectionString.strip();
        if(text.startsWith("psql "))text=text.substring(5).strip();
        if(text.length()>1&&text.startsWith("'")&&text.endsWith("'"))text=text.substring(1,text.length()-1);
        java.net.URI uri;
        try{uri=new java.net.URI(text);}catch(java.net.URISyntaxException e){throw problem;}
        String host=uri.getHost(),login=uri.getRawUserInfo(),database=uri.getRawPath();
        if(!("postgresql".equals(uri.getScheme())||"postgres".equals(uri.getScheme()))||host==null||login==null||database==null
                ||!host.toLowerCase(Locale.ROOT).matches("[a-z0-9-]+([.][a-z0-9-]+)*[.]neon[.]tech")||(uri.getPort()!=-1&&uri.getPort()!=5432)
                ||!database.matches("/[A-Za-z0-9_-]{1,63}"))throw problem;
        int colon=login.indexOf(':');
        if(colon<1||colon==login.length()-1)throw problem;
        String user,password;
        try{user=decode(login.substring(0,colon));password=decode(login.substring(colon+1));}catch(IllegalArgumentException e){throw problem;}
        String direct=host.toLowerCase(Locale.ROOT).replaceFirst("-pooler[.]",".");
        return new Hosted("jdbc:postgresql://"+direct+database+"?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory",user,password);
    }
    private static String decode(String value){return java.net.URLDecoder.decode(value.replace("+","%2B"),java.nio.charset.StandardCharsets.UTF_8);}
    private static String newKey(){
        byte[] bytes=new byte[32];new java.security.SecureRandom().nextBytes(bytes);
        try{return Base64.getEncoder().encodeToString(bytes);}finally{Arrays.fill(bytes,(byte)0);}
    }

    /** Creates the first Owner in the hosted database and shows the settings to enter in Render. Nothing is written to disk. */
    public static void hostedMain() throws Exception {
        Console console=System.console();
        if(console==null)throw new IllegalStateException("Owner setup requires a private interactive terminal. Run scripts/setup-production-owner.ps1 in IntelliJ's Terminal.");
        Terminal terminal=terminal(console);
        terminal.print("This creates the first Owner in the LIVE Neon database. Keep this window private and do not share or record it.%n");
        char[] typed=terminal.askHidden("Paste the Neon connection string (it stays hidden), then press Enter: ");
        Hosted target;
        try{target=hosted(typed==null?"":new String(typed));}finally{if(typed!=null)Arrays.fill(typed,'\0');}
        String key=newKey();
        // The same migrations the server runs, never the development samples.
        Flyway.configure().dataSource(target.url(),target.user(),target.password())
                .defaultSchema("app").schemas("app").locations("classpath:db/migration").cleanDisabled(true).load().migrate();
        try(Connection connection=DriverManager.getConnection(target.url(),target.user(),target.password())){
            connection.setAutoCommit(false);
            try{
                enroll(connection,terminal,()->key);
                terminal.print("%nEnter these in Render under tarime-api > Environment. FPA_STAFF_MFA_KEY is shown only once: also keep it in a password manager.%n%n");
                terminal.print("FPA_DB_URL=%s%nFPA_DB_USER=%s%nFPA_DB_PASSWORD=(the password from your Neon connection string)%nFPA_STAFF_MFA_KEY=%s%n%n",target.url(),target.user(),key);
                if(!"SAVED".equals(terminal.ask("Type SAVED after saving the key; any other response cancels enrollment: ")))throw new IllegalStateException("Enrollment cancelled. No Owner was created; discard the codes and key shown above.");
                connection.commit();
                terminal.print("%nOwner enrolled. After Render is running, open /#/staff/login on the live site.%nWait for the next authenticator code before signing in, then close this window.%n");
            }catch(Exception exception){connection.rollback();throw exception;}
        }
    }

    public static void main(String[] args) throws Exception {
        Console console=System.console();
        if(console==null)throw new IllegalStateException("Owner setup requires a private interactive terminal. Run scripts/setup-owner.ps1 in IntelliJ's Terminal.");
        Path root=Path.of("").toAbsolutePath().normalize(),file=root.resolve("backend/.env");
        if(!Files.isRegularFile(root.resolve("scripts/setup-local-db.py"))||!Files.isRegularFile(file))throw new IllegalStateException("Run from the finishers-app folder after local database setup.");
        Properties settings=new Properties();try(var reader=Files.newBufferedReader(file)){settings.load(reader);}
        String url=settings.getProperty("FPA_DB_URL",""),user=settings.getProperty("FPA_DB_USER","");
        if(!url.matches("jdbc:postgresql://127[.]0[.]0[.]1:[0-9]+/finishers_dev")||!user.equals("finishers_dev"))throw new IllegalStateException("This enrollment tool accepts only the project-owned local development database.");
        Flyway.configure().dataSource(url,user,settings.getProperty("FPA_DB_PASSWORD"))
                .defaultSchema("app").schemas("app").locations("classpath:db/migration","classpath:db/dev")
                .cleanDisabled(true).load().migrate();
        try(Connection connection=DriverManager.getConnection(url,user,settings.getProperty("FPA_DB_PASSWORD"))){
            connection.setAutoCommit(false);
            try{
                Terminal terminal=terminal(console);
                enroll(connection,terminal,()->localKey(file,settings));
                Files.writeString(file,"\nFPA_STAFF_RECOVERY_ENABLED=true\n",StandardOpenOption.APPEND);
                connection.commit();terminal.print("%nOwner enrolled. Restart Full Stack - local, then open /#/staff/login. Wait for the next authenticator code before signing in.%n");
            }catch(Exception exception){connection.rollback();throw exception;}
        }
    }
    private static String localKey(Path file,Properties settings) throws java.io.IOException {
        String key=System.getenv("FPA_STAFF_MFA_KEY");
        if(key==null||key.isBlank())key=settings.getProperty("FPA_STAFF_MFA_KEY","");
        if(key.isBlank()){key=newKey();Files.writeString(file,"\nFPA_STAFF_MFA_KEY="+key+"\n",StandardOpenOption.APPEND);}
        return key;
    }

    /** Asks for the Owner's details and writes the account. The caller commits, or rolls everything back. */
    static void enroll(Connection connection,Terminal console,KeySource keys) throws Exception {
        try(var lock=connection.createStatement()){lock.execute("SELECT pg_advisory_xact_lock(735492001)");}
        try(var query=connection.createStatement();var rows=query.executeQuery("SELECT count(*) FROM app.staff_accounts")){
            rows.next();if(rows.getLong(1)!=0)throw new IllegalStateException("Staff accounts already exist. Enrollment stopped; existing accounts and credentials were preserved.");
        }
        console.print("Create the first named Owner. Secrets are shown only in this terminal; do not record or share this session.%n");
        String name=required(console.ask("Owner full name: ")),username=required(console.ask("Staff username (3–60 lowercase letters/digits/dot/underscore/hyphen): ")).toLowerCase(Locale.ROOT);
        if(name.length()<2||name.length()>100||name.chars().anyMatch(Character::isISOControl)||!username.matches("[a-z0-9][a-z0-9._-]{2,59}"))throw new IllegalArgumentException("Invalid Owner name or username.");
        char[] entered=console.askHidden("Create a private password (12–128 characters): "),again=console.askHidden("Repeat password: ");
        if(entered==null||again==null)throw new IllegalStateException("Setup cancelled.");
        String hash;
        try{
            if(entered.length<12||entered.length>128||!Arrays.equals(entered,again))throw new IllegalArgumentException("Passwords do not match or have invalid length.");
            var passwords=new DelegatingPasswordEncoder("pbkdf2",Map.of("pbkdf2",Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8()));
            hash=passwords.encode(new String(entered));
        }finally{Arrays.fill(entered,'\0');Arrays.fill(again,'\0');}
        // Approved setup policy: authenticator plus ten single-use offline codes.
        boolean recovery=true;
        console.print("Owner recovery uses ten offline codes, each usable once with your password, expiring after 365 days.%n");
        UUID id=UUID.randomUUID();byte[] secret=Totp.newSecret();
        String key=keys.get();
        if(Base64.getDecoder().decode(key).length!=32)throw new IllegalStateException("The configured MFA encryption key is invalid; it was not overwritten.");
        String encoded=new StaffSecretVault(key).encrypt(id,secret);
        console.print("%nAdd an authenticator entry: Tarime Hardware / %s%nManual setup key: %s%nTime based, SHA1, 6 digits, 30-second interval.%n",username,Totp.base32(secret));
        char[] typed=console.askHidden("Enter the current six-digit authenticator code to finish enrollment: ");
        long step;
        try{step=Totp.match(secret,typed==null?"":new String(typed),Instant.now().getEpochSecond(),-1);}
        finally{Arrays.fill(secret,(byte)0);if(typed!=null)Arrays.fill(typed,'\0');}
        if(step<0)throw new IllegalArgumentException("Authenticator verification failed. No Owner account was created.");
        try(var statement=connection.prepareStatement("INSERT INTO app.staff_accounts(id,username,name,role,password_hash,password_change_required,mfa_secret_encrypted,mfa_last_step) VALUES(?,?,?,'OWNER',?,false,?,?)")){
            statement.setObject(1,id);statement.setString(2,username);statement.setString(3,name);statement.setString(4,hash);statement.setString(5,encoded);statement.setLong(6,step);statement.executeUpdate();
        }
        List<String> codes=recovery?RecoveryCodes.generate():List.of();
        for(String code:codes)try(var statement=connection.prepareStatement("INSERT INTO app.staff_recovery_codes(staff_id,code_hash,expires_at) VALUES(?,?,now()+interval '365 days')")){
            statement.setObject(1,id);statement.setString(2,RecoveryCodes.hash(code));statement.executeUpdate();
        }
        try(var statement=connection.prepareStatement("INSERT INTO app.audit_events(event_id,occurred_at,actor_id,actor_type,event_type,target_type,target_reference) VALUES(?,now(),?,'STAFF','OWNER_ENROLLED','STAFF_ACCOUNT',?)")){
            statement.setObject(1,UUID.randomUUID());statement.setObject(2,id);statement.setString(3,id.toString());statement.executeUpdate();
        }
        if(recovery){
            console.print("%nSave these recovery codes in a private offline location. Each code works once, together with your password:%n");
            codes.forEach(code->console.print("%s%n",code));
            if(!"SAVED".equals(console.ask("Type SAVED after securely saving the codes; any other response cancels enrollment: ")))throw new IllegalStateException("Enrollment cancelled. No Owner was created; discard the displayed codes.");
        }
    }
    private static String required(String value){if(value==null)throw new IllegalStateException("Setup cancelled.");return value.strip();}
}
