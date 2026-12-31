package africa.finishers.identity.application;

import africa.finishers.identity.domain.StaffRole;
import java.io.Serializable;
import java.security.Principal;
import java.util.UUID;

/**
 * Session snapshot only. Every protected staff operation validates its current version, role and set-up state.
 * Full staff access needs a changed password, an enrolled authenticator and, for the Owner, confirmed recovery codes.
 */
public record StaffPrincipal(UUID id,String username,String name,StaffRole role,long version,boolean passwordChangeRequired,boolean mfaEnrolled,boolean recoveryCodesPending)
        implements Principal,Serializable {
    @Override public String getName(){return "staff:"+id;}
    /** Fail closed: anything short of every set-up step leaves only a restricted session. */
    public boolean fullAccess(){return !passwordChangeRequired&&mfaEnrolled&&!recoveryCodesPending;}
}
