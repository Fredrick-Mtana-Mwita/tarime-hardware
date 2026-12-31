package africa.finishers.devtools;

import org.flywaydb.core.Flyway;
import java.io.Console;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/**
 * Interactive first-Owner enrollment. No HTTP bootstrap, default password or loggable secret arguments.
 * Development mode (no arguments) is local-only; {@code --production} targets a hosted database from environment variables.
 */
public final class OwnerSetup {
    private OwnerSetup(){}
    public static void main(String[] args) throws Exception {
        if(args.length==1&&args[0].equals("--production")){
            try{production(System.console(),System.getenv());}
            catch(Exception e){System.err.println("Owner setup stopped: "+e.getMessage()+" Nothing was saved.");System.exit(1);}
            return;
        }
        development();
    }

    private static void development() throws Exception {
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
            OwnerEnrollment.run(console,connection,()->{
                try{
                    String key=System.getenv("FPA_STAFF_MFA_KEY");
                    if(key==null||key.isBlank())key=settings.getProperty("FPA_STAFF_MFA_KEY","");
                    if(key.isBlank()){
                        byte[] bytes=new byte[32];new java.security.SecureRandom().nextBytes(bytes);key=Base64.getEncoder().encodeToString(bytes);Arrays.fill(bytes,(byte)0);
                        Files.writeString(file,"\nFPA_STAFF_MFA_KEY="+key+"\n",StandardOpenOption.APPEND);
                    }
                    return key;
                }catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}
            },()->{
                try{Files.writeString(file,"\nFPA_STAFF_RECOVERY_ENABLED=true\n",StandardOpenOption.APPEND);}
                catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}
            });
            console.printf("%nOwner enrolled. Restart Full Stack - local, then open /#/staff/login. Wait for the next authenticator code before signing in.%n");
        }
    }

    /** Production mode: configuration from environment only; migrations only; no file is read or written. */
    static void production(Console console,Map<String,String> env) throws Exception {
        if(console==null)throw new IllegalStateException("Owner setup requires a private interactive terminal.");
        OwnerSetupChecks.requireAll(env);
        String key=env.get("FPA_STAFF_MFA_KEY");
        OwnerSetupChecks.requireValidKey(key);
        var target=OwnerSetupChecks.parseTarget(env.get("FPA_DB_URL"));
        console.printf("PRODUCTION owner setup.%nDatabase host: %s%nDatabase name: %s%n",target.host(),target.database());
        if(!target.database().equals(console.readLine("Type the database name exactly to continue (anything else cancels): ")))
            throw new IllegalStateException("Cancelled. Nothing was changed.");
        String user=env.get("FPA_DB_USER"),password=env.get("FPA_DB_PASSWORD");
        Flyway.configure().dataSource(target.url(),user,password)
                .defaultSchema("app").schemas("app").locations(MIGRATIONS)
                .cleanDisabled(true).load().migrate();
        try(Connection connection=DriverManager.getConnection(target.url(),user,password)){
            OwnerEnrollment.run(console,connection,()->key,()->{});
        }
        console.printf("%nOwner enrolled in the production database. Nothing was written to disk.%n"
                +"Next: on the hosting service set FPA_STAFF_RECOVERY_ENABLED=true (without it, recovery codes are rejected at sign-in)%n"
                +"and make sure FPA_STAFF_MFA_KEY is exactly the same key you used here (the app uses it to decrypt the authenticator secret),%n"
                +"then restart the service and sign in at <your site>/#/staff/login. Wait for the next authenticator code before signing in.%n");
    }
    /** Production Flyway location. Only real migrations; development sample data must never be added here. */
    static final String MIGRATIONS="classpath:db/migration";
}
