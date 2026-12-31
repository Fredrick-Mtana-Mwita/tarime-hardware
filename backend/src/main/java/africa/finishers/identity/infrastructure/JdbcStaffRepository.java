package africa.finishers.identity.infrastructure;

import africa.finishers.identity.application.StaffRepository;
import africa.finishers.identity.application.StaffPrincipal;
import africa.finishers.identity.domain.StaffRole;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcStaffRepository implements StaffRepository {
    private final JdbcTemplate jdbc;
    public JdbcStaffRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private static StaffPrincipal principal(java.sql.ResultSet r,boolean enrolled) throws java.sql.SQLException {
        return new StaffPrincipal(r.getObject("id",UUID.class),r.getString("username"),r.getString("name"),StaffRole.valueOf(r.getString("role")),
                r.getLong("session_version"),r.getBoolean("password_change_required"),enrolled,r.getBoolean("mfa_recovery_pending"));
    }
    private static final RowMapper<Stored> STORED=(r,n)->new Stored(principal(r,r.getString("mfa_secret_encrypted")!=null),r.getString("password_hash"),r.getBoolean("active"),
            r.getString("mfa_secret_encrypted"),r.getLong("mfa_last_step"),r.getString("mfa_pending_secret_encrypted"),
            r.getTimestamp("mfa_pending_at")==null?null:r.getTimestamp("mfa_pending_at").toInstant());
    public Optional<Stored> findUsername(String username,boolean lock){return jdbc.query("SELECT * FROM app.staff_accounts WHERE username=?"+(lock?" FOR UPDATE":""),STORED,username).stream().findFirst();}
    public Optional<Stored> findId(UUID id,boolean lock){return jdbc.query("SELECT * FROM app.staff_accounts WHERE id=?"+(lock?" FOR UPDATE":""),STORED,id).stream().findFirst();}
    public void recordLogin(Stored staff,long step){
        if(step>=0)jdbc.update("UPDATE app.staff_accounts SET mfa_last_step=? WHERE id=? AND mfa_last_step<?",step,staff.profile().id(),step);
        audit(staff.profile().id(),"STAFF_SIGNED_IN",staff.profile().id());
    }
    public boolean consumeRecovery(UUID id,String hash){
        boolean consumed=jdbc.update("""
                UPDATE app.staff_recovery_codes SET used_at=now() WHERE staff_id=? AND code_hash=? AND used_at IS NULL AND expires_at>now()
                 AND EXISTS(SELECT 1 FROM app.staff_accounts WHERE id=? AND role='OWNER' AND mfa_secret_encrypted IS NOT NULL)""",id,hash,id)==1;
        if(consumed)audit(id,"STAFF_RECOVERY_CODE_USED",id);return consumed;
    }
    public List<Account> accounts(){return jdbc.query("SELECT id,username,name,role,session_version,password_change_required,active,mfa_recovery_pending,mfa_secret_encrypted IS NOT NULL AS enrolled FROM app.staff_accounts ORDER BY name,id",
            (r,n)->new Account(principal(r,r.getBoolean("enrolled")),r.getBoolean("active")));}
    public void create(UUID actor,UUID id,String username,String name,StaffRole role,String passwordHash){
        jdbc.update("INSERT INTO app.staff_accounts(id,username,name,role,password_hash) VALUES(?,?,?,?,?)",id,username,name,role.name(),passwordHash);audit(actor,"STAFF_CREATED",id);
    }
    public void changeAccess(UUID actor,UUID id,String name,StaffRole role,boolean active){
        jdbc.update("UPDATE app.staff_accounts SET name=?,role=?,active=?,session_version=session_version+1 WHERE id=?",name,role.name(),active,id);audit(actor,"STAFF_ACCESS_CHANGED",id);
    }
    public void changePassword(UUID id,String hash){
        jdbc.update("UPDATE app.staff_accounts SET password_hash=?,password_change_required=false,session_version=session_version+1 WHERE id=?",hash,id);audit(id,"STAFF_PASSWORD_CHANGED",id);
    }
    /** Only the password and the temporary-password flag change here: the authenticator is deliberately left alone. */
    public void resetPassword(UUID actor,UUID id,String temporaryHash){
        jdbc.update("UPDATE app.staff_accounts SET password_hash=?,password_change_required=true,session_version=session_version+1 WHERE id=?",temporaryHash,id);audit(actor,"STAFF_PASSWORD_RESET",id);
    }
    public void savePendingSecret(UUID id,String encrypted,Instant at){
        jdbc.update("UPDATE app.staff_accounts SET mfa_pending_secret_encrypted=?,mfa_pending_at=? WHERE id=? AND mfa_secret_encrypted IS NULL",encrypted,java.sql.Timestamp.from(at),id);
        audit(id,"STAFF_AUTHENTICATOR_ENROLMENT_STARTED",id);
    }
    public void activatePending(UUID id,long step){
        int changed=jdbc.update("""
                UPDATE app.staff_accounts SET mfa_secret_encrypted=mfa_pending_secret_encrypted,mfa_pending_secret_encrypted=NULL,mfa_pending_at=NULL,
                 mfa_last_step=?,mfa_recovery_pending=(role='OWNER'),session_version=session_version+1
                 WHERE id=? AND mfa_secret_encrypted IS NULL AND mfa_pending_secret_encrypted IS NOT NULL""",step,id);
        if(changed!=1)throw new IllegalStateException("Authenticator enrolment was not activated");
        jdbc.update("DELETE FROM app.staff_recovery_codes WHERE staff_id=?",id);
        audit(id,"STAFF_AUTHENTICATOR_ENROLLED",id);
    }
    public boolean resetAuthenticator(UUID actor,UUID id){
        boolean done=jdbc.update("""
                UPDATE app.staff_accounts SET mfa_secret_encrypted=NULL,mfa_pending_secret_encrypted=NULL,mfa_pending_at=NULL,mfa_last_step=-1,
                 mfa_recovery_pending=false,session_version=session_version+1 WHERE id=? AND role<>'OWNER'""",id)==1;
        if(done){jdbc.update("DELETE FROM app.staff_recovery_codes WHERE staff_id=?",id);audit(actor,"STAFF_AUTHENTICATOR_RESET",id);}
        return done;
    }
    public boolean replaceRecoveryCodes(UUID id,List<String> hashes){
        Integer eligible=jdbc.queryForObject("SELECT count(*) FROM app.staff_accounts WHERE id=? AND role='OWNER' AND mfa_secret_encrypted IS NOT NULL AND mfa_recovery_pending",Integer.class,id);
        if(eligible==null||eligible!=1)return false;
        jdbc.update("DELETE FROM app.staff_recovery_codes WHERE staff_id=?",id);
        for(String hash:hashes)jdbc.update("INSERT INTO app.staff_recovery_codes(staff_id,code_hash,expires_at) VALUES(?,?,now()+interval '365 days')",id,hash);
        audit(id,"STAFF_RECOVERY_CODES_ISSUED",id);return true;
    }
    public int unusedRecoveryCodes(UUID id){
        Integer count=jdbc.queryForObject("SELECT count(*) FROM app.staff_recovery_codes WHERE staff_id=? AND used_at IS NULL AND expires_at>now()",Integer.class,id);return count==null?0:count;
    }
    public boolean confirmRecoveryCodes(UUID id){
        boolean done=jdbc.update("UPDATE app.staff_accounts SET mfa_recovery_pending=false,session_version=session_version+1 WHERE id=? AND role='OWNER' AND mfa_recovery_pending",id)==1;
        if(done)audit(id,"STAFF_RECOVERY_CODES_CONFIRMED",id);return done;
    }
    public void audit(UUID actor,String event,UUID target){
        jdbc.update("INSERT INTO app.audit_events(event_id,occurred_at,actor_id,actor_type,event_type,target_type,target_reference) VALUES(?,now(),?,'STAFF',?,'STAFF_ACCOUNT',?)",UUID.randomUUID(),actor,event,target.toString());
    }
}
