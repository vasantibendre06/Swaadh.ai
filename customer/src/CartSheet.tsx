import { useState } from 'react'
import { messageOf, money, personalText, Sheet, type Preference } from '@swaadh/shared'
import { Stepper } from './Stepper'
import type { Bill, Cart, CartLine } from './types'

export function Personal({ preferences, note }: { preferences: Preference[]; note: string }) {
  const text = personalText(preferences, note)
  return text ? <span className="personal">{text}</span> : null
}

export function Totals({ bill }: { bill: Bill }) {
  return (
    <dl className="totals">
      <div><dt>Items</dt><dd className="money">{money(bill.subtotalPaise)}</dd></div>
      <div><dt>Tax</dt><dd className="money">{money(bill.taxPaise)}</dd></div>
      <div className="grand"><dt>Total</dt><dd className="money">{money(bill.totalPaise)}</dd></div>
    </dl>
  )
}

export function CartSheet({ cart, me, onClose, onQuantity, onPlace }: {
  cart: Cart; me: number; onClose: () => void
  onQuantity: (line: CartLine, quantity: number) => Promise<void>; onPlace: () => Promise<void>
}) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const soldOut = cart.lines.some((line) => !line.available)

  async function run(work: () => Promise<void>) {
    setBusy(true)
    setError('')
    try {
      await work()
    } catch (e) {
      setError(messageOf(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Sheet title="Your table’s cart" onClose={onClose}>
      <p className="hint">Everyone at the table can add to this cart.</p>
      {cart.lines.length === 0 && <p className="empty">The cart is empty. If someone placed the order, you’ll find it under Orders and bill.</p>}
      <ul className="lines">
        {cart.lines.map((line) => (
          <li key={line.id}>
            <div>
              <strong>{line.name}</strong>
              <Personal preferences={line.preferences} note={line.note} />
              <span className="by">Added by {line.addedBy === me ? 'you' : `guest ${line.addedBy}`}</span>
              {!line.available && <span className="error">Sold out. Please remove it.</span>}
            </div>
            <span className="money">{money(line.unitPricePaise * line.quantity)}</span>
            <Stepper value={line.quantity} min={0} disabled={busy} label={line.name} onChange={(quantity) => run(() => onQuantity(line, quantity))} />
          </li>
        ))}
      </ul>
      {error && <p className="error" role="alert">{error}</p>}
      {cart.lines.length > 0 && (
        <>
          <Totals bill={cart.bill} />
          <button className="main wide" disabled={busy || soldOut} onClick={() => run(onPlace)}>Place order</button>
        </>
      )}
    </Sheet>
  )
}
