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
}
