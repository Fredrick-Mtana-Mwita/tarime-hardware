package africa.finishers.devtools;

import africa.finishers.FoundationIT;
import africa.finishers.identity.domain.Totp;
import africa.finishers.identity.infrastructure.StaffSecretVault;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the real enrollment inside a transaction that is always rolled back, so the shared test data is untouched. */
@SpringBootTest
class OwnerSetupIT {
    static final String PASSWORD="Owner setup testing phrase 2026!",KEY=Base64.getEncoder().encodeToString(new byte[32]);
    @Autowired DataSource data;
    @Autowired PasswordEncoder passwords;
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry registry) throws Exception {FoundationIT.isolatedDatabase(registry);}

    static class Answers implements OwnerSetup.Terminal {
        final List<String> shown=new ArrayList<>();final boolean saved,rightCode;byte[] secret;
        Answers(boolean saved,boolean rightCode){this.saved=saved;this.rightCode=rightCode;}
        public void print(String format,Object... values){
            String text=String.format(format,values);shown.add(text);
            var match=java.util.regex.Pattern.compile("Manual setup key: ([A-Z2-7]+)").matcher(text);if(match.find())secret=base32(match.group(1));
        }
        public String ask(String prompt){return prompt.startsWith("Owner full")?"Test Owner":prompt.startsWith("Staff username")?"first.owner":saved?"SAVED":"no";}
        public char[] askHidden(String prompt){
            if(!prompt.contains("six-digit"))return PASSWORD.toCharArray();
            return (rightCode?Totp.code(secret,Instant.now().getEpochSecond()/30,6):"abcdef").toCharArray();
        }
    }
    static byte[] base32(String text){
        var out=new java.io.ByteArrayOutputStream();int buffer=0,bits=0;
        for(char c:text.toCharArray()){buffer=(buffer<<5)|"ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c);bits+=5;if(bits>=8){bits-=8;out.write(buffer>>bits);buffer&=(1<<bits)-1;}}
        return out.toByteArray();
    }
    interface Work { void run(Connection connection) throws Exception; }
    void rolledBack(boolean empty,Work work) throws Exception {
        try(var connection=data.getConnection()){
            connection.setAutoCommit(false);
            try{
                try(var statement=connection.createStatement()){
                    var row=statement.executeQuery("SELECT current_database()");row.next();assertThat(row.getString(1)).isEqualTo("finishers_test");
                    if(empty)statement.execute("TRUNCATE app.staff_accounts CASCADE");
                }
                work.run(connection);
            }finally{connection.rollback();connection.setAutoCommit(true);}
        }
    }

    @Test void theFirstOwnerCanSignInWithThePasswordAndTheSameKey() throws Exception {
        rolledBack(true,connection->{
            var answers=new Answers(true,true);OwnerSetup.enroll(connection,answers,()->KEY);
            try(var statement=connection.createStatement();var row=statement.executeQuery("SELECT id,username,role,password_hash,password_change_required,mfa_secret_encrypted FROM app.staff_accounts")){
                assertThat(row.next()).isTrue();
                assertThat(row.getString("username")).isEqualTo("first.owner");assertThat(row.getString("role")).isEqualTo("OWNER");assertThat(row.getBoolean("password_change_required")).isFalse();
                assertThat(passwords.matches(PASSWORD,row.getString("password_hash"))).isTrue();
                assertThat(new StaffSecretVault(KEY).decrypt(row.getObject("id",UUID.class),row.getString("mfa_secret_encrypted"))).isEqualTo(answers.secret);
                assertThat(row.next()).isFalse();
            }
            try(var statement=connection.createStatement();var row=statement.executeQuery("SELECT count(*) FROM app.staff_recovery_codes")){row.next();assertThat(row.getInt(1)).isEqualTo(10);}
            assertThat(String.join("",answers.shown)).doesNotContain(PASSWORD);
            assertThatThrownBy(()->OwnerSetup.enroll(connection,new Answers(true,true),()->KEY)).hasMessageContaining("already exist");
        });
    }
    @Test void aWrongCodeOrUnsavedRecoveryCodesStopTheSetup() throws Exception {
        rolledBack(true,connection->assertThatThrownBy(()->OwnerSetup.enroll(connection,new Answers(true,false),()->KEY)).hasMessageContaining("No Owner account was created"));
        rolledBack(true,connection->assertThatThrownBy(()->OwnerSetup.enroll(connection,new Answers(false,true),()->KEY)).hasMessageContaining("No Owner was created"));
    }
}
