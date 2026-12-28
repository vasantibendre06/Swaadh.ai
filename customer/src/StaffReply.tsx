import { useEffect, useRef, useState } from 'react'
import { useChime } from '@swaadh/shared'
import type { Complaint, HelpKind, HelpRequest } from './types'

type Notice = { key: string; title: string; message: string }

const onItsWay: Record<HelpKind, string> = {
  WATER: 'Water is on its way',
  REFILL: 'Your refill is on its way',
  CALL_STAFF: 'Someone is coming to your table',
  BILL: 'Your bill is on its way',
}
const done: Record<HelpKind, string> = {
  WATER: 'Water: done',
  REFILL: 'Refill: done',
  CALL_STAFF: 'Staff: done',
  BILL: 'Your bill: done',
}

/**
 * Tells the guest, with a pop-up, a sound and a buzz, when staff answer something they asked for: "On my way",
 * a message such as "Coming in 1 minute", or a reply to a complaint. Each answer is announced once; what was
 * already answered when the page opened is not announced again.
 */
export function useStaffReplies(requests: HelpRequest[], complaints: Complaint[]) {
  const [notice, setNotice] = useState<Notice>()
  const seen = useRef<Map<string, string>>(null)
  const chime = useChime()

  useEffect(() => {
    const now = new Map<string, string>()
    for (const r of requests) now.set(`request ${r.id}`, `${r.status}|${r.reply}`)
    for (const c of complaints) now.set(`complaint ${c.id}`, `${c.status}|${c.reply}`)
    const before = seen.current
    seen.current = now
    if (!before) return

    let next: Notice | undefined
    for (const r of requests) {
      const key = `request ${r.id}`
      const was = before.get(key)
      if (was === now.get(key)) continue
      const [status, reply] = [(was ?? 'OPEN|').split('|')[0], (was ?? '|').split('|').slice(1).join('|')]
      if (r.status === 'ON_THE_WAY' && (status !== 'ON_THE_WAY' || r.reply !== reply)) {
        next = { key, title: onItsWay[r.kind], message: r.reply }
      } else if (r.status === 'DONE' && r.reply && r.reply !== reply) {
        next = { key, title: done[r.kind], message: r.reply }
      }
    }
    for (const c of complaints) {
      const key = `complaint ${c.id}`
      const was = before.get(key)
      const reply = was ? was.split('|').slice(1).join('|') : ''
      if (c.reply && c.reply !== reply) next = { key, title: 'Staff replied to your complaint', message: c.reply }
    }
    if (!next) return
    setNotice(next)
    chime.ring()
    navigator.vibrate?.([120, 80, 120])
  }, [requests, complaints, chime.ring])

  // While the phone shows another app or tab, the page title says there is news.
  useEffect(() => {
    if (!notice || !document.hidden) return
    const title = document.title
    document.title = `🔔 ${notice.title}`
    const back = () => { if (!document.hidden) document.title = title }
    document.addEventListener('visibilitychange', back)
    return () => { document.removeEventListener('visibilitychange', back); document.title = title }
  }, [notice])

  // It stays long enough to read, then goes; the answer is also kept under Ask staff.
  useEffect(() => {
    if (!notice) return
    const timer = setTimeout(() => setNotice(undefined), 15000)
    return () => clearTimeout(timer)
  }, [notice])

  return { notice, dismiss: () => setNotice(undefined) }
}

/**
 * A dialog of its own, opened above anything else open (such as the Ask staff panel, itself a dialog), so the
 * guest always sees it and can tap OK.
 */
export function StaffReplyPopup({ notice, dismiss }: { notice?: Notice; dismiss: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const element = dialog.current
    if (!element) return
    if (notice && !element.open) element.showModal()
    if (!notice && element.open) element.close()
  }, [notice])
  return (
    <dialog ref={dialog} className="staff-reply" aria-labelledby="staff-reply-title" onCancel={dismiss} onClose={dismiss}>
      {notice && (
        <>
          <span className="bell" aria-hidden="true">🔔</span>
          <div>
            <p id="staff-reply-title" className="title">{notice.title}</p>
            {notice.message && <p className="message">“{notice.message}”</p>}
          </div>
          <button className="main" autoFocus onClick={dismiss}>OK</button>
        </>
      )}
    </dialog>
  )
}
