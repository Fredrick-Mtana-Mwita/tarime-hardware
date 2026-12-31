package africa.finishers.devtools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OwnerSetupTest {
    static final String DIRECT="jdbc:postgresql://ep-calm-sun-1.eu-central-1.aws.neon.tech/shop?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory";

    @Test void aNeonConnectionStringBecomesTheDirectVerifiedAddress() {
        var target=OwnerSetup.hosted(" postgresql://shop_owner:p%40ss+w%2Fd@ep-calm-sun-1-pooler.eu-central-1.aws.neon.tech/shop?sslmode=require&channel_binding=require ");
        assertThat(target.url()).isEqualTo(DIRECT);assertThat(target.user()).isEqualTo("shop_owner");assertThat(target.password()).isEqualTo("p@ss+w/d");
        assertThat(target.toString()).doesNotContain("p@ss").doesNotContain("shop_owner");
        assertThat(OwnerSetup.hosted("psql 'postgresql://a:b@ep-calm-sun-1.eu-central-1.aws.neon.tech/shop?sslmode=require'").url()).isEqualTo(DIRECT);
    }
    @ParameterizedTest @ValueSource(strings={"%s","\"%s\"","DATABASE_URL='%s'","DATABASE_URL=\"%s\"","psql '%s'","psql \"%s\"","\u001b[200~%s\u001b[201~","\u0016%s\r\n"})
    void theFormsNeonAndTerminalsProduceAreAllAccepted(String form) {
        var target=OwnerSetup.hosted(form.formatted("postgresql://neondb_owner:npg_Fake123@ep-calm-sun-1-pooler.c-2.eu-central-1.aws.neon.tech/tarime_hardwareDB?sslmode=require&channel_binding=require"));
        assertThat(target.url()).startsWith("jdbc:postgresql://ep-calm-sun-1.c-2.eu-central-1.aws.neon.tech/tarime_hardwareDB?");
        assertThat(target.user()).isEqualTo("neondb_owner");assertThat(target.password()).isEqualTo("npg_Fake123");
    }
    @Test void theMessageSaysWhatIsMissing() {
        assertThatThrownBy(()->OwnerSetup.hosted("\u0016")).hasMessageContaining("Nothing was received");
        assertThatThrownBy(()->OwnerSetup.hosted("postgresql://a:npg_****@ep-x.aws.neon.tech/shop")).hasMessageContaining("Show password");
    }
    @ParameterizedTest @ValueSource(strings={"","hello","postgresql://a:secret@127.0.0.1/shop","postgresql://a:secret@neon.tech.example.com/shop","postgresql://a:secret@evilneon.tech/shop",
            "postgresql://ep-x.aws.neon.tech/shop","postgresql://a@ep-x.aws.neon.tech/shop","postgresql://a:secret@ep-x.aws.neon.tech/","postgresql://a:secret@ep-x.aws.neon.tech:9999/shop","https://a:secret@ep-x.aws.neon.tech/shop","postgresql://a:secret%zz@ep-x.aws.neon.tech/shop"})
    void anythingElseIsRefusedWithoutRepeatingThePassword(String text) {
        assertThatThrownBy(()->OwnerSetup.hosted(text)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Neon connection string").hasMessageNotContaining("secret");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={
        "\"Host=ep-calm-sun-1-pooler.c-2.eu-central-1.aws.neon.tech; Database=tarime_hardwareDB; Username=neondb_owner; Password=npg_Fake%123; SSL Mode=VerifyFull; Channel Binding=Require;\"",
        "PGHOST='ep-calm-sun-1-pooler.c-2.eu-central-1.aws.neon.tech'\r\nPGDATABASE='tarime_hardwareDB'\r\nPGUSER='neondb_owner'\r\nPGPASSWORD='npg_Fake%123'\r\nPGSSLMODE='require'",
        "PGHOST=ep-calm-sun-1.c-2.eu-central-1.aws.neon.tech\nPGDATABASE=tarime_hardwareDB\nPGUSER=neondb_owner\nPGPASSWORD=npg_Fake%123\n"})
    void acceptsNeonsOtherCopyFormats(String text){
        var target=OwnerSetup.hosted(text);
        assertThat(target.url()).startsWith("jdbc:postgresql://ep-calm-sun-1.c-2.eu-central-1.aws.neon.tech/tarime_hardwareDB?sslmode=verify-full");
        assertThat(target.user()).isEqualTo("neondb_owner");assertThat(target.password()).isEqualTo("npg_Fake%123");
    }
    @Test void refusesIncompleteOrForeignSettings(){
        String host="Host=ep-x.aws.neon.tech; Database=shop; Username=a; ";
        assertThatThrownBy(()->OwnerSetup.hosted(host+"Password=****;")).hasMessageContaining("Show password");
        assertThatThrownBy(()->OwnerSetup.hosted(host)).hasMessageContaining("password is missing");
        assertThatThrownBy(()->OwnerSetup.hosted("Host=db.example.com; Database=shop; Username=a; Password=b;")).hasMessageContaining("neon.tech");
    }
    @Test void aTypingMistakeAsksForThePasswordAgain(){
        String good="Owner setup testing phrase 2026!";
        var typed=new java.util.ArrayDeque<>(java.util.List.of("short",good,good+"x",good,good));var shown=new StringBuilder();
        var owner=OwnerSetup.askOwner(new OwnerSetup.Terminal(){
            public void print(String format,Object... values){shown.append(String.format(format,values));}
            public String ask(String prompt){return "Admin";}
            public char[] askHidden(String prompt){return typed.remove().toCharArray();}
        });
        assertThat(typed).isEmpty();assertThat(owner.username()).isEqualTo("admin");
        assertThat(shown).contains("has 5 characters").contains("do not match").doesNotContain(good);
    }

    @Test void theGeneratedAuthenticatorKeyIsValidAndDifferentEachTime() {
        String key=OwnerSetup.newKey();
        assertThat(africa.finishers.identity.infrastructure.StaffSecretVault.validKey(key)).isTrue();
        assertThat(OwnerSetup.newKey()).isNotEqualTo(key);
    }
    @Test void aLocalKeyIsAddedOnceAndNeverReplaced(@org.junit.jupiter.api.io.TempDir java.nio.file.Path folder) throws Exception {
        var file=folder.resolve(".env");java.nio.file.Files.writeString(file,"FPA_DB_USER=x\n");
        var settings=new java.util.Properties();
        if(System.getenv("FPA_STAFF_MFA_KEY")!=null&&!System.getenv("FPA_STAFF_MFA_KEY").isBlank())return; // an exported key is respected and nothing is written
        assertThat(OwnerSetup.ensureLocalKey(file,settings)).isTrue();
        var written=new java.util.Properties();try(var reader=java.nio.file.Files.newBufferedReader(file)){written.load(reader);}
        assertThat(africa.finishers.identity.infrastructure.StaffSecretVault.validKey(written.getProperty("FPA_STAFF_MFA_KEY"))).isTrue();
        assertThat(OwnerSetup.ensureLocalKey(file,written)).isFalse();
        try(var reader=java.nio.file.Files.newBufferedReader(file)){var again=new java.util.Properties();again.load(reader);assertThat(again.getProperty("FPA_STAFF_MFA_KEY")).isEqualTo(written.getProperty("FPA_STAFF_MFA_KEY"));}
    }
}
