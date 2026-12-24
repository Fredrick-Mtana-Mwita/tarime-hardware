package africa.finishers.identity.infrastructure;

import africa.finishers.identity.application.CustomerProfile;
import africa.finishers.identity.application.CustomerRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCustomerRepository implements CustomerRepository {
    private final JdbcTemplate jdbc;
    public JdbcCustomerRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public Optional<Credentials> findByPhone(String phone){
        return jdbc.query("select * from app.customer_accounts where phone=?",(r,n)->new Credentials(
                new CustomerProfile(r.getObject("id",UUID.class),r.getString("name"),r.getString("phone"),r.getString("email"),r.getBoolean("contact_verified")),
                r.getString("password_hash"),r.getBoolean("active"),r.getLong("session_version")),phone).stream().findFirst();
    }
    public void insert(UUID id,String name,String phone,String email,String passwordHash){
        jdbc.update("insert into app.customer_accounts(id,name,phone,email,password_hash) values (?,?,?,?,?)",id,name,phone,email,passwordHash);
        jdbc.update("insert into app.audit_events(event_id,occurred_at,actor_id,actor_type,event_type,target_type,target_reference) values (?,now(),?,'CUSTOMER','CUSTOMER_REGISTERED','CUSTOMER',?)",UUID.randomUUID(),id,id.toString());
    }
    public Instant saveReset(UUID customer,String codeHash,UUID staff){
        var expires=jdbc.queryForObject("""
                insert into app.customer_password_resets(customer_id,code_hash,expires_at,created_by) values (?,?,now()+interval '30 minutes',?)
                on conflict(customer_id) do update set code_hash=excluded.code_hash,expires_at=excluded.expires_at,created_by=excluded.created_by returning expires_at
                """,java.sql.Timestamp.class,customer,codeHash,staff);
        audit(staff,"STAFF","CUSTOMER_RESET_CODE_CREATED",customer);return expires.toInstant();
    }
    public boolean consumeReset(UUID customer,String codeHash){
        return jdbc.update("delete from app.customer_password_resets where customer_id=? and code_hash=? and expires_at>now()",customer,codeHash)==1;
    }
    public void changePassword(UUID customer,String passwordHash){
        jdbc.update("update app.customer_accounts set password_hash=?,session_version=session_version+1 where id=?",passwordHash,customer);
        audit(customer,"CUSTOMER","CUSTOMER_PASSWORD_RESET",customer);
    }
    private void audit(UUID actor,String type,String event,UUID customer){
        jdbc.update("insert into app.audit_events(event_id,occurred_at,actor_id,actor_type,event_type,target_type,target_reference) values (?,now(),?,?,?,'CUSTOMER',?)",UUID.randomUUID(),actor,type,event,customer.toString());
    }
}
