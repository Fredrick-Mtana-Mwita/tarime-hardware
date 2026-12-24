package africa.finishers.identity.application;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface CustomerRepository {
    record Credentials(CustomerProfile profile,String passwordHash,boolean active,long sessionVersion) {
        @Override public String toString(){return "Credentials[redacted]";}
    }
    Optional<Credentials> findByPhone(String phone);
    void insert(UUID id,String name,String phone,String email,String passwordHash);
    /** Replaces any earlier code and returns when the new one stops working. */
    Instant saveReset(UUID customer,String codeHash,UUID staff);
    /** Uses up the code. False when it is wrong, expired or already used. */
    boolean consumeReset(UUID customer,String codeHash);
    void changePassword(UUID customer,String passwordHash);
}
