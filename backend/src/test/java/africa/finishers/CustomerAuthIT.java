package africa.finishers;

import africa.finishers.identity.application.AuthenticationThrottle;
import africa.finishers.identity.application.AuthProblem;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class CustomerAuthIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired AuthenticationThrottle throttle;
    static final JsonMapper JSON=JsonMapper.builder().build();
    static final String PASSWORD="A local testing passphrase 2026!";
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry registry) throws Exception {FoundationIT.isolatedDatabase(registry);}
    @org.junit.jupiter.api.BeforeEach
    void resetTestOnlyThrottleBuckets(){jdbc.update("delete from app.auth_rate_limits");}

    class Browser {
        final CookieManager cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);
        final HttpClient http=HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).cookieHandler(cookies).build();
        String token;
        HttpResponse<String> get(String path) throws Exception {return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).GET().build(),HttpResponse.BodyHandlers.ofString());}
        JsonNode csrf() throws Exception {var result=get("/api/security/csrf");assertThat(result.statusCode()).isEqualTo(200);var value=JSON.readTree(result.body());token=value.get("token").asText();return value;}
        HttpResponse<String> post(String path,Object body,boolean includeToken) throws Exception {
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).header("Content-Type","application/json");
            if(includeToken)request.header("X-CSRF-TOKEN",token);
            return http.send(request.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        }
        String sessionId(){return cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("JSESSIONID")).findFirst().orElseThrow().getValue();}
        HttpResponse<String> register(String phone) throws Exception {csrf();return post("/api/auth/register",registration(phone),true);}
    }
    static String phone(){return "+2557"+String.format("%08d",new java.security.SecureRandom().nextInt(100000000));}
    static Map<String,String> registration(String phone){return Map.of("name","Test Customer","phone",phone,"email","","password",PASSWORD);}

    @Test void registrationHashesPasswordsCreatesOnlyCustomerAndAuditsWithoutSecrets() throws Exception {
        var browser=new Browser();String phone=phone();
        assertThat(browser.get("/api/auth/me").statusCode()).isEqualTo(401);
        assertThat(browser.post("/api/auth/register",registration(phone),false).statusCode()).isEqualTo(403);
        browser.csrf();String previousSession=browser.sessionId();
        var body=new java.util.HashMap<>(registration(phone));body.put("role","OWNER");body.put("active","true");body.put("contactVerified","true");
        var registered=browser.post("/api/auth/register",body,true);
        assertThat(registered.statusCode()).isEqualTo(201);
        var profile=JSON.readTree(registered.body());
        assertThat(profile.get("contactVerified").asBoolean()).isFalse();
        assertThat(registered.body()).doesNotContain(PASSWORD,"password","OWNER","passwordHash");
        assertThat(browser.sessionId()).isNotEqualTo(previousSession);
        String hash=jdbc.queryForObject("select password_hash from app.customer_accounts where phone=?",String.class,phone);
        assertThat(hash).startsWith("{pbkdf2}").isNotEqualTo(PASSWORD);
        assertThat(passwords.matches(PASSWORD,hash)).isTrue();
        assertThat(browser.get("/api/auth/me").statusCode()).isEqualTo(200);
        assertThat(browser.get("/api/admin/orders").statusCode()).isEqualTo(403);
        assertThat(jdbc.queryForObject("select count(*) from app.audit_events where event_type='CUSTOMER_REGISTERED' and target_reference=?",Integer.class,profile.get("id").asText())).isEqualTo(1);
    }

    @Test void validatesRegistrationAndEnforcesNormalizedPhoneUniqueness() throws Exception {
        var browser=new Browser();browser.csrf();String phone=phone();
        var weak=new java.util.HashMap<>(registration(phone));weak.put("password","short");
        var invalid=browser.post("/api/auth/register",weak,true);
        assertThat(invalid.statusCode()).isEqualTo(400);assertThat(invalid.body()).doesNotContain("short");
        assertThat(browser.register(phone).statusCode()).isEqualTo(201);
        browser.csrf();
        assertThat(browser.post("/api/auth/register",registration("0"+phone.substring(4)),true).statusCode()).isEqualTo(409);
    }

    @Test void csrfRotationLogoutAndLoginPersistOnlyThroughPrivateSession() throws Exception {
        var browser=new Browser();String phone=phone();browser.csrf();String stale=browser.token;
        assertThat(browser.post("/api/auth/register",registration(phone),true).statusCode()).isEqualTo(201);
        browser.token=stale;
        assertThat(browser.post("/api/auth/logout",Map.of(),true).statusCode()).isEqualTo(403);
        browser.csrf();assertThat(browser.post("/api/auth/logout",Map.of(),true).statusCode()).isEqualTo(204);
        assertThat(browser.get("/api/auth/me").statusCode()).isEqualTo(401);
        browser.csrf();String beforeLogin=browser.sessionId();
        var bad=browser.post("/api/auth/login",Map.of("phone",phone,"password","wrong"),true);
        assertThat(bad.statusCode()).isEqualTo(401);
        assertThat(bad.body()).doesNotContain(phone,"wrong");
        assertThat(browser.post("/api/auth/login",Map.of("phone",phone,"password",PASSWORD),true).statusCode()).isEqualTo(200);
        assertThat(browser.sessionId()).isNotEqualTo(beforeLogin);
        assertThat(browser.get("/api/auth/me").statusCode()).isEqualTo(200);
    }

    @Test void disablingAccountImmediatelyRevokesExistingSession() throws Exception {
        var browser=new Browser();String phone=phone();assertThat(browser.register(phone).statusCode()).isEqualTo(201);
        jdbc.update("update app.customer_accounts set active=false where phone=?",phone);
        assertThat(browser.get("/api/auth/me").statusCode()).isEqualTo(401);
        browser.csrf();assertThat(browser.post("/api/auth/login",Map.of("phone",phone,"password",PASSWORD),true).statusCode()).isEqualTo(401);
    }

    @Test void customersCannotChooseAnotherAccountOrWriteCatalogue() throws Exception {
        var a=new Browser();var b=new Browser();String first=phone();String second=phone();
        assertThat(a.register(first).statusCode()).isEqualTo(201);assertThat(b.register(second).statusCode()).isEqualTo(201);
        var other=JSON.readTree(b.get("/api/auth/me").body());
        var own=a.get("/api/auth/me?customerId="+other.get("id").asText());
        assertThat(JSON.readTree(own.body()).get("phone").asText()).isEqualTo(first);
        a.csrf();assertThat(a.post("/api/products",Map.of("name","Unauthorized"),true).statusCode()).isEqualTo(403);
        assertThat(a.get("/api/admin/staff").statusCode()).isEqualTo(403);
    }

    @Test void guessingOneCustomersPasswordIsStoppedWithoutBlockingOtherCustomers() throws Exception {
        var victim=new Browser();var other=new Browser();String target=phone();String neighbour=phone();
        assertThat(victim.register(target).statusCode()).isEqualTo(201);assertThat(other.register(neighbour).statusCode()).isEqualTo(201);
        var guesser=new Browser();guesser.csrf();
        for(int i=0;i<10;i++)assertThat(guesser.post("/api/auth/login",Map.of("phone",target,"password","wrong guess "+i),true).statusCode()).isEqualTo(401);
        assertThat(guesser.post("/api/auth/login",Map.of("phone",target,"password",PASSWORD),true).statusCode()).isEqualTo(429);
        assertThat(guesser.post("/api/auth/login",Map.of("phone",neighbour,"password",PASSWORD),true).statusCode()).isEqualTo(200);
    }

    static final String CHANGED="A different testing passphrase 2026!";
    @Autowired africa.finishers.identity.application.CustomerAccounts customers;
    String issue(String phone){
        UUID staff=UUID.randomUUID();jdbc.update("insert into app.staff_accounts(id,username,name,role,password_hash) values (?,?,'Reset helper','SALES','not-a-login-hash')",staff,"reset-"+staff);
        return customers.issueReset(staff,phone).code();
    }
    int reset(Browser browser,String phone,String code,String password) throws Exception {browser.csrf();return browser.post("/api/auth/password-reset",Map.of("phone",phone,"code",code,"newPassword",password),true).statusCode();}

    @Test void aResetCodeWorksOnceReplacesThePasswordAndSignsOutOtherDevices() throws Exception {
        var device=new Browser();String phone=phone();assertThat(device.register(phone).statusCode()).isEqualTo(201);
        String old=issue(phone),code=issue(phone);
        assertThat(jdbc.queryForObject("select code_hash from app.customer_password_resets r join app.customer_accounts c on c.id=r.customer_id where phone=?",String.class,phone)).hasSize(64).doesNotContain(code);
        var guest=new Browser();
        for(int i=0;i<11;i++){guest.csrf();guest.post("/api/auth/login",Map.of("phone",phone,"password","forgotten "+i),true);}
        assertThat(guest.post("/api/auth/password-reset",Map.of("phone",phone,"code",code,"newPassword",CHANGED),false).statusCode()).isEqualTo(403);
        assertThat(reset(guest,phone,old,CHANGED)).isEqualTo(400);
        assertThat(reset(guest,phone(),code,CHANGED)).isEqualTo(400);
        assertThat(reset(guest,phone,code,"short")).isEqualTo(400);
        assertThat(device.get("/api/auth/me").statusCode()).isEqualTo(200);
        // The code may be typed in small letters without the dash, and the phone in its local form.
        assertThat(reset(guest,"0"+phone.substring(4),code.toLowerCase().replace("-"," "),CHANGED)).isEqualTo(204);
        assertThat(reset(guest,phone,code,PASSWORD)).isEqualTo(400);
        assertThat(device.get("/api/auth/me").statusCode()).isEqualTo(401);
        guest.csrf();assertThat(guest.post("/api/auth/login",Map.of("phone",phone,"password",PASSWORD),true).statusCode()).isEqualTo(401);
        assertThat(guest.post("/api/auth/login",Map.of("phone",phone,"password",CHANGED),true).statusCode()).isEqualTo(200);
        assertThat(guest.get("/api/auth/me").statusCode()).isEqualTo(200);
    }
    @Test void expiredCodesDisabledAccountsAndGuessingAreRefused() throws Exception {
        var browser=new Browser();String phone=phone();assertThat(browser.register(phone).statusCode()).isEqualTo(201);
        String code=issue(phone);jdbc.update("update app.customer_password_resets set expires_at=now()-interval '1 second' where customer_id=(select id from app.customer_accounts where phone=?)",phone);
        assertThat(reset(new Browser(),phone,code,CHANGED)).isEqualTo(400);
        code=issue(phone);jdbc.update("update app.customer_accounts set active=false where phone=?",phone);
        assertThat(reset(new Browser(),phone,code,CHANGED)).isEqualTo(400);
        assertThatThrownBy(()->issue(phone)).isInstanceOfSatisfying(AuthProblem.class,e->assertThat(e.status()).isEqualTo(404));
        jdbc.update("update app.customer_accounts set active=true where phone=?",phone);
        for(int i=0;i<8;i++)assertThat(reset(new Browser(),phone,"AAAA-AAA"+(i+2),CHANGED)).isEqualTo(400);
        assertThat(reset(new Browser(),phone,code,CHANGED)).isEqualTo(429);
    }
    @Test void oneCodeUsedTwiceAtTheSameMomentWorksOnlyOnce() throws Exception {
        var browser=new Browser();String phone=phone();assertThat(browser.register(phone).statusCode()).isEqualTo(201);String code=issue(phone);
        var start=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            java.util.concurrent.Callable<Boolean> use=()->{start.await();try{customers.resetPassword(phone,code,CHANGED);return true;}catch(AuthProblem e){return false;}};
            var a=pool.submit(use);var b=pool.submit(use);start.countDown();
            assertThat(java.util.List.of(a.get(),b.get())).containsExactlyInAnyOrder(true,false);
        }
    }

    @Test void authenticationThrottleHasAtomicSharedDatabaseLimit() {
        String address="test-"+UUID.randomUUID();
        for(int i=0;i<30;i++)throttle.check(AuthenticationThrottle.Operation.LOGIN,address);
        assertThatThrownBy(()->throttle.check(AuthenticationThrottle.Operation.LOGIN,address)).isInstanceOfSatisfying(AuthProblem.class,e->assertThat(e.status()).isEqualTo(429));
        assertThat(jdbc.queryForObject("select max(length(client_key)) from app.auth_rate_limits",Integer.class)).isEqualTo(64);
    }
}
