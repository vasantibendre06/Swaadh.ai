import { useState } from 'react'
import { messageOf, personalText, preferenceLabel, Sheet } from '@swaadh/shared'
import { Personalise } from './Personalise'
import { Stepper } from './Stepper'
import type { Dish, OrderLine } from './types'

/**
 * Before cooking starts the guest can change anything, or cancel, at once.
 * Once it is cooking they can only add to it (an option or a request), and the kitchen decides.
 */
export function ChangeSheet({ item, offered, instant, onClose, onSend }: {
  item: OrderLine; offered: Dish['preferences']; instant: boolean; onClose: () => void
  onSend: (action: 'change' | 'cancel', body?: unknown) => Promise<void>
}) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function send(action: 'change' | 'cancel', body?: unknown) {
    setBusy(true)
    setError('')
    try {
      await onSend(action, body)
    } catch (e) {
      setError(messageOf(e))
      setBusy(false)
    }
  }

  return (
    <Sheet title={item.name} onClose={onClose}>
      {instant
        ? <BeforeCooking item={item} offered={offered} busy={busy} send={send} />
        : <WhileCooking item={item} offered={offered} busy={busy} send={send} />}
      {error && <p className="error" role="alert">{error}</p>}
    </Sheet>
  )
}

type Props = { item: OrderLine; offered: Dish['preferences']; busy: boolean; send: (action: 'change' | 'cancel', body?: unknown) => void }

function BeforeCooking({ item, offered, busy, send }: Props) {
  const [quantity, setQuantity] = useState(item.quantity)
  const [chosen, setChosen] = useState(item.preferences)
  const [note, setNote] = useState(item.note)
  const same = quantity === item.quantity && note.trim() === item.note && [...chosen].sort().join() === [...item.preferences].sort().join()
  return (
    <>
      <p className="hint">Cooking hasn’t started, so changes happen straight away.</p>
      {item.quantity > 1 && (
        <div className="fewer">
          <Stepper value={quantity} min={1} max={item.quantity} onChange={setQuantity} label={item.name} />
          <span className="hint">Want more? Add it from the menu.</span>
        </div>
      )}
      <Personalise offered={offered} chosen={chosen} onChosen={setChosen} note={note} onNote={setNote} />
      <button className="main wide" disabled={busy || same} onClick={() => send('change', { quantity, preferences: chosen, note })}>
        Save changes
      </button>
      <button className="danger wide" disabled={busy} onClick={() => send('cancel')}>Cancel this dish</button>
    </>
  )
}

function WhileCooking({ item, offered, busy, send }: Props) {
  const more = offered.filter((p) => !item.preferences.includes(p))
  const [added, setAdded] = useState<typeof offered>([])
  const [extra, setExtra] = useState('')
  const already = personalText(item.preferences, item.note)
  const nothing = added.length === 0 && !extra.trim()
  const note = [item.note, extra.trim()].filter(Boolean).join(', ')
  return (
    <>
      <p className="cooking-notice">
        <strong>This is already being cooked.</strong> It can’t be cancelled or made fewer now, but you can add a request.
        The kitchen will tell you if they can do it.
      </p>
      {already && <p className="hint">Already asked for: {already}</p>}
      {more.length > 0 && (
        <fieldset className="choices">
          <legend>Add an option</legend>
          {more.map((preference) => (
            <label key={preference}>
              <input type="checkbox" checked={added.includes(preference)}
                onChange={(e) => setAdded(e.target.checked ? [...added, preference] : added.filter((p) => p !== preference))} />
              {preferenceLabel[preference]}
            </label>
          ))}
        </fieldset>
      )}
      <label className="note">
        Add a request
        <textarea rows={2} maxLength={Math.max(0, 198 - item.note.length)} value={extra} placeholder="For example: extra chutney, on the side"
          onChange={(e) => setExtra(e.target.value)} />
      </label>
      <p className="hint">Want more of it? Add it again from the menu.</p>
      <button className="main wide" disabled={busy || nothing}
        onClick={() => send('change', { quantity: item.quantity, preferences: [...item.preferences, ...added], note })}>
        Ask the kitchen
      </button>
    </>
  )
}
