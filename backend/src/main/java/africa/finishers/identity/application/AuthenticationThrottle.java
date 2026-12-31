package africa.finishers.identity.application;

public interface AuthenticationThrottle {
    enum Operation { LOGIN, REGISTRATION, STAFF_LOGIN, STAFF_ACCOUNT_LOGIN, STAFF_PASSWORD_CHANGE, STAFF_MFA_ENROL, STAFF_MFA_VERIFY }
    void check(Operation operation,String clientAddress);
}
