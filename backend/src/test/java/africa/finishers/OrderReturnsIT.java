package africa.finishers;

import africa.finishers.identity.domain.StaffRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** Returns after delivery or collection: restocking, the refund due on the balance, notices and limits. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OrderReturnsIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;
    static final String REASON="Customer brought back unopened bags the same week.";
    @DynamicPropertySource static void isolated(DynamicPropertyRegistry registry) throws Exception {
        FoundationIT.isolatedDatabase(registry);
        registry.add("FPA_STAFF_MFA_KEY",()->Base64.getEncoder().encodeToString(new byte[32]));
    }
    @BeforeEach void resetThrottle(){jdbc.update("DELETE FROM app.auth_rate_limits");}

    /** Reuses the decision fixtures: an order for two pieces at 18.50, with five on hand. */
    OrderDecisionsIT fixtures(){var f=new OrderDecisionsIT();f.port=port;f.jdbc=jdbc;f.passwords=passwords;return f;}
    OrderDecisionsIT.Order delivered(OrderDecisionsIT f){
        var o=f.order("CONFIRMED","TARIME");
        // Delivered: the reservation was consumed and stock left the shop.
        jdbc.update("UPDATE app.stock_balances SET on_hand=3,reserved=0 WHERE variant_id=?",o.variant());
        jdbc.update("UPDATE app.stock_reservations SET remaining=0 WHERE order_id=?",o.id());
        jdbc.update("UPDATE app.customer_orders SET status='DELIVERED' WHERE id=?",o.id());
        return o;
    }
    Map<String,Object> request(UUID id,OrderDecisionsIT.Order o,String quantity,String condition){
        return Map.of("id",id,"variantId",o.variant(),"quantity",new BigDecimal(quantity),"condition",condition,"reason",REASON);
    }

    @Test void aResellableReturnRestocksOnceAndLeavesARefundDue() throws Exception {
        var f=fixtures();var o=delivered(f);
        var sales=f.new Browser(f.staff(StaffRole.SALES));
        jdbc.update("INSERT INTO app.payments(id,order_id,receipt_number,method,amount,currency,recorded_by) VALUES(?,?,?,'CASH',37,'TZS',(SELECT id FROM app.staff_accounts LIMIT 1))",
                UUID.randomUUID(),o.id(),"RCT-T-"+o.id().toString().substring(0,8));
        assertThat(f.new Browser(f.staff(StaffRole.INVENTORY)).post("/api/staff/orders/"+o.id()+"/returns",request(UUID.randomUUID(),o,"1","RESELLABLE")).statusCode()).isEqualTo(403);
        UUID id=UUID.randomUUID();
        var response=sales.post("/api/staff/orders/"+o.id()+"/returns",request(id,o,"1","RESELLABLE"));
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"condition\":\"RESELLABLE\"",REASON);
        assertThat(sales.post("/api/staff/orders/"+o.id()+"/returns",request(id,o,"1","RESELLABLE")).statusCode()).isEqualTo(200);
        assertThat(sales.post("/api/staff/orders/"+o.id()+"/returns",request(id,o,"1","DAMAGED")).statusCode()).isEqualTo(409);
        assertThat(f.onHand(o)).isEqualByComparingTo("4");
        assertThat(jdbc.queryForObject("SELECT amount_due_total FROM app.order_balances WHERE order_id=?",BigDecimal.class,o.id())).isEqualByComparingTo("18.50");
        assertThat(sales.get("/api/staff/finance/orders/"+o.id()).body()).contains("\"refundDue\":18.5");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app.customer_notifications WHERE order_id=? AND title='Goods returned'",Integer.class,o.id())).isOne();
        assertThat(sales.get("/api/staff/notifications").body()).contains("\"kind\":\"RETURNED\"");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app.audit_events WHERE target_reference=? AND event_type='ORDER_RETURN_RECORDED'",Integer.class,o.id().toString())).isOne();
    }
    @Test void damagedGoodsAreNotRestockedAndTheOrderedQuantityIsTheLimit() throws Exception {
        var f=fixtures();var o=delivered(f);
        var owner=f.new Browser(f.staff(StaffRole.SALES));
        assertThat(owner.post("/api/staff/orders/"+o.id()+"/returns",request(UUID.randomUUID(),o,"3","DAMAGED")).statusCode()).isEqualTo(409);
        assertThat(owner.post("/api/staff/orders/"+o.id()+"/returns",request(UUID.randomUUID(),o,"0","DAMAGED")).statusCode()).isEqualTo(400);
        assertThat(owner.post("/api/staff/orders/"+o.id()+"/returns",request(UUID.randomUUID(),o,"2","DAMAGED")).statusCode()).isEqualTo(200);
        assertThat(owner.post("/api/staff/orders/"+o.id()+"/returns",request(UUID.randomUUID(),o,"1","DAMAGED")).statusCode()).isEqualTo(409);
        assertThat(f.onHand(o)).isEqualByComparingTo("3");
        assertThat(jdbc.queryForObject("SELECT amount_due_total FROM app.order_balances WHERE order_id=?",BigDecimal.class,o.id())).isZero();
        assertThatThrownBy(()->jdbc.update("DELETE FROM app.order_returns WHERE order_id=?",o.id())).hasMessageContaining("append-only");
    }
    @Test void ordersThatHaveNotLeftTheShopCannotTakeReturns() throws Exception {
        var f=fixtures();var o=f.order("CONFIRMED","TARIME");
        var sales=f.new Browser(f.staff(StaffRole.SALES));
        assertThat(sales.post("/api/staff/orders/"+o.id()+"/returns",request(UUID.randomUUID(),o,"1","RESELLABLE")).statusCode()).isEqualTo(409);
        assertThat(f.onHand(o)).isEqualByComparingTo("5");
    }
}
