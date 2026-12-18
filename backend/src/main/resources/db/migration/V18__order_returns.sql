-- Returns of goods after delivery or collection. Owner/Sales record each returned line with a customer-facing reason.
-- Resellable goods go back on hand at the order's branch; damaged goods are recorded but not restocked.
-- The returned value (quantity x agreed unit price) comes off what the order owes, so a paid order shows "Refund due"
-- and the money goes back through the existing Owner-approved refund. The delivery fee is not returned automatically.
CREATE TABLE app.order_returns(
 id uuid PRIMARY KEY,
 order_id uuid NOT NULL,
 variant_id uuid NOT NULL,
 branch_code varchar(10) NOT NULL REFERENCES app.branches(code),
 quantity numeric(12,3) NOT NULL CHECK(quantity>0),
 condition varchar(10) NOT NULL CHECK(condition IN ('RESELLABLE','DAMAGED')),
 value numeric(19,2) NOT NULL CHECK(value>=0),
 reason varchar(500) NOT NULL CHECK(length(btrim(reason))>=10),
 actor_id uuid NOT NULL REFERENCES app.staff_accounts(id),
 returned_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(order_id,variant_id) REFERENCES app.customer_order_items(order_id,variant_id)
);
CREATE INDEX order_returns_order_idx ON app.order_returns(order_id,returned_at);
CREATE TRIGGER order_returns_history BEFORE UPDATE OR DELETE ON app.order_returns
 FOR EACH ROW EXECUTE FUNCTION app.append_only();

-- Same columns as V15; the amount due now subtracts returned goods.
CREATE OR REPLACE VIEW app.order_balances AS
SELECT o.id AS order_id, o.status, o.currency,
 CASE WHEN o.status IN ('PENDING','REJECTED','CANCELLED') THEN 0::numeric(19,2) ELSE COALESCE(o.total,0)-COALESCE(r.returned,0) END AS amount_due_total,
 COALESCE(p.paid,0)::numeric(19,2) AS paid,
 COALESCE(a.reversed,0)::numeric(19,2) AS reversed,
 COALESCE(a.refunded,0)::numeric(19,2) AS refunded,
 (COALESCE(p.paid,0)-COALESCE(a.reversed,0)-COALESCE(a.refunded,0))::numeric(19,2) AS net_paid
FROM app.customer_orders o
LEFT JOIN (SELECT order_id,sum(amount) AS paid FROM app.payments GROUP BY order_id) p ON p.order_id=o.id
LEFT JOIN (SELECT order_id,
             sum(amount) FILTER (WHERE kind='REVERSAL') AS reversed,
             sum(amount) FILTER (WHERE kind='REFUND') AS refunded
           FROM app.payment_adjustments WHERE status='APPROVED' GROUP BY order_id) a ON a.order_id=o.id
LEFT JOIN (SELECT order_id,sum(value) AS returned FROM app.order_returns GROUP BY order_id) r ON r.order_id=o.id;

-- V5 allowed one staff notice per order, so a rejection or cancellation after the submission notice failed.
-- An order now gets a notice for its submission, its decision and each return.
ALTER TABLE app.staff_order_notices DROP CONSTRAINT staff_order_notices_order_id_key;
CREATE INDEX staff_order_notices_order_idx ON app.staff_order_notices(order_id);
ALTER TABLE app.staff_order_notices DROP CONSTRAINT staff_order_notices_kind_check;
ALTER TABLE app.staff_order_notices ADD CONSTRAINT staff_order_notices_kind_check
 CHECK(kind IN ('SUBMITTED','REJECTED','CANCELLED','RETURNED'));

-- An order can have several returns, each with its own update.
DROP INDEX app.customer_notifications_once;
CREATE UNIQUE INDEX customer_notifications_once ON app.customer_notifications(order_id,title)
 WHERE title NOT IN ('Payment received','Receipt cancelled','Refund sent','Goods returned');
