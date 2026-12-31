package africa.finishers.identity.application;

public interface AuthenticationThrottle {
    enum Operation { LOGIN, CUSTOMER_ACCOUNT_LOGIN, REGISTRATION, STAFF_LOGIN, STAFF_ACCOUNT_LOGIN, STAFF_PASSWORD_CHANGE,
        PASSWORD_RESET, ACCOUNT_PASSWORD_RESET, STAFF_CUSTOMER_RESET, STAFF_MFA_ENROL, STAFF_MFA_VERIFY, STAFF_RECOVERY_CODES }
    void check(Operation operation,String clientAddress);
    /** Forgets earlier attempts, for example after a password was replaced. */
    void clear(Operation operation,String clientAddress);
}
