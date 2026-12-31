package africa.finishers.devtools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class OwnerSetupChecksTest {
    private static final String KEY=Base64.getEncoder().encodeToString(new byte[32]);
    private static Map<String,String> env(){return new HashMap<>(Map.of("FPA_DB_URL","jdbc:postgresql://h.neon.tech/db?sslmode=require","FPA_DB_USER","u","FPA_DB_PASSWORD","p-secret","FPA_STAFF_MFA_KEY",KEY));}

    @ParameterizedTest @ValueSource(strings={"jdbc:postgresql://127.0.0.1:5432/finishers","jdbc:postgresql://localhost/db","jdbc:postgresql://[::1]:5432/db","jdbc:postgresql://LOCALHOST/db"})
    void loopbackAllowedWithoutSsl(String url){assertTrue(OwnerSetupChecks.parseTarget(url).loopback());}

    @Test void remoteWithSslAccepted(){
        for(String mode:List.of("require","verify-ca","verify-full")){
            var t=OwnerSetupChecks.parseTarget("jdbc:postgresql://ep-x.eu-central-1.aws.neon.tech:5432/neondb?channel_binding=require&sslmode="+mode);
            assertEquals("ep-x.eu-central-1.aws.neon.tech",t.host());assertEquals("neondb",t.database());assertEquals(5432,t.port());assertFalse(t.loopback());
        }
        assertEquals(5432,OwnerSetupChecks.parseTarget("jdbc:postgresql://h.example.com/db?sslmode=require").port());
    }
    @ParameterizedTest @ValueSource(strings={"jdbc:postgresql://h.example.com/db","jdbc:postgresql://h.example.com/db?sslmode=disable","jdbc:postgresql://h.example.com/db?sslmode=prefer","jdbc:postgresql://h.example.com/db?sslmode=allow","jdbc:postgresql://h.example.com/db?sslmode=","jdbc:postgresql://h.example.com/db?ssl=true","jdbc:postgresql://h.example.com/db?sslmode=REQUIRE","jdbc:postgresql://h.example.com/db?sslmode=disable&sslmode=require","jdbc:postgresql://h.example.com/db?x=sslmode=require","jdbc:postgresql://127.0.0.1.evil.com/db","jdbc:postgresql://10.0.0.5/db"})
    void remoteWithoutSafeSslRefused(String url){assertThrows(IllegalArgumentException.class,()->OwnerSetupChecks.parseTarget(url));}

    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={" ","postgresql://h/db","jdbc:mysql://h/db","jdbc:postgresql://h","jdbc:postgresql://h/","jdbc:postgresql:///db","jdbc:postgresql://h:abc/db","jdbc:postgresql://h:70000/db?sslmode=require","jdbc:postgresql://h:0/db?sslmode=require","jdbc:postgresql://u:p@h/db?sslmode=require","jdbc:postgresql://h/db?sslmode=require&password=x","jdbc:postgresql://h/db?sslmode=require&user=x","jdbc:postgresql://h/db?sslmode=require&sslfactory=org.postgresql.ssl.NonValidatingFactory","jdbc:postgresql://h/db?","jdbc:postgresql://h/db?sslmode","jdbc:postgresql://h/db/extra","jdbc:postgresql://h/db name"," jdbc:postgresql://localhost/db"})
    void malformedRefused(String url){assertThrows(IllegalArgumentException.class,()->OwnerSetupChecks.parseTarget(url));}

    @Test void errorsNeverEchoUrlOrSecrets(){
        var e=assertThrows(IllegalArgumentException.class,()->OwnerSetupChecks.parseTarget("jdbc:postgresql://u:hunter2@h/db"));
        assertFalse(e.getMessage().contains("hunter2"));
        e=assertThrows(IllegalArgumentException.class,()->OwnerSetupChecks.parseTarget("jdbc:postgresql://h/db?password=hunter2"));
        assertFalse(e.getMessage().contains("hunter2"));
    }

    @Test void allPresentIsAccepted(){assertTrue(OwnerSetupChecks.missing(env()).isEmpty());assertDoesNotThrow(()->OwnerSetupChecks.requireAll(env()));}
    @Test void missingVariablesNamedInOrder(){
        var e=env();e.remove("FPA_DB_PASSWORD");e.put("FPA_DB_USER","  ");
        assertEquals(List.of("FPA_DB_USER","FPA_DB_PASSWORD"),OwnerSetupChecks.missing(e));
        var ex=assertThrows(IllegalStateException.class,()->OwnerSetupChecks.requireAll(e));
        assertTrue(ex.getMessage().contains("FPA_DB_USER")&&ex.getMessage().contains("FPA_DB_PASSWORD"));
        assertFalse(ex.getMessage().contains("FPA_DB_URL"));assertFalse(ex.getMessage().contains("FPA_STAFF_MFA_KEY"));
        assertEquals(OwnerSetupChecks.REQUIRED,OwnerSetupChecks.missing(Map.of()));
    }
    @Test void missingMessageNeverContainsValues(){
        var e=env();e.remove("FPA_DB_URL");
        var ex=assertThrows(IllegalStateException.class,()->OwnerSetupChecks.requireAll(e));
        assertFalse(ex.getMessage().contains("p-secret"));assertFalse(ex.getMessage().contains(KEY));
    }

    @Test void keyValidation(){
        assertTrue(OwnerSetupChecks.validKey(KEY));
        assertFalse(OwnerSetupChecks.validKey(null));
        assertFalse(OwnerSetupChecks.validKey(""));
        assertFalse(OwnerSetupChecks.validKey("not base64!!"));
        assertFalse(OwnerSetupChecks.validKey(Base64.getEncoder().encodeToString(new byte[16])));
        assertFalse(OwnerSetupChecks.validKey(Base64.getEncoder().encodeToString(new byte[33])));
        assertFalse(OwnerSetupChecks.validKey(Base64.getEncoder().encodeToString(new byte[32])+" "));
        var ex=assertThrows(IllegalStateException.class,()->OwnerSetupChecks.requireValidKey("short"));
        assertFalse(ex.getMessage().contains("short"));
    }

    // Static guard: the production path must never reference sample data or write files.
    @Test void productionPathHasNoDevLocationOrFileWrites() throws IOException {
        Path dir=Path.of("src/main/java/africa/finishers/devtools");
        String setup=Files.readString(dir.resolve("OwnerSetup.java"));
        int from=setup.indexOf("static void production("),to=setup.indexOf("static final String MIGRATIONS");
        assertTrue(from>0&&to>from);
        String production=setup.substring(from,to);
        assertEquals("classpath:db/migration",OwnerSetup.MIGRATIONS);
        for(String text:List.of(production,Files.readString(dir.resolve("OwnerEnrollment.java")),Files.readString(dir.resolve("OwnerSetupChecks.java")))){
            for(String banned:List.of("db/dev","Files.","FileWriter","FileOutputStream","PrintWriter","Path.of","\\.env","cleanDisabled(false)","clean()","System.out","Logger"))
                assertFalse(text.contains(banned),"production path must not contain "+banned);
        }
        assertTrue(production.contains("cleanDisabled(true)")&&production.contains("MIGRATIONS"));
    }

    @Test void checksCreateNoFiles() throws IOException {
        Path before=Path.of("").toAbsolutePath();
        long count;try(Stream<Path> s=Files.walk(before,2)){count=s.count();}
        OwnerSetupChecks.parseTarget("jdbc:postgresql://h.example.com/db?sslmode=require");OwnerSetupChecks.missing(env());OwnerSetupChecks.validKey(KEY);
        try(Stream<Path> s=Files.walk(before,2)){assertEquals(count,s.count());}
    }
}
