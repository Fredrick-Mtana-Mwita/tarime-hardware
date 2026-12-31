package africa.finishers.identity.application;

import africa.finishers.identity.domain.StaffRole;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StaffRepository {
    record Stored(StaffPrincipal profile,String passwordHash,boolean active,String encryptedSecret,long lastStep,String pendingSecret,Instant pendingAt) {
        @Override public String toString(){return "StoredStaff[redacted]";}
    }
    Optional<Stored> findUsername(String username,boolean lock);
    Optional<Stored> findId(UUID id,boolean lock);
    /** Records the sign-in; a used authenticator step is remembered so the same code cannot be replayed. */
    void recordLogin(Stored staff,long step);
    /** Spends one unused, unexpired Owner recovery code. */
    boolean consumeRecovery(UUID id,String hash);
    record Account(StaffPrincipal profile,boolean active) {}
    List<Account> accounts();
    void create(UUID actor,UUID id,String username,String name,StaffRole role,String passwordHash);
    void changeAccess(UUID actor,UUID id,String name,StaffRole role,boolean active);
    void changePassword(UUID id,String hash);
    void resetPassword(UUID actor,UUID id,String temporaryHash);
    void audit(UUID actor,String event,UUID target);
    /** Replaces any earlier unconfirmed key; the active secret is never touched. */
    void savePendingSecret(UUID id,String encrypted,Instant at);
    /** Promotes the pending key to the active secret, records the used step and ends other sessions. An Owner then owes recovery codes. */
    void activatePending(UUID id,long step);
    /** Clears the active and pending secrets and the used step, and ends every session. Never applies to an Owner. */
    boolean resetAuthenticator(UUID actor,UUID id);
    /** Replaces all of the Owner's recovery codes with these hashes. Returns false for a non-Owner or an Owner without an authenticator. */
    boolean replaceRecoveryCodes(UUID id,List<String> hashes);
    int unusedRecoveryCodes(UUID id);
    /** Ends the Owner's obligation to confirm the codes and ends other sessions. */
    boolean confirmRecoveryCodes(UUID id);
}
