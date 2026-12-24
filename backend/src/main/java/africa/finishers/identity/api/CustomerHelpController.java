package africa.finishers.identity.api;

import africa.finishers.identity.application.*;
import africa.finishers.identity.domain.StaffRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Owner and Sales give a customer who forgot their password a one-time code. The code is shown once and never stored readable. */
@RestController
@RequestMapping("/api/staff/customers")
public class CustomerHelpController {
    public record Request(@NotBlank @Size(max=40) String phone) {}
    private final StaffAccounts staff;
    private final CustomerAccounts customers;
    private final AuthenticationThrottle throttle;
    public CustomerHelpController(StaffAccounts staff,CustomerAccounts customers,AuthenticationThrottle throttle){this.staff=staff;this.customers=customers;this.throttle=throttle;}
    @PostMapping("/reset-code")
    public CustomerAccounts.IssuedReset resetCode(Authentication auth,@Valid @RequestBody Request body){
        var actor=staff.require(StaffAuthController.principal(auth),StaffRole.OWNER,StaffRole.SALES);
        throttle.check(AuthenticationThrottle.Operation.STAFF_CUSTOMER_RESET,actor.id().toString());
        var issued=customers.issueReset(actor.id(),body.phone());
        throttle.clear(AuthenticationThrottle.Operation.ACCOUNT_PASSWORD_RESET,issued.phone());
        return issued;
    }
}
