package africa.finishers.identity.application;

import africa.finishers.identity.domain.PhoneNumber;
import africa.finishers.identity.domain.ResetCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class CustomerAccounts {
    /** Session attribute holding the account version the session signed in with. */
    public static final String SESSION_VERSION="customerSessionVersion";
    public record IssuedReset(String name,String phone,String code,Instant expiresAt){
        @Override public String toString(){return "IssuedReset[redacted]";}
    }
    private final CustomerRepository repository;
    private final PasswordEncoder passwords;
    public CustomerAccounts(CustomerRepository repository,PasswordEncoder passwords){this.repository=repository;this.passwords=passwords;}

    @Transactional
    public CustomerProfile register(String name,String phone,String email,String password) {
        String normalized;
        try{normalized=PhoneNumber.normalize(phone);}catch(IllegalArgumentException exception){throw new AuthProblem(400,"Enter a valid phone number");}
        String displayName=name.strip();
        if(displayName.length()<2 || displayName.chars().anyMatch(Character::isISOControl))throw new AuthProblem(400,"Enter a valid name");
        String normalizedEmail=email==null || email.isBlank()?null:email.strip().toLowerCase(Locale.ROOT);
        UUID id=UUID.randomUUID();
        try{repository.insert(id,displayName,normalized,normalizedEmail,passwords.encode(password));}
        catch(DuplicateKeyException exception){throw new AuthProblem(409,"Unable to create an account with these details. If you already registered, sign in.");}
        return new CustomerProfile(id,displayName,normalized,normalizedEmail,false);
    }

    @Transactional(readOnly=true)
    public CustomerRepository.Credentials credentials(String phone){
        return repository.findByPhone(phone).orElse(null);
    }
    @Transactional(readOnly=true)
    public CustomerProfile profile(String phone){
        var stored=credentials(phone);
        if(stored==null || !stored.active())throw new AuthProblem(401,"Please sign in again");
        return stored.profile();
    }
    /** False once the account is disabled or its password was reset after this session signed in. */
    public boolean current(String phone,long sessionVersion){var stored=credentials(phone);return stored!=null && stored.active() && stored.sessionVersion()==sessionVersion;}

    /** The caller must already have checked that this staff member may help customers. */
    @Transactional
    public IssuedReset issueReset(UUID staff,String phone){
        String normalized;
        try{normalized=PhoneNumber.normalize(phone);}catch(IllegalArgumentException exception){throw new AuthProblem(400,"Enter a valid phone number.");}
        var stored=credentials(normalized);
        if(stored==null || !stored.active())throw new AuthProblem(404,"No active customer account uses this phone number.");
        String code=ResetCode.generate();
        var expires=repository.saveReset(stored.profile().id(),ResetCode.hash(code),staff);
        return new IssuedReset(stored.profile().name(),normalized,code,expires);
    }
    /** One answer for an unknown phone, a wrong code and an expired code, so nothing is learned about who has an account. */
    @Transactional
    public void resetPassword(String normalizedPhone,String code,String password){
        var stored=credentials(normalizedPhone);
        if(stored==null || !stored.active() || !repository.consumeReset(stored.profile().id(),ResetCode.hash(code)))
            throw new AuthProblem(400,"The phone number or reset code is incorrect, or the code has expired.");
        repository.changePassword(stored.profile().id(),passwords.encode(password));
    }
}
