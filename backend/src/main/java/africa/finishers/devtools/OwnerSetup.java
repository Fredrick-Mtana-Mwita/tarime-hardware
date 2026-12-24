package africa.finishers.devtools;

import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.flywaydb.core.Flyway;
import java.io.Console;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/**
 * Interactive first-Owner enrollment, for the local development database or, when asked for explicitly, for the
 * hosted Neon database. No HTTP bootstrap, default password or loggable secret arguments.
 */
public final class OwnerSetup {
    private OwnerSetup(){}

    /** The private terminal; tests supply their own answers. */
    interface Terminal { void print(String format,Object... values); String ask(String prompt); char[] askHidden(String prompt); }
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
        // Neon's copy button may add psql, DATABASE_URL= or quotes, and some terminals add invisible paste markers.
        String received=connectionString==null?"":connectionString.replaceAll("\\p{Cntrl}(\\[[0-9]+~)?","").strip();
        if(received.isEmpty())throw problem("Nothing was received, so the paste did not reach the script.");
        var found=java.util.regex.Pattern.compile("postgres(?:ql)?://[^\\s'\"]+").matcher(received);
        if(!found.find())throw problem("The "+received.length()+" characters received do not contain postgresql://");
        java.net.URI uri;
        try{uri=new java.net.URI(found.group());}catch(java.net.URISyntaxException e){throw problem("The address contains a character that is not allowed.");}
        String host=uri.getHost(),login=uri.getRawUserInfo(),database=uri.getRawPath();
        if(login==null)throw problem("The user name and password are missing.");
        if(login.contains("***"))throw problem("The password is hidden behind stars. In Neon choose Show password first, then copy.");
        if(host==null||!host.toLowerCase(Locale.ROOT).matches("[a-z0-9-]+([.][a-z0-9-]+)*[.]neon[.]tech")||(uri.getPort()!=-1&&uri.getPort()!=5432))throw problem("The server address does not end in neon.tech.");
        if(database==null||!database.matches("/[A-Za-z0-9_-]{1,63}"))throw problem("The database name is missing or unusual.");
        int colon=login.indexOf(':');
        if(colon<1||colon==login.length()-1)throw problem("The password is missing.");
        String user,password;
        try{user=decode(login.substring(0,colon));password=decode(login.substring(colon+1));}catch(IllegalArgumentException e){throw problem("The password contains an unreadable % code.");}
        String direct=host.toLowerCase(Locale.ROOT).replaceFirst("-pooler[.]",".");
        return new Hosted("jdbc:postgresql://"+direct+database+"?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory",user,password);
    }
    /** Says what is wrong without ever repeating the text, because it contains the password. */
    private static IllegalArgumentException problem(String reason){
        return new IllegalArgumentException(reason+" This is not a complete Neon connection string. In Neon press Connect and copy the text starting with postgresql://");
    }
    private static String clipboard(){
        try{return (String)java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().getData(java.awt.datatransfer.DataFlavor.stringFlavor);}
        catch(Exception|java.awt.AWTError e){return "";}
    }
    private static String decode(String value){return java.net.URLDecoder.decode(value.replace("+","%2B"),java.nio.charset.StandardCharsets.UTF_8);}

    /** Creates the first Owner in the hosted database and shows the settings to enter in Render. Nothing is written to disk. */
    public static void hostedMain() throws Exception {
        Console console=System.console();
        if(console==null)throw new IllegalStateException("Owner setup requires a private interactive terminal. Run scripts/setup-production-owner.ps1 in IntelliJ's Terminal.");
        Terminal terminal=terminal(console);
        terminal.print("This creates the first Owner in the LIVE Neon database. Keep this window private and do not share or record it.%n");
        Hosted target=askHosted(terminal);
        // The same migrations the server runs, never the development samples.
        Flyway.configure().dataSource(target.url(),target.user(),target.password())
                .defaultSchema("app").schemas("app").locations("classpath:db/migration").cleanDisabled(true).load().migrate();
        try(Connection connection=DriverManager.getConnection(target.url(),target.user(),target.password())){
            connection.setAutoCommit(false);
            try{
                enroll(connection,terminal);
                terminal.print("%nEnter these in Render when it asks for the tarime-api settings.%n%n");
                terminal.print("FPA_DB_URL=%s%nFPA_DB_USER=%s%nFPA_DB_PASSWORD=(the password from your Neon connection string)%n",target.url(),target.user());
                connection.commit();
                terminal.print("%nOwner enrolled. After Render is running, open /#/staff/login on the live site.%nSign in there with the username and password you just chose.%n");
            }catch(Exception exception){connection.rollback();throw exception;}
        }
    }

    /** Replaces a forgotten Owner password. Reaching the database itself is the proof that this is the Owner. */
    public static void resetMain(boolean live) throws Exception {
        Console console=System.console();
        if(console==null)throw new IllegalStateException("The password reset requires a private interactive terminal. Run scripts/reset-owner-password.ps1 in IntelliJ's Terminal.");
        Terminal terminal=terminal(console);
        if(live)terminal.print("This changes the Owner password in the LIVE Neon database. Keep this window private.%n");
        Hosted target=live?askHosted(terminal):localDatabase();
        try(Connection connection=DriverManager.getConnection(target.url(),target.user(),target.password())){
            connection.setAutoCommit(false);
            try{reset(connection,terminal);connection.commit();}catch(Exception exception){connection.rollback();throw exception;}
        }
        terminal.print("%nPassword changed. Sign in at /#/staff/login with your username and the new password.%nAny device that was signed in as Owner is now signed out.%n");
    }
    static void reset(Connection connection,Terminal console) throws Exception {
        List<String> owners=new ArrayList<>();
        try(var query=connection.createStatement();var rows=query.executeQuery("SELECT username FROM app.staff_accounts WHERE role='OWNER' ORDER BY username FOR UPDATE")){
            while(rows.next())owners.add(rows.getString(1));
        }catch(SQLException exception){
            if("42P01".equals(exception.getSQLState())||"3F000".equals(exception.getSQLState()))throw new IllegalStateException("This database has not been set up yet. Run the Owner setup script first.");
            throw exception;
        }
        if(owners.isEmpty())throw new IllegalStateException("There is no Owner yet. Run the Owner setup script first.");
        String username=owners.getFirst();
        if(owners.size()>1){
            username=required(console.ask("Owner username ("+String.join(", ",owners)+"): ")).toLowerCase(Locale.ROOT);
            if(!owners.contains(username))throw new IllegalArgumentException("That is not an Owner username. Nothing was changed.");
        }
        console.print("Owner username: %s%n",username);
        String hash=askPassword(console,"Choose a new password");
        try(var statement=connection.prepareStatement("WITH changed AS (UPDATE app.staff_accounts SET password_hash=?,password_change_required=false,session_version=session_version+1 WHERE username=? RETURNING id) INSERT INTO app.audit_events(event_id,occurred_at,actor_id,actor_type,event_type,target_type,target_reference) SELECT gen_random_uuid(),now(),id,'STAFF','OWNER_PASSWORD_RESET','STAFF_ACCOUNT',id::text FROM changed")){
            statement.setString(1,hash);statement.setString(2,username);
            if(statement.executeUpdate()!=1)throw new IllegalStateException("The Owner account changed. Nothing was saved; try again.");
        }
        // Forgotten passwords usually come with too many wrong attempts, so let the Owner in at once.
        try(var statement=connection.createStatement()){statement.executeUpdate("DELETE FROM app.auth_rate_limits WHERE operation='STAFF_ACCOUNT_LOGIN'");}
    }
    private static Hosted askHosted(Terminal terminal){
        char[] typed=terminal.askHidden("Copy the Neon connection string, then just press Enter here to read it from the clipboard (or paste it; it stays hidden): ");
        try{String text=typed==null?"":new String(typed);return hosted(text.isBlank()?clipboard():text);}finally{if(typed!=null)Arrays.fill(typed,'\0');}
    }
    private static Hosted localDatabase() throws java.io.IOException {
        Path root=Path.of("").toAbsolutePath().normalize(),file=root.resolve("backend/.env");
        if(!Files.isRegularFile(root.resolve("scripts/setup-local-db.py"))||!Files.isRegularFile(file))throw new IllegalStateException("Run from the finishers-app folder after local database setup.");
        Properties settings=new Properties();try(var reader=Files.newBufferedReader(file)){settings.load(reader);}
        String url=settings.getProperty("FPA_DB_URL",""),user=settings.getProperty("FPA_DB_USER","");
        if(!url.matches("jdbc:postgresql://127[.]0[.]0[.]1:[0-9]+/finishers_dev")||!user.equals("finishers_dev"))throw new IllegalStateException("This tool accepts only the project-owned local development database.");
        return new Hosted(url,user,settings.getProperty("FPA_DB_PASSWORD"));
    }
    private static String askPassword(Terminal console,String prompt){
        char[] entered=console.askHidden(prompt+" (12–128 characters): "),again=console.askHidden("Repeat password: ");
        if(entered==null||again==null)throw new IllegalStateException("Setup cancelled.");
        try{
            if(entered.length<12||entered.length>128||!Arrays.equals(entered,again))throw new IllegalArgumentException("Passwords do not match or have invalid length.");
            var passwords=new DelegatingPasswordEncoder("pbkdf2",Map.of("pbkdf2",Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8()));
            return passwords.encode(new String(entered));
        }finally{Arrays.fill(entered,'\0');Arrays.fill(again,'\0');}
    }

    public static void main(String[] args) throws Exception {
        Console console=System.console();
        if(console==null)throw new IllegalStateException("Owner setup requires a private interactive terminal. Run scripts/setup-owner.ps1 in IntelliJ's Terminal.");
        Hosted local=localDatabase();
        Flyway.configure().dataSource(local.url(),local.user(),local.password())
                .defaultSchema("app").schemas("app").locations("classpath:db/migration","classpath:db/dev")
                .cleanDisabled(true).load().migrate();
        try(Connection connection=DriverManager.getConnection(local.url(),local.user(),local.password())){
            connection.setAutoCommit(false);
            try{
                Terminal terminal=terminal(console);
                enroll(connection,terminal);
                connection.commit();terminal.print("%nOwner enrolled. Restart Full Stack - local, then open /#/staff/login.%n");
            }catch(Exception exception){connection.rollback();throw exception;}
        }
    }

    /** Asks for the Owner's details and writes the account. The caller commits, or rolls everything back. */
    static void enroll(Connection connection,Terminal console) throws Exception {
        try(var lock=connection.createStatement()){lock.execute("SELECT pg_advisory_xact_lock(735492001)");}
        try(var query=connection.createStatement();var rows=query.executeQuery("SELECT count(*) FROM app.staff_accounts")){
            rows.next();if(rows.getLong(1)!=0)throw new IllegalStateException("Staff accounts already exist. Enrollment stopped; existing accounts and credentials were preserved.");
        }
        console.print("Create the first named Owner. Your password stays hidden while you type it.%n");
        String name=required(console.ask("Owner full name: ")),username=required(console.ask("Staff username (3–60 lowercase letters/digits/dot/underscore/hyphen): ")).toLowerCase(Locale.ROOT);
        if(name.length()<2||name.length()>100||name.chars().anyMatch(Character::isISOControl)||!username.matches("[a-z0-9][a-z0-9._-]{2,59}"))throw new IllegalArgumentException("Invalid Owner name or username.");
        String hash=askPassword(console,"Create a private password");
        UUID id=UUID.randomUUID();
        try(var statement=connection.prepareStatement("INSERT INTO app.staff_accounts(id,username,name,role,password_hash,password_change_required) VALUES(?,?,?,'OWNER',?,false)")){
            statement.setObject(1,id);statement.setString(2,username);statement.setString(3,name);statement.setString(4,hash);statement.executeUpdate();
        }
        try(var statement=connection.prepareStatement("INSERT INTO app.audit_events(event_id,occurred_at,actor_id,actor_type,event_type,target_type,target_reference) VALUES(?,now(),?,'STAFF','OWNER_ENROLLED','STAFF_ACCOUNT',?)")){
            statement.setObject(1,UUID.randomUUID());statement.setObject(2,id);statement.setString(3,id.toString());statement.executeUpdate();
        }
    }
    private static String required(String value){if(value==null)throw new IllegalStateException("Setup cancelled.");return value.strip();}
}
