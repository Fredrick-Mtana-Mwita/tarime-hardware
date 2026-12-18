# Returns of goods

For goods brought back after an order is **delivered or collected**. Before that, cancel the order instead
(see [order decisions](order-decisions.md)).

## Who and how

Owner and Sales open the staff order page and choose **Record a return…**. One item per return:

| Field | Rule |
|---|---|
| Item | A line on the order. |
| Quantity | Above zero, at most what was ordered minus what was already returned. |
| Condition | **Can be sold again**: goes back on hand at the order's branch. **Damaged**: recorded, not restocked. |
| Reason | 10 to 500 characters. **The customer sees it.** |

Inventory and Delivery staff get `403`. A retried save with the same request id changes nothing.

## Money

The returned value is quantity × the order's unit price, rounded to two decimals. It comes off the order's
amount due (`app.order_balances`). If the customer had paid, the balance shows **Refund due**, and Sales sends the
refund from **Payments** for the Owner to approve, as before. The delivery fee is not returned automatically; refund it
the same way if the shop agrees.

## API

`POST /api/staff/orders/{id}/returns` with `{"id": "<new uuid>", "variantId": "...", "quantity": 1, "condition": "RESELLABLE" | "DAMAGED", "reason": "..."}`.
Returns the order, which now carries `returns: [...]` (also on the customer's `GET /api/orders/{id}`).

## Records

- `app.order_returns`: append-only, one row per return, with branch, condition, value, reason, staff member and time.
- `app.audit_events`: `ORDER_RETURN_RECORDED`.
- The customer gets a "Goods returned" update; Owner and Sales get a staff update.

## Not built yet

- Returns at the closed Mwanza branch: restocking there is refused; record damaged returns only.
- Sales reports still count the order's full total on its delivery day; returned value is not subtracted there yet.
- No time limit for returns; the shop's returns policy (`frontend/src/shared/policies.ts`) is still a draft.
