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
        if(!found.find()){
            // Neon also offers "Host=...; Username=..." (.NET) and "PGHOST=..." lines. Values there are not URL-encoded.
            String settings=connectionString.replaceAll("\\p{Cntrl}(\\[[0-9]+~)?"," ");
            String server=setting(settings,"PGHOST|Host|Server");
            if(server==null)throw problem("The "+received.length()+" characters received do not contain postgresql://");
            return target(server,setting(settings,"PGDATABASE|Database|dbname"),setting(settings,"PGUSER|Username|User Id|User"),setting(settings,"PGPASSWORD|Password"));
        }
        java.net.URI uri;
        try{uri=new java.net.URI(found.group());}catch(java.net.URISyntaxException e){throw problem("The address contains a character that is not allowed.");}
        String login=uri.getRawUserInfo(),path=uri.getRawPath();
        if(login==null)throw problem("The user name and password are missing.");
        if(uri.getPort()!=-1&&uri.getPort()!=5432)throw problem("The server address does not end in neon.tech.");
        int colon=login.indexOf(':');
        if(colon<1)throw problem("The password is missing.");
        String user,password;
        try{user=decode(login.substring(0,colon));password=decode(login.substring(colon+1));}catch(IllegalArgumentException e){throw problem("The password contains an unreadable % code.");}
        return target(uri.getHost(),path==null||path.isEmpty()?null:path.substring(1),user,password);
    }
    private static Hosted target(String host,String database,String user,String password){
        if(password!=null&&password.contains("***"))throw problem("The password is hidden behind stars. In Neon choose Show password first, then copy.");
        if(host==null||!host.toLowerCase(Locale.ROOT).matches("[a-z0-9-]+([.][a-z0-9-]+)*[.]neon[.]tech"))throw problem("The server address does not end in neon.tech.");
        if(database==null||!database.matches("[A-Za-z0-9_-]{1,63}"))throw problem("The database name is missing or unusual.");
        if(user==null||user.isEmpty())throw problem("The user name is missing.");
        if(password==null||password.isEmpty())throw problem("The password is missing.");
        String direct=host.toLowerCase(Locale.ROOT).replaceFirst("-pooler[.]",".");
        return new Hosted("jdbc:postgresql://"+direct+"/"+database+"?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory",user,password);
    }
    private static String setting(String text,String names){
        var match=java.util.regex.Pattern.compile("(?i)(?<![A-Za-z0-9_])(?:"+names+")\\s*=\\s*['\"]?([^;\\s'\"]+)").matcher(text);
        return match.find()?match.group(1):null;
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
        setUpOwner(target,terminal);
        terminal.print("%nOwner enrolled.%n%nEnter these in Render when it asks for the tarime-api settings.%n%n");
        terminal.print("FPA_DB_URL=%s%nFPA_DB_USER=%s%nFPA_DB_PASSWORD=(the password from your Neon connection string)%n",target.url(),target.user());
        terminal.print("%nAfter Render is running, open /#/staff/login on the live site.%nSign in there with the username and password you just chose.%n");
    }

    /** Replaces a forgotten Owner password. Reaching the database itself is the proof that this is the Owner. */
    public static void resetMain(boolean live) throws Exception {
        Console console=System.console();
        if(console==null)throw new IllegalStateException("The password reset requires a private interactive terminal. Run scripts/reset-owner-password.ps1 in IntelliJ's Terminal.");
        Terminal terminal=terminal(console);
        if(live)terminal.print("This changes the Owner password in the LIVE Neon database. Keep this window private.%n");
        Hosted target=live?askHosted(terminal):localDatabase();
        resetOwner(target,terminal);
        terminal.print("%nPassword changed. Sign in at /#/staff/login with your username and the new password.%nAny device that was signed in as Owner is now signed out.%n");
    }
    interface Work<T> { T run(Connection connection) throws Exception; }
    /**
     * Opens a connection only for the work itself. Nothing may wait for typing inside it:
     * Neon and home internet connections drop a connection that sits idle.
     */
    static <T> T inTransaction(Hosted target,Work<T> work) throws Exception {
        try(Connection connection=DriverManager.getConnection(target.url(),target.user(),target.password())){
            connection.setAutoCommit(false);
            try{T result=work.run(connection);connection.commit();return result;}
            catch(Exception exception){try{connection.rollback();}catch(SQLException lost){exception.addSuppressed(lost);}throw exception;}
        }
    }
    static void setUpOwner(Hosted target,Terminal terminal) throws Exception {
        inTransaction(target,connection->{refuseIfStaffExist(connection);return null;});
        Owner owner=askOwner(terminal);
        inTransaction(target,connection->{saveOwner(connection,owner);return null;});
    }
    static void resetOwner(Hosted target,Terminal terminal) throws Exception {
        List<String> owners=inTransaction(target,OwnerSetup::owners);
        NewPassword chosen=askNewPassword(terminal,owners);
        inTransaction(target,connection->{savePassword(connection,chosen);return null;});
    }

    record NewPassword(String username,String hash){@Override public String toString(){return "NewPassword[redacted]";}}
    static List<String> owners(Connection connection) throws SQLException {
        List<String> owners=new ArrayList<>();
        try(var query=connection.createStatement();var rows=query.executeQuery("SELECT username FROM app.staff_accounts WHERE role='OWNER' ORDER BY username")){
            while(rows.next())owners.add(rows.getString(1));
        }catch(SQLException exception){
            if("42P01".equals(exception.getSQLState())||"3F000".equals(exception.getSQLState()))throw new IllegalStateException("This database has not been set up yet. Run the Owner setup script first.");
            throw exception;
        }
        if(owners.isEmpty())throw new IllegalStateException("There is no Owner yet. Run the Owner setup script first.");
        return owners;
    }
    static NewPassword askNewPassword(Terminal console,List<String> owners){
        String username=owners.getFirst();
        if(owners.size()>1){
            username=required(console.ask("Owner username ("+String.join(", ",owners)+"): ")).toLowerCase(Locale.ROOT);
            if(!owners.contains(username))throw new IllegalArgumentException("That is not an Owner username. Nothing was changed.");
        }
        console.print("Owner username: %s%n",username);
        return new NewPassword(username,askPassword(console,"Choose a new password"));
    }
    static void savePassword(Connection connection,NewPassword chosen) throws SQLException {
        try(var statement=connection.prepareStatement("WITH changed AS (UPDATE app.staff_accounts SET password_hash=?,password_change_required=false,session_version=session_version+1 WHERE username=? AND role='OWNER' RETURNING id) INSERT INTO app.audit_events(event_id,occurred_at,actor_id,actor_type,event_type,target_type,target_reference) SELECT gen_random_uuid(),now(),id,'STAFF','OWNER_PASSWORD_RESET','STAFF_ACCOUNT',id::text FROM changed")){
            statement.setString(1,chosen.hash());statement.setString(2,chosen.username());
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
    /** A slip while typing something invisible is normal, so it asks again instead of starting over. */
    private static String askPassword(Terminal console,String prompt){
        for(int attempt=1;;attempt++){
            char[] entered=console.askHidden(prompt+" (12 to 128 characters): ");
            if(entered==null)throw new IllegalStateException("Setup cancelled.");
            char[] again=null;String mistake;
            try{
                if(entered.length<12||entered.length>128)mistake="That password has "+entered.length+" characters. It needs 12 to 128.";
                else{
                    again=console.askHidden("Repeat password: ");
                    if(again==null)throw new IllegalStateException("Setup cancelled.");
                    if(Arrays.equals(entered,again)){
                        var passwords=new DelegatingPasswordEncoder("pbkdf2",Map.of("pbkdf2",Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8()));
                        return passwords.encode(new String(entered));
                    }
                    mistake="The two passwords do not match.";
                }
            }finally{Arrays.fill(entered,'\0');if(again!=null)Arrays.fill(again,'\0');}
            if(attempt==5)throw new IllegalArgumentException(mistake+" Nothing was saved.");
            console.print("%s Please try again.%n",mistake);
        }
    }

    public static void main(String[] args) throws Exception {
        Console console=System.console();
        if(console==null)throw new IllegalStateException("Owner setup requires a private interactive terminal. Run scripts/setup-owner.ps1 in IntelliJ's Terminal.");
        Hosted local=localDatabase();
        Flyway.configure().dataSource(local.url(),local.user(),local.password())
                .defaultSchema("app").schemas("app").locations("classpath:db/migration","classpath:db/dev")
                .cleanDisabled(true).load().migrate();
        Terminal terminal=terminal(console);
        setUpOwner(local,terminal);
        terminal.print("%nOwner enrolled. Restart Full Stack - local, then open /#/staff/login.%n");
    }

    record Owner(String name,String username,String hash){@Override public String toString(){return "Owner[redacted]";}}
    static void refuseIfStaffExist(Connection connection) throws SQLException {
        try(var query=connection.createStatement();var rows=query.executeQuery("SELECT count(*) FROM app.staff_accounts")){
            rows.next();if(rows.getLong(1)!=0)throw new IllegalStateException("Staff accounts already exist. Enrollment stopped; existing accounts and credentials were preserved.");
        }
    }
    static Owner askOwner(Terminal console){
        console.print("Create the first named Owner. Your password stays hidden while you type it.%n");
        String name=required(console.ask("Owner full name: ")),username=required(console.ask("Staff username (3 to 60 lowercase letters, digits, dots, underscores or hyphens): ")).toLowerCase(Locale.ROOT);
        if(name.length()<2||name.length()>100||name.chars().anyMatch(Character::isISOControl)||!username.matches("[a-z0-9][a-z0-9._-]{2,59}"))throw new IllegalArgumentException("Invalid Owner name or username.");
        return new Owner(name,username,askPassword(console,"Create a private password"));
    }
    /** Checks again under a lock, because the first check was made before the questions. */
    static void saveOwner(Connection connection,Owner owner) throws SQLException {
        try(var lock=connection.createStatement()){lock.execute("SELECT pg_advisory_xact_lock(735492001)");}
        refuseIfStaffExist(connection);
        UUID id=UUID.randomUUID();
        try(var statement=connection.prepareStatement("INSERT INTO app.staff_accounts(id,username,name,role,password_hash,password_change_required) VALUES(?,?,?,'OWNER',?,false)")){
            statement.setObject(1,id);statement.setString(2,owner.username());statement.setString(3,owner.name());statement.setString(4,owner.hash());statement.executeUpdate();
        }
        try(var statement=connection.prepareStatement("INSERT INTO app.audit_events(event_id,occurred_at,actor_id,actor_type,event_type,target_type,target_reference) VALUES(?,now(),?,'STAFF','OWNER_ENROLLED','STAFF_ACCOUNT',?)")){
            statement.setObject(1,UUID.randomUUID());statement.setObject(2,id);statement.setString(3,id.toString());statement.executeUpdate();
        }
    }
    private static String required(String value){if(value==null)throw new IllegalStateException("Setup cancelled.");return value.strip();}
}
