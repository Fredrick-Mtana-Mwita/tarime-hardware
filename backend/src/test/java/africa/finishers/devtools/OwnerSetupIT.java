package africa.finishers.devtools;

import africa.finishers.FoundationIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import javax.sql.DataSource;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the real enrollment inside a transaction that is always rolled back, so the shared test data is untouched. */
@SpringBootTest
class OwnerSetupIT {
    static final String PASSWORD="Owner setup testing phrase 2026!";
    @Autowired DataSource data;
    @Autowired PasswordEncoder passwords;
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry registry) throws Exception {FoundationIT.isolatedDatabase(registry);}

    static class Answers implements OwnerSetup.Terminal {
        final List<String> shown=new ArrayList<>(),asked=new ArrayList<>();final String repeated;
        Answers(String repeated){this.repeated=repeated;}
        public void print(String format,Object... values){shown.add(String.format(format,values));}
        public String ask(String prompt){asked.add(prompt);return prompt.startsWith("Owner full")?"Test Owner":"first.owner";}
        public char[] askHidden(String prompt){asked.add(prompt);return (prompt.startsWith("Repeat")?repeated:PASSWORD).toCharArray();}
    }
    static void enroll(Connection connection,Answers answers) throws Exception {
        OwnerSetup.refuseIfStaffExist(connection);OwnerSetup.saveOwner(connection,OwnerSetup.askOwner(answers));
    }
    static void reset(Connection connection,Answers answers) throws Exception {
        OwnerSetup.savePassword(connection,OwnerSetup.askNewPassword(answers,OwnerSetup.owners(connection)));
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

    @Test void theFirstOwnerNeedsOnlyANameUsernameAndPassword() throws Exception {
        rolledBack(true,connection->{
            var answers=new Answers(PASSWORD);enroll(connection,answers);
            try(var statement=connection.createStatement();var row=statement.executeQuery("SELECT username,role,active,password_hash,password_change_required FROM app.staff_accounts")){
                assertThat(row.next()).isTrue();
                assertThat(row.getString("username")).isEqualTo("first.owner");assertThat(row.getString("role")).isEqualTo("OWNER");
                assertThat(row.getBoolean("active")).isTrue();assertThat(row.getBoolean("password_change_required")).isFalse();
                assertThat(passwords.matches(PASSWORD,row.getString("password_hash"))).isTrue();
                assertThat(row.next()).isFalse();
            }
            assertThat(answers.asked).hasSize(4);
            assertThat(String.join("",answers.shown)).doesNotContain(PASSWORD);
            assertThatThrownBy(()->enroll(connection,new Answers(PASSWORD))).hasMessageContaining("already exist");
        });
    }
    @Test void aForgottenOwnerPasswordIsReplacedOnlyWhenBothEntriesMatch() throws Exception {
        rolledBack(true,connection->{
            assertThatThrownBy(()->reset(connection,new Answers(PASSWORD))).hasMessageContaining("no Owner yet");
            enroll(connection,new Answers(PASSWORD));
            try(var statement=connection.createStatement()){statement.executeUpdate("UPDATE app.staff_accounts SET password_hash='forgotten'");}
            assertThatThrownBy(()->reset(connection,new Answers("something else entirely"))).hasMessageContaining("do not match");
            var answers=new Answers(PASSWORD);reset(connection,answers);
            try(var statement=connection.createStatement();var row=statement.executeQuery("SELECT s.password_hash,s.session_version,(SELECT count(*) FROM app.audit_events WHERE event_type='OWNER_PASSWORD_RESET' AND actor_id=s.id) FROM app.staff_accounts s")){
                row.next();assertThat(passwords.matches(PASSWORD,row.getString(1))).isTrue();assertThat(row.getLong(2)).isEqualTo(1);assertThat(row.getInt(3)).isEqualTo(1);
            }
            assertThat(String.join("",answers.shown)).contains("first.owner").doesNotContain(PASSWORD);
        });
    }
    @Test void aMistypedPasswordStopsTheSetup() throws Exception {
        rolledBack(true,connection->{
            assertThatThrownBy(()->enroll(connection,new Answers("something else entirely"))).hasMessageContaining("do not match");
            try(var statement=connection.createStatement();var row=statement.executeQuery("SELECT count(*) FROM app.staff_accounts")){row.next();assertThat(row.getInt(1)).isZero();}
        });
    }
}
