package africa.finishers.identity.application;

import africa.finishers.identity.domain.RecoveryCodes;
import africa.finishers.identity.domain.StaffRole;
import africa.finishers.identity.domain.Totp;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.util.*;

@Service
public class StaffAccounts {
    public record Profile(UUID id,String username,String name,StaffRole role,boolean passwordChangeRequired,boolean mfaEnrolled,boolean recoveryCodesPending) {}
    /** The key is shown once to its owner so a phone can be set up; it is never stored or logged in clear text. */
    public record Enrolment(String key,String uri) {
        @Override public String toString(){return "StaffEnrolment[redacted]";}
    }
    /** The Owner's ten offline codes, shown once. */
    public record RecoveryCodeSet(List<String> codes) {
        @Override public String toString(){return "RecoveryCodeSet[redacted]";}
    }
    static final java.time.Duration ENROLMENT_WINDOW=java.time.Duration.ofMinutes(15);
    public record ManagedAccount(Profile profile,boolean active,long revision) {}
    private final StaffRepository repository;
    private final PasswordEncoder passwords;
    private final StaffSecrets secrets;
    private final Clock clock;
    private final String dummyHash;
    public StaffAccounts(StaffRepository repository,PasswordEncoder passwords,StaffSecrets secrets,Clock clock){
        this.repository=repository;this.passwords=passwords;this.secrets=secrets;this.clock=clock;
        this.dummyHash=passwords.encode(UUID.randomUUID().toString());
    }
    public static String username(String value){return value==null?"":value.strip().toLowerCase(Locale.ROOT);}
    public static Profile profile(StaffPrincipal p){return new Profile(p.id(),p.username(),p.name(),p.role(),p.passwordChangeRequired(),p.mfaEnrolled(),p.recoveryCodesPending());}
    private AuthProblem invalid(){return new AuthProblem(401,"Staff sign-in details are incorrect.");}
    /**
     * Password first, always. An account with an enrolled authenticator then needs a valid, unused six-digit code (or, for the Owner
     * only, an unused recovery code). A wrong password and a wrong code give the same answer. An account without an authenticator
     * gets only the restricted enrolment session from the controller.
     */
    @Transactional(timeout=20)
    public StaffPrincipal login(String login,String password,String code){
        var stored=repository.findUsername(username(login),true).orElse(null);
        boolean matches=passwords.matches(password,stored==null?dummyHash:stored.passwordHash());
        if(stored==null||!stored.active()||!matches)throw invalid();
        long step=-1;
        if(stored.encryptedSecret()!=null){
            byte[] secret=secrets.decrypt(stored.profile().id(),stored.encryptedSecret());
            try{step=Totp.match(secret,code,clock.instant().getEpochSecond(),stored.lastStep());}
            finally{Arrays.fill(secret,(byte)0);}
            if(step<0){
                String hash=stored.profile().role()==StaffRole.OWNER?RecoveryCodes.hash(code):null;
                if(hash==null||!repository.consumeRecovery(stored.profile().id(),hash))throw invalid();
            }
        }
        repository.recordLogin(stored,step);return stored.profile();
    }
    @Transactional(readOnly=true)
    public boolean current(StaffPrincipal principal){
        var stored=repository.findId(principal.id(),false).orElse(null);
        return stored!=null&&stored.active()&&stored.profile().version()==principal.version()
                &&stored.profile().role()==principal.role()&&stored.profile().passwordChangeRequired()==principal.passwordChangeRequired()
                &&stored.profile().mfaEnrolled()==principal.mfaEnrolled()&&stored.profile().recoveryCodesPending()==principal.recoveryCodesPending();
    }
    public StaffPrincipal require(StaffPrincipal principal,StaffRole... allowed){
        if(principal==null||!current(principal))throw new AuthProblem(401,"Please sign in again.");
        if(!principal.fullAccess()||Arrays.stream(allowed).noneMatch(role->role==principal.role()))throw new AuthProblem(403,"Your staff role does not allow this action.");
        return principal;
    }
    @Transactional(timeout=20)
    public StaffPrincipal changePassword(StaffPrincipal principal,String current,String replacement){
        var stored=repository.findId(principal.id(),true).orElseThrow(this::invalid);
        if(!stored.active()||stored.profile().version()!=principal.version())throw invalid();
        if(!passwords.matches(current,stored.passwordHash()))throw invalid();
        validatePassword(replacement);
        if(passwords.matches(replacement,stored.passwordHash()))throw new AuthProblem(400,"Choose a different password.");
        repository.changePassword(principal.id(),passwords.encode(replacement));
        return repository.findId(principal.id(),false).orElseThrow().profile();
    }
    /** Creates (or replaces) the unconfirmed key for a signed-in account that has no authenticator yet. */
    @Transactional(timeout=20)
    public Enrolment startEnrolment(StaffPrincipal principal){
        var stored=pendingEnrolment(principal);
        byte[] secret=Totp.newSecret();
        try{
            repository.savePendingSecret(stored.profile().id(),secrets.encrypt(stored.profile().id(),secret),clock.instant());
            String key=Totp.base32(secret);
            return new Enrolment(key,"otpauth://totp/Tarime%20Hardware:"+stored.profile().username()+"?secret="+key+"&issuer=Tarime%20Hardware&algorithm=SHA1&digits=6&period=30");
        }finally{Arrays.fill(secret,(byte)0);}
    }
    /** Activates the pending key only when the person proves their phone produces a fresh, unused code. */
    @Transactional(timeout=20)
    public StaffPrincipal confirmEnrolment(StaffPrincipal principal,String code){
        var stored=pendingEnrolment(principal);
        if(stored.pendingSecret()==null||stored.pendingAt()==null||stored.pendingAt().plus(ENROLMENT_WINDOW).isBefore(clock.instant()))
            throw new AuthProblem(409,"This set-up key has expired. Choose Start again to get a new key.");
        byte[] secret=secrets.decrypt(stored.profile().id(),stored.pendingSecret());long step;
        try{step=Totp.match(secret,code,clock.instant().getEpochSecond(),stored.lastStep());}finally{Arrays.fill(secret,(byte)0);}
        if(step<0)throw new AuthProblem(400,"That code was not accepted. Use the newest six-digit code from your authenticator app.");
        repository.activatePending(stored.profile().id(),step);
        return repository.findId(stored.profile().id(),false).orElseThrow().profile();
    }
    private StaffRepository.Stored pendingEnrolment(StaffPrincipal principal){
        var stored=repository.findId(principal.id(),true).orElseThrow(()->new AuthProblem(401,"Please sign in again."));
        if(!stored.active()||!current(principal))throw new AuthProblem(401,"Please sign in again.");
        if(stored.profile().passwordChangeRequired())throw new AuthProblem(403,"Change your temporary password first.");
        if(stored.encryptedSecret()!=null)throw new AuthProblem(409,"An authenticator is already set up. Ask the Owner to reset it if you lost your phone.");
        return stored;
    }
    /** The Owner's first enrolment ends with ten offline codes. They are shown once; asking again while unconfirmed replaces them. */
    @Transactional(timeout=20)
    public RecoveryCodeSet issueRecoveryCodes(StaffPrincipal principal){
        var stored=pendingRecovery(principal);
        List<String> codes=RecoveryCodes.generate();
        if(!repository.replaceRecoveryCodes(stored.profile().id(),codes.stream().map(RecoveryCodes::hash).toList()))throw new AuthProblem(409,"Recovery codes are not available for this account.");
        return new RecoveryCodeSet(codes);
    }
    /** The Owner says the codes are saved. Only then does the session get full access. */
    @Transactional(timeout=20)
    public StaffPrincipal confirmRecoveryCodes(StaffPrincipal principal){
        var stored=pendingRecovery(principal);
        if(repository.unusedRecoveryCodes(stored.profile().id())!=RecoveryCodes.COUNT)throw new AuthProblem(409,"Show the recovery codes first, then confirm that you saved them.");
        if(!repository.confirmRecoveryCodes(stored.profile().id()))throw new AuthProblem(409,"Recovery codes are not available for this account.");
        return repository.findId(stored.profile().id(),false).orElseThrow().profile();
    }
    private StaffRepository.Stored pendingRecovery(StaffPrincipal principal){
        var stored=repository.findId(principal.id(),true).orElseThrow(()->new AuthProblem(401,"Please sign in again."));
        if(!stored.active()||!current(principal))throw new AuthProblem(401,"Please sign in again.");
        if(stored.profile().role()!=StaffRole.OWNER||stored.encryptedSecret()==null||!stored.profile().recoveryCodesPending())
            throw new AuthProblem(409,"Recovery codes are not available for this account.");
        return stored;
    }
    /** Lost phone: only an Owner, only for another non-Owner. The person must enrol again at next sign-in. */
    @Transactional(timeout=20)
    public ManagedAccount resetAuthenticator(StaffPrincipal actor,UUID id){
        require(actor,StaffRole.OWNER);
        var stored=repository.findId(id,true).orElseThrow(()->new AuthProblem(404,"Staff account not found."));
        if(stored.profile().id().equals(actor.id())||stored.profile().role()==StaffRole.OWNER)
            throw new AuthProblem(409,"An Owner's authenticator cannot be reset here. Use the offline recovery codes or the private script on the shop computer.");
        if(!repository.resetAuthenticator(actor.id(),id))throw new AuthProblem(409,"An Owner's authenticator cannot be reset here.");
        var changed=repository.findId(id,false).orElseThrow();return new ManagedAccount(profile(changed.profile()),changed.active(),changed.profile().version());
    }
    @Transactional(readOnly=true)
    public List<ManagedAccount> list(StaffPrincipal actor){
        require(actor,StaffRole.OWNER);
        return repository.accounts().stream().map(a->new ManagedAccount(profile(a.profile()),a.active(),a.profile().version())).toList();
    }
    @Transactional
    public ManagedAccount create(StaffPrincipal actor,String rawUsername,String rawName,StaffRole role,String temporaryPassword){
        require(actor,StaffRole.OWNER);
        String login=username(rawUsername),name=validName(rawName);
        if(!login.matches("[a-z0-9][a-z0-9._-]{2,59}"))throw new AuthProblem(400,"Use a staff username of 3–60 lowercase letters, digits, dots, underscores or hyphens.");
        if(role==null||role==StaffRole.OWNER)throw new AuthProblem(400,"Choose Sales, Inventory or Delivery. The Owner is created by the protected setup process.");
        validatePassword(temporaryPassword);UUID id=UUID.randomUUID();
        try{repository.create(actor.id(),id,login,name,role,passwords.encode(temporaryPassword));}
        catch(DuplicateKeyException e){throw new AuthProblem(409,"This staff username is already in use.");}
        var stored=repository.findId(id,false).orElseThrow();return new ManagedAccount(profile(stored.profile()),true,stored.profile().version());
    }
    @Transactional
    public ManagedAccount change(StaffPrincipal actor,UUID id,long revision,String rawName,StaffRole role,boolean active){
        require(actor,StaffRole.OWNER);
        var stored=repository.findId(id,true).orElseThrow(()->new AuthProblem(404,"Staff account not found."));
        if(stored.profile().role()==StaffRole.OWNER||role==StaffRole.OWNER)throw new AuthProblem(409,"The Owner account cannot be changed through staff role editing.");
        if(role==null||revision!=stored.profile().version())throw new AuthProblem(409,"This staff account changed. Reload it before editing.");
        repository.changeAccess(actor.id(),id,validName(rawName),role,active);
        var changed=repository.findId(id,false).orElseThrow();return new ManagedAccount(profile(changed.profile()),changed.active(),changed.profile().version());
    }
    /** Replaces a forgotten staff password. The temporary one must be changed at the next sign-in. */
    @Transactional(timeout=20)
    public ManagedAccount resetPassword(StaffPrincipal actor,UUID id,long revision,String temporaryPassword){
        require(actor,StaffRole.OWNER);
        var stored=repository.findId(id,true).orElseThrow(()->new AuthProblem(404,"Staff account not found."));
        if(stored.profile().role()==StaffRole.OWNER)throw new AuthProblem(409,"The Owner password is reset with the private script on the shop computer.");
        if(revision!=stored.profile().version())throw new AuthProblem(409,"This staff account changed. Reload it before editing.");
        validatePassword(temporaryPassword);
        repository.resetPassword(actor.id(),id,passwords.encode(temporaryPassword));
        var changed=repository.findId(id,false).orElseThrow();return new ManagedAccount(profile(changed.profile()),changed.active(),changed.profile().version());
    }
    private String validName(String value){
        String name=value==null?"":value.strip();
        if(name.length()<2||name.length()>100||name.chars().anyMatch(Character::isISOControl))throw new AuthProblem(400,"Enter a staff name of 2–100 characters.");return name;
    }
    private void validatePassword(String value){if(value==null||value.length()<12||value.length()>128)throw new AuthProblem(400,"Use a password of 12–128 characters.");}
}
