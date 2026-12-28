import { useState } from 'react'
import { api, clock, messageOf, minutesAndSeconds, personalText } from '@swaadh/shared'
import type { Line, Ticket } from './types'

export function TicketCard({ ticket, now, reload }: { ticket: Ticket; now: number; reload: () => Promise<void> }) {
  const [minutes, setMinutes] = useState(ticket.suggestedMinutes)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const left = ticket.dueAt ? Date.parse(ticket.dueAt) - now : 0
  const late = ticket.status === 'COOKING' && left <= 0

  async function send(path: string, body?: unknown) {
    setBusy(true)
    setError('')
    try {
      await api('POST', `/api/kitchen/${path}`, body)
    } catch (e) {
      setError(messageOf(e))
    } finally {
      await reload()
      setBusy(false)
    }
  }
  const order = (action: string, body?: unknown) => send(`orders/${ticket.id}/${action}`, body)

  return (
    <article className={late ? 'ticket late' : 'ticket'}>
      <header>
        <h3>Table {ticket.table}{ticket.reason && <span className="redo">{ticket.reason === 'REMAKE' ? 'Remake' : 'Exchange'}</span>}</h3>
        {ticket.status === 'NEW' && <span className="timer">{waited(now - Date.parse(ticket.placedAt))}</span>}
        {ticket.status === 'COOKING' && (
          <span className="timer" role="timer">{late ? `Late ${minutesAndSeconds(-left)}` : minutesAndSeconds(left)}</span>
        )}
        {ticket.status === 'READY' && <span className="timer">Ready {clock(ticket.readyAt!)}</span>}
      </header>
      <ul>
        {ticket.items.map((item) => (
          <li key={item.id} className={item.cancelled ? 'cancelled' : ''}>
            <strong>{item.quantity} × {item.name}</strong>
            {item.cancelled ? <em>Cancelled, don’t make it</em> : personalText(item.preferences, item.note) && <em>{personalText(item.preferences, item.note)}</em>}
            {item.request && (
              <div className="request">
                <p>{describe(item)}</p>
                <button className="yes" disabled={busy} onClick={() => send(`requests/${item.request!.id}`, { accept: true })}>Accept</button>
                <button disabled={busy} onClick={() => send(`requests/${item.request!.id}`, { accept: false })}>Decline</button>
              </div>
            )}
          </li>
        ))}
      </ul>
      {error && <p className="error" role="alert">{error}</p>}
      <footer>
        {ticket.status === 'NEW' && (
          <>
            <div className="minutes" role="group" aria-label="Cooking time">
              <button aria-label="5 minutes less" disabled={minutes <= 1} onClick={() => setMinutes(Math.max(1, minutes - 5))}>−5</button>
              <output>{minutes} min</output>
              <button aria-label="5 minutes more" disabled={minutes >= 180} onClick={() => setMinutes(Math.min(180, minutes + 5))}>+5</button>
            </div>
            <button className="go" disabled={busy} onClick={() => order('start', { minutes })}>Start cooking</button>
          </>
        )}
        {ticket.status === 'COOKING' && (
          <>
            <div className="minutes" role="group" aria-label="Change the time">
              <button aria-label="Remove 5 minutes" disabled={busy || late} onClick={() => order('time', { minutes: -5 })}>−5</button>
              <button aria-label="Add 5 minutes" disabled={busy} onClick={() => order('time', { minutes: 5 })}>+5 min</button>
            </div>
            <button className="go" disabled={busy} onClick={() => order('ready')}>Ready</button>
          </>
        )}
        {ticket.status === 'READY' && <button disabled={busy} onClick={() => order('back-to-cooking')}>Back to cooking</button>}
      </footer>
    </article>
  )
}

const waited = (milliseconds: number) => {
  const minutes = Math.floor(Math.max(0, milliseconds) / 60000)
  return minutes === 0 ? 'Just now' : `Waiting ${minutes} min`
}

function describe({ request, quantity, preferences, note }: Line) {
  if (request!.kind === 'CANCEL') return 'Guest wants to cancel this'
  if (request!.quantity === quantity && preferences.every((p) => request!.preferences.includes(p)) && request!.note.startsWith(note)) {
    const extra = request!.note.slice(note.length).replace(/^[,\s]+/, '')
    return `Guest asks to add: ${personalText(request!.preferences.filter((p) => !preferences.includes(p)), extra)}`
  }
  const now = personalText(request!.preferences, request!.note)
  const parts = [
    request!.quantity !== quantity && `only ${request!.quantity}`,
    now !== personalText(preferences, note) && (now || 'no special requests'),
  ].filter(Boolean)
  return `Guest wants: ${parts.join(', ')}`
}
