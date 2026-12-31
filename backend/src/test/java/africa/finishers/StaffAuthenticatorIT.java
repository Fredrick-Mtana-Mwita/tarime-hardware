package africa.finishers;

import africa.finishers.identity.application.*;
import africa.finishers.identity.domain.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.net.*;
import java.net.http.*;
import java.time.Clock;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** Every staff account needs an authenticator: restricted enrolment session, enrolment, sign-in, Owner reset. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StaffAuthenticatorIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired StaffAccounts staff;
    @Autowired Clock clock;
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final String PASSWORD="Staff authenticator passphrase 2026!",CHANGED="A changed private staff passphrase 2026!";
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry registry) throws Exception {
        FoundationIT.isolatedDatabase(registry);StaffFixtures.configure(registry);
        registry.add("FPA_STAFF_RECOVERY_ENABLED",()->"true");
    }
    @BeforeEach void resetThrottle(){jdbc.update("DELETE FROM app.auth_rate_limits");}
    StaffFixtures.Account account(StaffRole role,boolean temporary,boolean enrolled){return StaffFixtures.insert(jdbc,passwords,clock,"mfa-",role,PASSWORD,temporary,enrolled);}
    class Browser {
        final CookieManager cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);
        final HttpClient http=HttpClient.newBuilder().cookieHandler(cookies).build();String csrf;
        HttpResponse<String> get(String path) throws Exception {return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).GET().build(),HttpResponse.BodyHandlers.ofString());}
        void token() throws Exception {csrf=JSON.readTree(get("/api/security/csrf").body()).get("token").asText();}
        HttpResponse<String> post(String path,Object body) throws Exception {return post(path,body,csrf);}
        HttpResponse<String> post(String path,Object body,String token) throws Exception {
            var r=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).header("Content-Type","application/json");if(token!=null)r.header("X-CSRF-TOKEN",token);
            return http.send(r.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        }
        HttpResponse<String> login(StaffFixtures.Account a,String password,String code) throws Exception {
            token();var body=new HashMap<String,Object>();body.put("username",a.username());body.put("password",password);if(code!=null)body.put("code",code);
            var result=post("/api/staff/auth/login",body);if(result.statusCode()==200)token();return result;
        }
        /** Password-only sign-in of an account that has no authenticator yet. */
        Browser restricted(StaffFixtures.Account a) throws Exception {assertThat(login(a,PASSWORD,null).statusCode()).isEqualTo(200);return this;}
        String sessionId(){return cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("JSESSIONID")).findFirst().orElseThrow().getValue();}
        JsonNode json(HttpResponse<String> r) throws Exception {return JSON.readTree(r.body());}
        HttpResponse<String> verify(String code) throws Exception {return post("/api/staff/auth/authenticator/verify",Map.of("code",code));}
        HttpResponse<String> start() throws Exception {return post("/api/staff/auth/authenticator",Map.of());}
    }
    /** The secret the server generated, read back through the vault so tests can compute valid or deliberately stale codes. */
    byte[] pendingSecret(UUID id){return StaffFixtures.VAULT.decrypt(id,jdbc.queryForObject("SELECT mfa_pending_secret_encrypted FROM app.staff_accounts WHERE id=?",String.class,id));}
    String codeFor(byte[] secret,long offset){return Totp.code(secret,clock.instant().getEpochSecond()/30+offset,6);}

    static final List<String> STAFF_ENDPOINTS=List.of("/api/staff/orders","/api/staff/notifications","/api/staff/accounts","/api/staff/fulfilment","/api/staff/inventory?branch=TARIME",
            "/api/staff/inventory/receipts","/api/staff/catalogue/products","/api/staff/reports/sales","/api/staff/finance/orders/00000000-0000-0000-0000-000000000001");

    @Test void staffWithoutAnAuthenticatorGetsOnlyTheRestrictedEnrolmentSession() throws Exception {
        for(var role:List.of(StaffRole.SALES,StaffRole.INVENTORY,StaffRole.DELIVERY)){
            var a=account(role,false,false);var b=new Browser();b.token();String before=b.sessionId();
            var login=b.login(a,PASSWORD,null);assertThat(login.statusCode()).isEqualTo(200);assertThat(b.sessionId()).isNotEqualTo(before);
            assertThat(b.json(login).get("mfaEnrolled").asBoolean()).isFalse();assertThat(login.body()).doesNotContain(PASSWORD,"mfaSecret","passwordHash","pending");
            assertThat(b.get("/api/staff/me").statusCode()).isEqualTo(200);
            for(var path:STAFF_ENDPOINTS)assertThat(b.get(path).statusCode()).as(role+" "+path).isEqualTo(403);
            assertThat(b.post("/api/staff/orders/"+UUID.randomUUID()+"/confirm",Map.of()).statusCode()).isEqualTo(403);
            assertThat(b.post("/api/staff/inventory/receipts",Map.of()).statusCode()).isEqualTo(403);
            assertThat(b.post("/api/staff/accounts",Map.of("username","x-"+UUID.randomUUID(),"name","Nope","role","SALES","temporaryPassword",PASSWORD)).statusCode()).isEqualTo(403);
            assertThat(b.post("/api/staff/auth/password",Map.of("currentPassword",PASSWORD,"newPassword",CHANGED)).statusCode()).isEqualTo(403);
        }
    }
    @Test void aCodeSentByAnAccountWithoutAnAuthenticatorGrantsNothingExtra() throws Exception {
        var a=account(StaffRole.SALES,false,false);var b=new Browser();
        assertThat(b.login(a,PASSWORD,"123456").statusCode()).isEqualTo(200);assertThat(b.get("/api/staff/orders").statusCode()).isEqualTo(403);
    }
    @Test void aTemporaryPasswordMustBeChangedBeforeEnrolmentAndEnrolmentThenFollows() throws Exception {
        var a=account(StaffRole.SALES,true,false);var b=new Browser().restricted(a);
        assertThat(b.start().statusCode()).isEqualTo(403);assertThat(b.verify("123456").statusCode()).isEqualTo(403);
        var changed=b.post("/api/staff/auth/password",Map.of("currentPassword",PASSWORD,"newPassword",CHANGED));assertThat(changed.statusCode()).isEqualTo(200);
        assertThat(b.json(changed).get("passwordChangeRequired").asBoolean()).isFalse();assertThat(b.json(changed).get("mfaEnrolled").asBoolean()).isFalse();b.token();
        assertThat(b.get("/api/staff/orders").statusCode()).isEqualTo(403);
        assertThat(b.start().statusCode()).isEqualTo(200);
    }
    @Test void enrolmentStoresTheKeyEncryptedActivatesOnlyWithAValidCodeAndOpensTheWorkspace() throws Exception {
        var a=account(StaffRole.SALES,false,false);var b=new Browser().restricted(a);String before=b.sessionId();
        var started=b.start();assertThat(started.statusCode()).isEqualTo(200);assertThat(started.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        String key=b.json(started).get("key").asText(),uri=b.json(started).get("uri").asText();
        assertThat(key).matches("[A-Z2-7]{32}");
        assertThat(uri).isEqualTo("otpauth://totp/Tarime%20Hardware:"+a.username()+"?secret="+key+"&issuer=Tarime%20Hardware&algorithm=SHA1&digits=6&period=30");
        assertThat(jdbc.queryForObject("SELECT mfa_secret_encrypted FROM app.staff_accounts WHERE id=?",String.class,a.id())).isNull();
        String pending=jdbc.queryForObject("SELECT mfa_pending_secret_encrypted FROM app.staff_accounts WHERE id=?",String.class,a.id());
        assertThat(pending).isNotBlank().doesNotContain(key);byte[] secret=pendingSecret(a.id());assertThat(Totp.base32(secret)).isEqualTo(key);
        assertThat(b.get("/api/staff/orders").statusCode()).isEqualTo(403);
        var done=b.verify(codeFor(secret,0));assertThat(done.statusCode()).isEqualTo(200);b.token();
        assertThat(b.json(done).get("mfaEnrolled").asBoolean()).isTrue();assertThat(done.body()).doesNotContain(key,"pending");assertThat(b.sessionId()).isNotEqualTo(before);
        assertThat(b.get("/api/staff/orders").statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT mfa_secret_encrypted IS NOT NULL AND mfa_pending_secret_encrypted IS NULL AND mfa_pending_at IS NULL FROM app.staff_accounts WHERE id=?",Boolean.class,a.id())).isTrue();
        for(var event:List.of("STAFF_AUTHENTICATOR_ENROLMENT_STARTED","STAFF_AUTHENTICATOR_ENROLLED"))
            assertThat(jdbc.queryForObject("SELECT count(*) FROM app.audit_events WHERE target_reference=? AND event_type=?",Integer.class,a.id().toString(),event)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app.audit_events WHERE target_reference=? AND (metadata::text LIKE ? OR event_type LIKE ?)",Integer.class,a.id().toString(),"%"+key+"%","%"+key+"%")).isZero();
        // Once enrolled the page cannot be used to replace the key.
        assertThat(b.get("/api/staff/me").statusCode()).isEqualTo(200);assertThat(b.start().statusCode()).isEqualTo(403);
    }
    @Test void wrongExpiredReplayedAndMalformedCodesDoNotEnrol() throws Exception {
        var a=account(StaffRole.INVENTORY,false,false);var b=new Browser().restricted(a);assertThat(b.start().statusCode()).isEqualTo(200);byte[] secret=pendingSecret(a.id());
        String valid=codeFor(secret,0);String wrong=valid.equals("000000")?"000001":"000000";
        for(String bad:List.of(wrong,"","abcdef","12345","1234567",codeFor(secret,-5),codeFor(secret,5))){
            var r=b.verify(bad);assertThat(r.statusCode()).as(bad).isIn(400);assertThat(r.body()).doesNotContain(Totp.base32(secret),valid);
        }
        assertThat(b.get("/api/staff/orders").statusCode()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT mfa_secret_encrypted IS NULL FROM app.staff_accounts WHERE id=?",Boolean.class,a.id())).isTrue();
        // A code for a step that has already been used on this account is a replay.
        jdbc.update("UPDATE app.staff_accounts SET mfa_last_step=? WHERE id=?",clock.instant().getEpochSecond()/30+1,a.id());
        assertThat(b.verify(valid).statusCode()).isEqualTo(400);assertThat(b.verify(codeFor(secret,1)).statusCode()).isEqualTo(400);
        jdbc.update("UPDATE app.staff_accounts SET mfa_last_step=-1 WHERE id=?",a.id());
        var ok=b.verify(valid);assertThat(ok.statusCode()).isEqualTo(200);
        // The code that enrolled the account cannot also sign it in a second time.
        assertThat(new Browser().login(a,PASSWORD,valid).statusCode()).isEqualTo(401);
    }
    @Test void anAbandonedEnrolmentNeitherLocksTheAccountNorLeavesAUsableSecretAndAFreshAttemptReplacesIt() throws Exception {
        var a=account(StaffRole.DELIVERY,false,false);var first=new Browser().restricted(a);String firstKey=first.json(first.start()).get("key").asText();byte[] oldSecret=pendingSecret(a.id());
        // The person never finishes. The half-finished key signs nobody in: the password alone still gives the restricted session only.
        var again=new Browser();assertThat(again.login(a,PASSWORD,codeFor(oldSecret,0)).statusCode()).isEqualTo(200);
        assertThat(again.get("/api/staff/fulfilment").statusCode()).isEqualTo(403);
        var fresh=again.json(again.start()).get("key").asText();assertThat(fresh).isNotEqualTo(firstKey);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app.staff_accounts WHERE id=? AND mfa_pending_secret_encrypted IS NOT NULL",Integer.class,a.id())).isEqualTo(1);
        // The abandoned key's codes no longer work; the replacement does.
        assertThat(again.verify(codeFor(oldSecret,0)).statusCode()).isEqualTo(400);
        assertThat(again.verify(codeFor(pendingSecret(a.id()),0)).statusCode()).isEqualTo(200);again.token();
        assertThat(again.get("/api/staff/fulfilment").statusCode()).isEqualTo(200);
    }
    @Test void aKeyThatIsNotConfirmedInTimeExpires() throws Exception {
        var a=account(StaffRole.SALES,false,false);var b=new Browser().restricted(a);assertThat(b.start().statusCode()).isEqualTo(200);byte[] secret=pendingSecret(a.id());
        jdbc.update("UPDATE app.staff_accounts SET mfa_pending_at=now()-interval '20 minutes' WHERE id=?",a.id());
        assertThat(b.verify(codeFor(secret,0)).statusCode()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT mfa_secret_encrypted IS NULL FROM app.staff_accounts WHERE id=?",Boolean.class,a.id())).isTrue();
        assertThat(b.verify(codeFor(secret,0)).statusCode()).isEqualTo(409);
        // Verifying before any key was requested is also refused.
        var c=account(StaffRole.SALES,false,false);assertThat(new Browser().restricted(c).verify("123456").statusCode()).isEqualTo(409);
    }
    @Test void enrolledStaffNeedAValidCodeAndEveryFailureLooksTheSame() throws Exception {
        var a=account(StaffRole.SALES,false,true);var other=account(StaffRole.SALES,false,true);
        var wrongPassword=new Browser().login(a,"not the password",a.code());
        var wrongCode=new Browser().login(a,PASSWORD,"000000".equals(a.rawCode())?"000001":"000000");
        var missingCode=new Browser().login(a,PASSWORD,null);var blank=new Browser().login(a,PASSWORD,"");var anotherAccountsCode=new Browser().login(a,PASSWORD,other.code());
        var unknown=new Browser().login(new StaffFixtures.Account(UUID.randomUUID(),"nobody-"+UUID.randomUUID(),StaffRole.SALES,null,jdbc,clock),PASSWORD,a.code());
        for(var r:List.of(wrongPassword,wrongCode,missingCode,blank,anotherAccountsCode,unknown)){assertThat(r.statusCode()).isEqualTo(401);assertThat(r.body()).isEqualTo(wrongPassword.body());}
        assertThat(wrongPassword.body()).doesNotContain(a.username(),"password","code is");
        var good=new Browser();var ok=good.login(a,PASSWORD,a.code());assertThat(ok.statusCode()).isEqualTo(200);assertThat(good.json(ok).get("mfaEnrolled").asBoolean()).isTrue();
        assertThat(good.get("/api/staff/orders").statusCode()).isEqualTo(200);
        // A previous step's code is replay-protected once a newer one was used.
        assertThat(new Browser().login(a,PASSWORD,a.rawCode()).statusCode()).isEqualTo(401);
        // A recovery code is an Owner-only way in: even a stored hash cannot bypass a non-Owner's authenticator.
        String recovery=RecoveryCodes.generate().getFirst();jdbc.update("INSERT INTO app.staff_recovery_codes(staff_id,code_hash,expires_at) VALUES(?,?,now()+interval '1 day')",a.id(),RecoveryCodes.hash(recovery));
        assertThat(new Browser().login(a,PASSWORD,recovery).statusCode()).isEqualTo(401);
    }
    @Test void enrolmentAttemptsAreThrottledLikeLogins() throws Exception {
        var a=account(StaffRole.SALES,false,false);var b=new Browser().restricted(a);assertThat(b.start().statusCode()).isEqualTo(200);byte[] secret=pendingSecret(a.id());
        String valid=codeFor(secret,0),wrong=valid.equals("000000")?"000001":"000000";
        for(int i=0;i<10;i++)assertThat(b.verify(wrong).statusCode()).isEqualTo(400);
        var blocked=b.verify(valid);assertThat(blocked.statusCode()).isEqualTo(429);assertThat(blocked.headers().firstValue("Retry-After")).isPresent();assertThat(blocked.body()).doesNotContain(valid);
        assertThat(jdbc.queryForObject("SELECT mfa_secret_encrypted IS NULL FROM app.staff_accounts WHERE id=?",Boolean.class,a.id())).isTrue();
        jdbc.update("DELETE FROM app.auth_rate_limits");
        var c=account(StaffRole.SALES,false,false);var d=new Browser().restricted(c);
        for(int i=0;i<9;i++)assertThat(d.start().statusCode()).isEqualTo(200);
        assertThat(d.start().statusCode()).isEqualTo(200);assertThat(d.start().statusCode()).isEqualTo(429);
    }
    @Test void ownerNeedsNoEnrolmentAndKeepsAuthenticatorAndRecoveryCodes() throws Exception {
        var owner=account(StaffRole.OWNER,false,true);var b=new Browser();assertThat(b.login(owner,PASSWORD,null).statusCode()).isEqualTo(401);
        assertThat(b.login(owner,PASSWORD,owner.code()).statusCode()).isEqualTo(200);
        assertThat(b.start().statusCode()).isEqualTo(403);
        assertThatThrownBy(()->jdbc.update("UPDATE app.staff_accounts SET mfa_secret_encrypted=NULL WHERE id=?",owner.id())).isInstanceOf(org.springframework.dao.DataAccessException.class);
        String recovery=RecoveryCodes.generate().getFirst();jdbc.update("INSERT INTO app.staff_recovery_codes(staff_id,code_hash,expires_at) VALUES(?,?,now()+interval '1 day')",owner.id(),RecoveryCodes.hash(recovery));
        var viaRecovery=new Browser().login(owner,PASSWORD,recovery);assertThat(viaRecovery.statusCode()).isEqualTo(200);assertThat(new Browser().login(owner,PASSWORD,recovery).statusCode()).isEqualTo(401);
    }
    @Test void ownerResetEndsSessionsClearsTheSecretRequiresNewEnrolmentAndIsAudited() throws Exception {
        var owner=account(StaffRole.OWNER,false,true);var o=new Browser();assertThat(o.login(owner,PASSWORD,owner.code()).statusCode()).isEqualTo(200);
        var target=account(StaffRole.SALES,false,true);var phone=new Browser();assertThat(phone.login(target,PASSWORD,target.code()).statusCode()).isEqualTo(200);
        assertThat(phone.get("/api/staff/orders").statusCode()).isEqualTo(200);
        long versionBefore=jdbc.queryForObject("SELECT session_version FROM app.staff_accounts WHERE id=?",Long.class,target.id());
        assertThat(o.post("/api/staff/accounts/"+target.id()+"/reset-authenticator",Map.of(),"invalid").statusCode()).isEqualTo(403);
        var reset=o.post("/api/staff/accounts/"+target.id()+"/reset-authenticator",Map.of());assertThat(reset.statusCode()).isEqualTo(200);
        assertThat(o.json(reset).get("profile").get("mfaEnrolled").asBoolean()).isFalse();assertThat(reset.body()).doesNotContain("mfa_secret","pending");
        assertThat(jdbc.queryForObject("SELECT mfa_secret_encrypted IS NULL AND mfa_pending_secret_encrypted IS NULL AND mfa_last_step=-1 AND session_version=?+1 FROM app.staff_accounts WHERE id=?",Boolean.class,versionBefore,target.id())).isTrue();
        assertThat(phone.get("/api/staff/orders").statusCode()).isEqualTo(401);assertThat(phone.get("/api/staff/me").statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app.audit_events WHERE event_type='STAFF_AUTHENTICATOR_RESET' AND actor_id=? AND target_reference=?",Integer.class,owner.id(),target.id().toString())).isEqualTo(1);
        // The old phone no longer opens anything: the password alone yields only the enrolment session.
        var again=new Browser();assertThat(again.login(target,PASSWORD,target.rawCode()).statusCode()).isEqualTo(200);assertThat(again.get("/api/staff/orders").statusCode()).isEqualTo(403);
        assertThat(again.start().statusCode()).isEqualTo(200);assertThat(again.verify(codeFor(pendingSecret(target.id()),0)).statusCode()).isEqualTo(200);again.token();
        assertThat(again.get("/api/staff/orders").statusCode()).isEqualTo(200);
    }
    @Test void resetIsRefusedForNonOwnersOtherOwnersSelfAndUnknownAccounts() throws Exception {
        var owner=account(StaffRole.OWNER,false,true);var other=account(StaffRole.OWNER,false,true);var o=new Browser();assertThat(o.login(owner,PASSWORD,owner.code()).statusCode()).isEqualTo(200);
        var victim=account(StaffRole.INVENTORY,false,true);
        for(var role:List.of(StaffRole.SALES,StaffRole.INVENTORY,StaffRole.DELIVERY)){
            var actor=account(role,false,true);var b=new Browser();assertThat(b.login(actor,PASSWORD,actor.code()).statusCode()).isEqualTo(200);
            assertThat(b.post("/api/staff/accounts/"+victim.id()+"/reset-authenticator",Map.of()).statusCode()).isEqualTo(403);
            assertThat(b.post("/api/staff/accounts/"+actor.id()+"/reset-authenticator",Map.of()).statusCode()).isEqualTo(403);
        }
        // An account still in the enrolment session cannot reset anything either.
        var unenrolled=account(StaffRole.SALES,false,false);var restricted=new Browser().restricted(unenrolled);
        assertThat(restricted.post("/api/staff/accounts/"+victim.id()+"/reset-authenticator",Map.of()).statusCode()).isEqualTo(403);
        assertThat(new Browser().post("/api/staff/accounts/"+victim.id()+"/reset-authenticator",Map.of(),null).statusCode()).isEqualTo(403);
        var guest=new Browser();guest.token();assertThat(guest.post("/api/staff/accounts/"+victim.id()+"/reset-authenticator",Map.of()).statusCode()).isEqualTo(401);
        assertThat(o.post("/api/staff/accounts/"+other.id()+"/reset-authenticator",Map.of()).statusCode()).isEqualTo(409);
        assertThat(o.post("/api/staff/accounts/"+owner.id()+"/reset-authenticator",Map.of()).statusCode()).isEqualTo(409);
        assertThat(o.post("/api/staff/accounts/"+UUID.randomUUID()+"/reset-authenticator",Map.of()).statusCode()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app.staff_accounts WHERE id IN (?,?,?) AND mfa_secret_encrypted IS NOT NULL",Integer.class,victim.id(),other.id(),owner.id())).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app.audit_events WHERE event_type='STAFF_AUTHENTICATOR_RESET' AND target_reference IN (?,?,?)",Integer.class,victim.id().toString(),other.id().toString(),owner.id().toString())).isZero();
        // The service itself refuses a non-Owner, independent of the URL rules.
        var salesActor=new StaffPrincipal(victim.id(),victim.username(),"x",StaffRole.INVENTORY,jdbc.queryForObject("SELECT session_version FROM app.staff_accounts WHERE id=?",Long.class,victim.id()),false,true);
        assertThatThrownBy(()->staff.resetAuthenticator(salesActor,victim.id())).isInstanceOfSatisfying(AuthProblem.class,e->assertThat(e.status()).isEqualTo(403));
    }
    @Test void anAccountOwnerCreatesStartsWithoutAnAuthenticatorAndCompletesBothSteps() throws Exception {
        var owner=account(StaffRole.OWNER,false,true);var o=new Browser();assertThat(o.login(owner,PASSWORD,owner.code()).statusCode()).isEqualTo(200);
        String username="new-"+UUID.randomUUID();var created=o.post("/api/staff/accounts",Map.of("username",username,"name","New Person","role","DELIVERY","temporaryPassword",PASSWORD));
        assertThat(created.statusCode()).isEqualTo(201);assertThat(o.json(created).get("profile").get("mfaEnrolled").asBoolean()).isFalse();
        var list=o.get("/api/staff/accounts");assertThat(list.body()).contains(username).doesNotContain("mfa_secret","pending");
        var person=new Browser();token(person);assertThat(person.post("/api/staff/auth/login",Map.of("username",username,"password",PASSWORD)).statusCode()).isEqualTo(200);person.token();
        assertThat(person.post("/api/staff/auth/password",Map.of("currentPassword",PASSWORD,"newPassword",CHANGED)).statusCode()).isEqualTo(200);person.token();
        assertThat(person.get("/api/staff/fulfilment").statusCode()).isEqualTo(403);assertThat(person.start().statusCode()).isEqualTo(200);
        UUID id=jdbc.queryForObject("SELECT id FROM app.staff_accounts WHERE username=?",UUID.class,username);
        assertThat(person.verify(codeFor(pendingSecret(id),0)).statusCode()).isEqualTo(200);person.token();assertThat(person.get("/api/staff/fulfilment").statusCode()).isEqualTo(200);
    }
    void token(Browser b) throws Exception {b.token();}
}
