package africa.finishers.orders.application;

import africa.finishers.identity.application.StaffAccounts;
import africa.finishers.identity.application.StaffPrincipal;
import africa.finishers.identity.domain.StaffRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.UUID;

/** Owner and Sales record goods brought back after delivery or collection, one order line at a time. */
@Service
public class OrderReturns {
    public enum Condition { RESELLABLE,DAMAGED }
    /** {@code id} is chosen by the client so a retried save changes nothing. */
    public record Request(UUID id,UUID variantId,BigDecimal quantity,Condition condition,String reason) {}
    public interface Writer { void record(UUID orderId,UUID actorId,Request request); }
    private final StaffAccounts staff;
    private final Writer writer;
    private final StaffOrderReview.Reader reader;
    public OrderReturns(StaffAccounts staff,Writer writer,StaffOrderReview.Reader reader){this.staff=staff;this.writer=writer;this.reader=reader;}
    @Transactional(timeout=20)
    public OrderModels.Order record(StaffPrincipal actor,UUID orderId,Request request){
        staff.require(actor,StaffRole.OWNER,StaffRole.SALES);
        if(request==null||request.id()==null||request.variantId()==null||request.condition()==null)
            throw new OrderProblem(400,"Choose the returned item and its condition.");
        BigDecimal quantity=request.quantity();
        if(quantity==null||quantity.signum()<=0||quantity.stripTrailingZeros().scale()>3)
            throw new OrderProblem(400,"Enter a returned quantity above zero, with at most three decimal places.");
        String reason=request.reason()==null?"":request.reason().strip();
        if(reason.length()<10||reason.length()>500||reason.chars().anyMatch(c->c<32&&c!='\n'))
            throw new OrderProblem(400,"Enter a reason of 10 to 500 characters. The customer will see it.");
        writer.record(orderId,actor.id(),new Request(request.id(),request.variantId(),quantity,request.condition(),reason));
        return reader.find(orderId).orElseThrow(()->new OrderProblem(404,"Order not found."));
    }
}
