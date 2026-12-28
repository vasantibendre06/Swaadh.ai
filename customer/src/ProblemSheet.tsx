import { useState } from 'react'
import { messageOf, money, Sheet } from '@swaadh/shared'
import { Stepper } from './Stepper'
import type { Dish, OrderLine, ReturnKind } from './types'

const kinds: { kind: ReturnKind; label: string; hint: string }[] = [
  { kind: 'REMAKE', label: 'Make it again', hint: 'The kitchen cooks it again, at no extra cost.' },
  { kind: 'EXCHANGE', label: 'Swap it for another dish', hint: 'You pay the other dish’s price instead.' },
  { kind: 'RETURN', label: 'Take it off my bill', hint: 'The kitchen takes it back.' },
]

/** A problem with a served dish. Staff decide, so nothing changes on the bill until they do. */
export function ProblemSheet({ item, dishes, onClose, onSend }: {
  item: OrderLine; dishes: Dish[]; onClose: () => void
  onSend: (body: { kind: ReturnKind; quantity: number; exchangeDishId: number | null; reason: string }) => Promise<void>
}) {
  const [kind, setKind] = useState<ReturnKind>('REMAKE')
  const [quantity, setQuantity] = useState(item.quantity)
  const [other, setOther] = useState<number>()
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const swaps = dishes.filter((dish) => dish.available && dish.id !== item.dishId)
  const ready = reason.trim() !== '' && (kind !== 'EXCHANGE' || other !== undefined)

  async function send() {
    setBusy(true)
    setError('')
    try {
      await onSend({ kind, quantity, exchangeDishId: kind === 'EXCHANGE' ? other ?? null : null, reason })
    } catch (e) {
      setError(messageOf(e))
      setBusy(false)
    }
  }

  return (
    <Sheet title={`Problem with ${item.name}`} onClose={onClose}>
      <p className="hint">We’re sorry. A member of staff will look at this and reply here.</p>
      <fieldset className="choices">
        <legend>What would you like?</legend>
        {kinds.map((choice) => (
          <label key={choice.kind} className="choice">
            <input type="radio" name="kind" checked={kind === choice.kind} onChange={() => setKind(choice.kind)} />
            <span><strong>{choice.label}</strong><br /><span className="hint">{choice.hint}</span></span>
          </label>
        ))}
      </fieldset>
      {kind === 'EXCHANGE' && (
        <label className="note">
          Instead, I’d like
          <select value={other ?? ''} onChange={(e) => setOther(e.target.value ? Number(e.target.value) : undefined)}>
            <option value="">Choose a dish</option>
            {swaps.map((dish) => <option key={dish.id} value={dish.id}>{dish.name}, {money(dish.pricePaise)}</option>)}
          </select>
        </label>
      )}
      {item.quantity > 1 && (
        <div className="fewer">
          <Stepper value={quantity} min={1} max={item.quantity} onChange={setQuantity} label={`How many ${item.name}`} />
          <span className="hint">How many of the {item.quantity}</span>
        </div>
      )}
      <label className="note">
        What was wrong?
        <textarea rows={3} maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="For example: it was cold" />
      </label>
      {error && <p className="error" role="alert">{error}</p>}
      <button className="main wide" disabled={busy || !ready} onClick={send}>Send to staff</button>
    </Sheet>
  )
}
