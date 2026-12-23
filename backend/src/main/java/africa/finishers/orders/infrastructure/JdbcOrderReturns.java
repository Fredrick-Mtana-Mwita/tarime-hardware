package africa.finishers.orders.infrastructure;

import africa.finishers.orders.application.OrderProblem;
import africa.finishers.orders.application.OrderReturns;
import africa.finishers.orders.application.OrderReturns.Condition;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcOrderReturns implements OrderReturns.Writer {
    private final JdbcTemplate jdbc;
    public JdbcOrderReturns(JdbcTemplate jdbc){this.jdbc=jdbc;}
    record Header(String status,UUID customer,String reference,String branch,String currency){}
    record Line(String name,String unit,BigDecimal ordered,BigDecimal unitPrice){}
    public void record(UUID id,UUID actor,OrderReturns.Request request){
        // Locking the order serialises returns with each other and with payments, which lock the same row first.
        var rows=jdbc.query("SELECT status,customer_id,reference,branch_code,currency FROM app.customer_orders WHERE id=? FOR UPDATE",
                (r,n)->new Header(r.getString(1),r.getObject(2,UUID.class),r.getString(3),r.getString(4),r.getString(5)),id);
        if(rows.isEmpty())throw new OrderProblem(404,"Order not found.");
        var order=rows.getFirst();
        var previous=jdbc.query("SELECT order_id,variant_id,quantity,condition,reason FROM app.order_returns WHERE id=?",
                (r,n)->Objects.equals(r.getObject(1,UUID.class),id)&&Objects.equals(r.getObject(2,UUID.class),request.variantId())
                        &&r.getBigDecimal(3).compareTo(request.quantity())==0&&r.getString(4).equals(request.condition().name())&&r.getString(5).equals(request.reason()),request.id());
        if(!previous.isEmpty()){
            if(previous.getFirst())return;
            throw new OrderProblem(409,"This return was already saved with different details. Refresh the order.");
        }
        if(!order.status().equals("DELIVERED")&&!order.status().equals("COLLECTED"))
            throw new OrderProblem(409,"Returns can only be recorded after the order is delivered or collected. Cancel an order that has not left the shop.");
        var lines=jdbc.query("SELECT product_name,unit,quantity,unit_price FROM app.customer_order_items WHERE order_id=? AND variant_id=?",
                (r,n)->new Line(r.getString(1),r.getString(2),r.getBigDecimal(3),r.getBigDecimal(4)),id,request.variantId());
        if(lines.isEmpty())throw new OrderProblem(404,"That item is not on this order.");
        var line=lines.getFirst();
        BigDecimal returned=jdbc.queryForObject("SELECT COALESCE(sum(quantity),0) FROM app.order_returns WHERE order_id=? AND variant_id=?",BigDecimal.class,id,request.variantId());
        BigDecimal left=line.ordered().subtract(returned);
        if(request.quantity().compareTo(left)>0)
            throw new OrderProblem(409,left.signum()<=0?"All of this item was already returned.":"At most "+left.stripTrailingZeros().toPlainString()+" "+line.unit()+" of this item can still be returned.");
        // Same rounding as order lines: quantity x unit price, HALF_UP to two decimals.
        BigDecimal value=request.quantity().multiply(line.unitPrice()).setScale(2,RoundingMode.HALF_UP);
        boolean restock=request.condition()==Condition.RESELLABLE;
        if(restock&&jdbc.update("UPDATE app.stock_balances SET on_hand=on_hand+?,version=version+1 WHERE variant_id=? AND branch_code=?",
                request.quantity(),request.variantId(),order.branch())!=1)
            throw new OrderProblem(409,"There is no stock record for this item at the order's branch. Nothing was changed. Ask the Owner to check the stock record.");
        jdbc.update("INSERT INTO app.order_returns(id,order_id,variant_id,branch_code,quantity,condition,value,reason,actor_id) VALUES(?,?,?,?,?,?,?,?,?)",
                request.id(),id,request.variantId(),order.branch(),request.quantity(),request.condition().name(),value,request.reason(),actor);
        jdbc.update("INSERT INTO app.audit_events(event_id,occurred_at,actor_id,actor_type,event_type,target_type,target_reference,metadata) VALUES(?,now(),?,'STAFF','ORDER_RETURN_RECORDED','ORDER',?,jsonb_build_object('returnId',?::text,'condition',?::text,'quantity',?::numeric,'value',?::numeric))",
                UUID.randomUUID(),actor,id.toString(),request.id().toString(),request.condition().name(),request.quantity(),value);
        String qty=request.quantity().stripTrailingZeros().toPlainString();
        String message="The shop recorded the return of "+qty+" "+line.unit()+" of "+line.name()+" from order "+order.reference()+". Reason: "+request.reason()
                +" Value: "+order.currency()+" "+value.toPlainString()+". If you paid for these items, the shop will arrange your refund.";
        // A long product name plus a 500-character reason can pass the 1000-character column.
        if(message.length()>1000)message=message.substring(0,999)+"…";
        jdbc.update("INSERT INTO app.customer_notifications(id,customer_id,order_id,title,message) VALUES(?,?,?,'Goods returned',?)",UUID.randomUUID(),order.customer(),id,message);
        jdbc.update("INSERT INTO app.staff_order_notices(id,order_id,kind) VALUES(?,?,'RETURNED')",UUID.randomUUID(),id);
    }
}
