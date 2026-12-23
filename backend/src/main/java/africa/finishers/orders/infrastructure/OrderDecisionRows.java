package africa.finishers.orders.infrastructure;

import africa.finishers.orders.application.OrderModels.Decision;
import africa.finishers.orders.application.OrderModels.Return;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import java.util.UUID;

final class OrderDecisionRows {
    private OrderDecisionRows(){}
    static Decision find(JdbcTemplate jdbc,UUID orderId){
        var rows=jdbc.query("SELECT decision,reason,decided_at FROM app.order_decisions WHERE order_id=?",
                (r,n)->new Decision(r.getString(1),r.getString(2),r.getTimestamp(3).toInstant()),orderId);
        return rows.isEmpty()?null:rows.getFirst();
    }
    static List<Return> returns(JdbcTemplate jdbc,UUID orderId){
        return jdbc.query("""
                SELECT r.id,r.variant_id,i.product_name,i.variant_label,i.unit,r.quantity,r.condition,r.value,r.reason,r.returned_at
                FROM app.order_returns r JOIN app.customer_order_items i ON i.order_id=r.order_id AND i.variant_id=r.variant_id
                WHERE r.order_id=? ORDER BY r.returned_at,r.id
                """,(r,n)->new Return(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),r.getString(4),r.getString(5),
                r.getBigDecimal(6),r.getString(7),r.getBigDecimal(8),r.getString(9),r.getTimestamp(10).toInstant()),orderId);
    }
}
