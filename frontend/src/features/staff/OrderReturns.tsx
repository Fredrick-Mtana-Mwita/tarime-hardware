import { useState } from 'react'
import type { FormEvent } from 'react'
import type { Order } from '../orders/api'
import { staffWrite, staffError } from './api'

const money = (value: number, currency: string) => `${currency} ${value.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`

/** Goods brought back after delivery or collection. The server applies the same status and quantity rules. */
export function OrderReturns({ order, onRecorded }: { order: Order; onRecorded: () => void }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [open, setOpen] = useState(false)
  // One id per open form, so a retried save after a lost response is not recorded twice.
  const [requestId, setRequestId] = useState(() => crypto.randomUUID())
  const returns = order.returns ?? []
  const canReturn = ['DELIVERED', 'COLLECTED'].includes(order.summary.status)
  if (!canReturn && !returns.length) return null
  const returnedOf = (variantId: string) => returns.filter(r => r.variantId === variantId).reduce((sum, r) => sum + r.quantity, 0)
  const lines = order.items.map(item => ({ ...item, left: item.quantity - returnedOf(item.variantId) })).filter(item => item.left > 0)
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (busy) return
    const data = new FormData(event.currentTarget)
    setBusy(true); setError('')
    try {
      await staffWrite(`/api/staff/orders/${order.summary.id}/returns`, { id: requestId, variantId: data.get('variantId'), quantity: Number(data.get('quantity')), condition: data.get('condition'), reason: data.get('reason') })
      setOpen(false); setRequestId(crypto.randomUUID()); onRecorded()
    } catch (problem) { setError(staffError(problem)) } finally { setBusy(false) }
  }
  return <div className="staff-decision staff-returns">
    {!!returns.length && <><h2>Returned goods</h2><ul className="checkout-lines">{returns.map(r => <li key={r.id}><span>{r.productName} · {r.variantLabel}<small>{r.quantity} {r.unit} · {r.condition === 'DAMAGED' ? 'Damaged, not restocked' : 'Back in stock'} · {new Date(r.returnedAt).toLocaleDateString()}</small><small>{r.reason}</small></span><strong>−{money(r.value, order.summary.currency)}</strong></li>)}</ul></>}
    {canReturn && lines.length > 0 && (!open
      ? <button className="button secondary staff-decision-open" onClick={() => setOpen(true)}>Record a return…</button>
      : <form className="staff-confirm" onSubmit={event => void submit(event)} aria-label="Record a return">
        <h2>Record a return</h2>
        <p className="commerce-muted">The value comes off what the order owes. If the customer already paid, use Payments to send the refund for the Owner to approve.</p>
        <label htmlFor="return-item">Item</label>
        <select id="return-item" name="variantId" required>{lines.map(item => <option key={item.variantId} value={item.variantId}>{item.productName} · {item.variantLabel} (up to {item.left} {item.unit})</option>)}</select>
        <label htmlFor="return-quantity">Quantity returned</label>
        <input id="return-quantity" name="quantity" type="number" min="0.001" step="0.001" required />
        <fieldset><legend>Condition</legend>
          <label><input type="radio" name="condition" value="RESELLABLE" required /> Can be sold again (goes back in stock)</label>
          <label><input type="radio" name="condition" value="DAMAGED" /> Damaged (not restocked)</label>
        </fieldset>
        <label htmlFor="return-reason">Reason for the customer</label>
        <textarea id="return-reason" name="reason" rows={3} required minLength={10} maxLength={500} placeholder="For example: Customer brought back two unopened bags on 18 December." />
        {error && <p className="form-error" role="alert">{error}</p>}
        <button className="button primary" disabled={busy}>{busy ? 'Saving…' : 'Record return'}</button>
        <button type="button" className="text-link" onClick={() => setOpen(false)}>Close</button>
      </form>)}
  </div>
}
