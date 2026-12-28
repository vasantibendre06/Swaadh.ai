import { useState } from 'react'
import { ago, api, money, useServerNow } from '@swaadh/shared'
import { useAction } from './useAction'
import type { Complaint, HelpRequest, ReturnRequest } from './types'

const kindText = { WATER: 'Water', REFILL: 'Refill a drink', CALL_STAFF: 'Wants a person', BILL: 'Wants the bill' }

export function Requests({ requests, returns, complaints, reload }: {
  requests: HelpRequest[]; returns: ReturnRequest[]; complaints: Complaint[]; reload: () => void
}) {
  const now = useServerNow(undefined)
  if (!requests.length && !returns.length && !complaints.length) {
    return <p className="none">No requests right now. They appear here, with a sound, when a guest asks for something.</p>
  }
  return (
    <>
      {returns.length > 0 && <h2 className="section">Problems with served dishes</h2>}
      {returns.length > 0 && <ul className="cards">{returns.map((r) => <ReturnCard key={r.id} request={r} now={now} reload={reload} />)}</ul>}
      {complaints.length > 0 && <h2 className="section">Complaints</h2>}
      {complaints.length > 0 && <ul className="cards">{complaints.map((c) => <ComplaintCard key={c.id} complaint={c} now={now} reload={reload} />)}</ul>}
      {requests.length > 0 && (returns.length > 0 || complaints.length > 0) && <h2 className="section">Requests</h2>}
      <ul className="cards">{requests.map((r) => <RequestCard key={r.id} request={r} now={now} reload={reload} />)}</ul>
    </>
  )
}

const returnText = { RETURN: 'Take it off the bill', REMAKE: 'Make it again, free', EXCHANGE: 'Swap it' }

function ReturnCard({ request, now, reload }: { request: ReturnRequest; now: number; reload: () => void }) {
  const [reply, setReply] = useState('')
  const action = useAction(reload)
  const decide = (approve: boolean) => action.run(() => api('POST', `/api/staff/returns/${request.id}`, { approve, reply }))
  const value = request.unitPricePaise * request.quantity
  return (
    <li className="card waiting">
      <h2>Table {request.table}: {request.quantity} × {request.dish}</h2>
      <p className="hint">Guest {request.guest}, {ago(request.createdAt, now)}. Served already.</p>
      <p className="why">“{request.reason}”</p>
      <p><strong>{returnText[request.kind]}</strong>
        {request.kind === 'RETURN' && `: ${money(value)} plus tax comes off the bill.`}
        {request.kind === 'REMAKE' && ': the kitchen cooks it again and the bill stays the same.'}
        {request.kind === 'EXCHANGE' && request.exchangeFor && `: for ${request.quantity} × ${request.exchangeFor} at ${money(request.exchangePricePaise! * request.quantity)}, instead of ${money(value)}.`}
      </p>
      <label className="reply">Message to the guest (optional)
        <input maxLength={200} value={reply} onChange={(e) => setReply(e.target.value)} placeholder="Sorry about that" />
      </label>
      {action.error && <p className="error" role="alert">{action.error}</p>}
      <div className="actions">
        <button disabled={action.busy} onClick={() => decide(false)}>Decline</button>
        <button className="main" disabled={action.busy} onClick={() => decide(true)}>Approve</button>
      </div>
    </li>
  )
}

function ComplaintCard({ complaint, now, reload }: { complaint: Complaint; now: number; reload: () => void }) {
  const [reply, setReply] = useState('')
  const action = useAction(reload)
  const send = (resolve: boolean) => action.run(async () => {
    await api('POST', `/api/staff/complaints/${complaint.id}`, { reply, resolve })
    setReply('')
  })
  return (
    <li className="card waiting">
      <h2>Table {complaint.table}: complaint</h2>
      <p className="hint">Guest {complaint.guest}, {ago(complaint.createdAt, now)}.</p>
      <p className="why">“{complaint.text}”</p>
      {complaint.reply && <p>You said: “{complaint.reply}”</p>}
      <label className="reply">Reply to the guest
        <input maxLength={300} value={reply} onChange={(e) => setReply(e.target.value)} placeholder="So sorry, I’m coming over" />
      </label>
      {action.error && <p className="error" role="alert">{action.error}</p>}
      <div className="actions">
        <button disabled={action.busy || !reply.trim()} onClick={() => send(false)}>Send reply</button>
        <button className="main" disabled={action.busy} onClick={() => send(true)}>Resolved</button>
      </div>
    </li>
  )
}

const quickReplies: Record<HelpRequest['kind'], string[]> = {
  WATER: ['On my way', 'Coming in 1 minute', 'Bringing it now'],
  REFILL: ['On my way', 'Coming in 1 minute', 'Bringing it now'],
  CALL_STAFF: ['On my way', 'Coming in 1 minute', 'Be there in 2 minutes'],
  BILL: ['Bringing your bill now', 'Coming in 1 minute', 'On my way'],
}

function RequestCard({ request, now, reload }: { request: HelpRequest; now: number; reload: () => void }) {
  const [reply, setReply] = useState('')
  const action = useAction(reload)
  const send = (status: 'ON_THE_WAY' | 'DONE', message = reply) =>
    action.run(async () => { await api('POST', `/api/staff/requests/${request.id}`, { status, reply: message }); setReply('') })
  return (
    <li className={request.status === 'OPEN' ? 'card waiting' : 'card'}>
      <h2>Table {request.table}: {kindText[request.kind]}</h2>
      <p className="hint">Guest {request.guest}, {ago(request.createdAt, now)}. {request.status === 'ON_THE_WAY' ? 'Someone is on the way.' : 'Nobody has answered yet.'}</p>
      {request.note && <p className="why">{request.note}</p>}
      {request.reply && <p>You said: “{request.reply}”</p>}
      <p className="hint">Tap to tell the guest. It pops up on their phone.</p>
      <div className="quick-replies" role="group" aria-label="Quick replies to the guest">
        {quickReplies[request.kind].map((text) => (
          <button key={text} disabled={action.busy} onClick={() => send('ON_THE_WAY', text)}>{text}</button>
        ))}
      </div>
      <label className="reply">Or write your own
        <input maxLength={200} value={reply} onChange={(e) => setReply(e.target.value)} placeholder="Coming in a minute" />
      </label>
      {action.error && <p className="error" role="alert">{action.error}</p>}
      <div className="actions">
        {reply.trim() && <button disabled={action.busy} onClick={() => send('ON_THE_WAY')}>Send</button>}
        <button className="main" disabled={action.busy} onClick={() => send('DONE')}>Done</button>
      </div>
    </li>
  )
}
