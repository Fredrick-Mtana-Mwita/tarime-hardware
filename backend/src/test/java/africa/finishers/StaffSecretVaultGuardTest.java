package africa.finishers;

import africa.finishers.identity.infrastructure.StaffSecretVault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.util.Base64;
import static org.assertj.core.api.Assertions.assertThat;

/** In the prod profile the server must refuse to start without a usable authenticator key, and must not echo it. */
class StaffSecretVaultGuardTest {
    private final ApplicationContextRunner runner=new ApplicationContextRunner().withUserConfiguration(StaffSecretVault.class);
    static final String GOOD=Base64.getEncoder().encodeToString(new byte[32]);

    @Test void prodStartsWithAValidKey(){
        runner.withPropertyValues("spring.profiles.active=prod","FPA_STAFF_MFA_KEY="+GOOD).run(context->assertThat(context).hasNotFailed());
    }
    @Test void prodFailsWithoutTheKey(){
        runner.withPropertyValues("spring.profiles.active=prod").run(context->{
            assertThat(context).hasFailed();
            assertThat(rootMessage(context.getStartupFailure())).contains("FPA_STAFF_MFA_KEY");
        });
    }
    @ParameterizedTest @ValueSource(strings={"","   ","not base64 !!","c2hvcnQ=","QUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUE="})
    void prodFailsWithAKeyThatIsNotThirtyTwoBytesOfBase64AndNeverRepeatsIt(String key){
        runner.withPropertyValues("spring.profiles.active=prod","FPA_STAFF_MFA_KEY="+key).run(context->{
            assertThat(context).hasFailed();
            String message=rootMessage(context.getStartupFailure());
            assertThat(message).contains("FPA_STAFF_MFA_KEY");
            if(!key.isBlank())assertThat(message).doesNotContain(key);
        });
    }
    @Test void otherProfilesStillStartWithoutAKeySoLocalWorkAndUnrelatedTestsAreUnaffected(){
        runner.run(context->assertThat(context).hasNotFailed());
        runner.withPropertyValues("spring.profiles.active=dev").run(context->assertThat(context).hasNotFailed());
    }
    @Test void keyValidationAcceptsExactlyThirtyTwoBytes(){
        assertThat(StaffSecretVault.validKey(GOOD)).isTrue();
        assertThat(StaffSecretVault.validKey(Base64.getEncoder().encodeToString(new byte[31]))).isFalse();
        assertThat(StaffSecretVault.validKey(Base64.getEncoder().encodeToString(new byte[33]))).isFalse();
        assertThat(StaffSecretVault.validKey(null)).isFalse();
    }
    private static String rootMessage(Throwable t){while(t.getCause()!=null)t=t.getCause();return String.valueOf(t.getMessage());}
}
