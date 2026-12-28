import { useState } from 'react'
import { messageOf, Sheet } from '@swaadh/shared'
import type { Complaint, HelpKind, HelpRequest } from './types'

const kinds: { kind: HelpKind; label: string }[] = [
  { kind: 'WATER', label: 'Water' },
  { kind: 'REFILL', label: 'Refill my drink' },
  { kind: 'CALL_STAFF', label: 'Call a person' },
  { kind: 'BILL', label: 'Bring the bill' },
]

const statusText = { OPEN: 'Asked', ON_THE_WAY: 'On the way', DONE: 'Done' }

export function HelpSheet({ requests, complaints, onClose, onAsk, onComplain }: {
  requests: HelpRequest[]; complaints: Complaint[]; onClose: () => void; onAsk: (kind: HelpKind) => Promise<void>
  onComplain: (text: string) => Promise<void>
}) {
  const [busy, setBusy] = useState<HelpKind>()
  const [error, setError] = useState('')
  const [text, setText] = useState('')
  const [sending, setSending] = useState(false)
  const [complaintError, setComplaintError] = useState('')

  async function complain() {
    setSending(true)
    setComplaintError('')
    try {
      await onComplain(text)
      setText('')
    } catch (e) {
      setComplaintError(messageOf(e))
    } finally {
      setSending(false)
    }
  }
  const latest = (kind: HelpKind) => requests.filter((request) => request.kind === kind).at(-1)

  async function ask(kind: HelpKind) {
    setBusy(kind)
    setError('')
    try {
      await onAsk(kind)
    } catch (e) {
      setError(messageOf(e))
    } finally {
      setBusy(undefined)
    }
  }

  return (
    <Sheet title="Ask staff" onClose={onClose}>
      <p className="hint">One tap lets a member of staff know.</p>
      <div className="help">
        {kinds.map(({ kind, label }) => {
          const request = latest(kind)
          const waiting = request && request.status !== 'DONE'
          return (
            <button key={kind} className={waiting ? 'asked' : ''} disabled={busy !== undefined || waiting} onClick={() => ask(kind)}>
              <strong>{label}</strong>
              {request && <span>{statusText[request.status]}{request.reply && `: ${request.reply}`}</span>}
            </button>
          )
        })}
      </div>
      {error && <p className="error" role="alert">{error}</p>}
      <h3 className="sub">Something not right?</h3>
      {complaints.map((complaint) => (
        <div key={complaint.id} className="complaint">
          <p>“{complaint.text}”</p>
          <p className="hint">{complaint.reply ? `Staff: ${complaint.reply}` : 'Staff have it and will reply here.'}{complaint.status === 'RESOLVED' && ' (resolved)'}</p>
        </div>
      ))}
      <label className="note">
        Tell the manager
        <textarea rows={3} maxLength={500} value={text} onChange={(e) => setText(e.target.value)} />
      </label>
      {complaintError && <p className="error" role="alert">{complaintError}</p>}
      <button className="wide" disabled={sending || !text.trim()} onClick={complain}>Send complaint</button>
      <p className="hint">For a problem with a dish, open Orders and tap “Problem with this dish?”.</p>
    </Sheet>
  )
}
