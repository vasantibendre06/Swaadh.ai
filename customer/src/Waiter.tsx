import { useEffect, useRef, useState, type FormEvent } from 'react'
import { LANGUAGES, speak, stopSpeaking, useDictation, useLanguage } from './Voice'
import { api, ApiError, messageOf, money, useData } from '@swaadh/shared'

type Confirm = { cartVersion: number; totalPaise: number; lines: string[] }
type Entry = { role: 'GUEST' | 'WAITER'; text: string; actions: string[]; at: string; confirm?: Confirm | null }
type Chat = { available: boolean; unavailableMessage: string | null; messages: Entry[] }

const starters = ['What do you recommend?', 'Something vegetarian and not spicy', 'I’d like a butter chicken and two garlic naan']

/** Chat with the AI waiter. The menu, cart and Ask staff keep working when the model is off. */
export function Waiter({ base, onCartChanged, onPlaced }: { base: string; onCartChanged: () => void; onPlaced: () => void }) {
  const [placing, setPlacing] = useState(false)
  const chat = useData(() => api<Chat>('GET', `${base}/chat`))
  const [entries, setEntries] = useState<Entry[]>([])
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [down, setDown] = useState<string>()
  const [language, setLanguage] = useLanguage()
  const [aloud, setAloud] = useState(false)
  const spoken = useRef(false)
  const dictation = useDictation(language, (heard, final) => {
    setText(heard)
    if (final && heard) { spoken.current = true; void send(heard) }
  })
  const end = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (chat.data) {
      setEntries(chat.data.messages)
      setDown(chat.data.available ? undefined : chat.data.unavailableMessage ?? undefined)
    }
  }, [chat.data])
  useEffect(() => {
    end.current?.scrollIntoView({ block: 'end' })
  }, [entries, busy])

  async function send(message: string) {
    if (!message.trim() || busy) return
    const byVoice = spoken.current
    spoken.current = false
    stopSpeaking()
    setBusy(true)
    setError('')
    setText('')
    setEntries((list) => [...list, { role: 'GUEST', text: message, actions: [], at: new Date().toISOString() }])
    try {
      const answer = await api<{ reply: string; actions: string[]; confirm: Confirm | null }>('POST', `${base}/chat`, { message, language })
      setEntries((list) => [...list, { role: 'WAITER', text: answer.reply, actions: answer.actions, confirm: answer.confirm, at: new Date().toISOString() }])
      setDown(undefined)
      if (answer.actions.some((a) => a.startsWith('Sent your order'))) onPlaced()
      else if (answer.actions.length) onCartChanged()
      if (byVoice || aloud) speak(answer.reply, language)
    } catch (e) {
      setEntries((list) => list.slice(0, -1))
      setText(message)
      if (e instanceof ApiError && e.code === 'ai_unavailable') setDown(e.message)
      else setError(messageOf(e))
    } finally {
      setBusy(false)
    }
  }

  /** The same Place order as the cart: the server checks the cart and total are still what the guest saw. */
  async function place(confirm: Confirm) {
    setPlacing(true)
    setError('')
    try {
      await api('POST', `${base}/orders`, { cartVersion: confirm.cartVersion, totalPaise: confirm.totalPaise })
      setEntries((list) => list.map((e) => (e.confirm ? { ...e, confirm: null } : e)))
      onPlaced()
    } catch (e) {
      setError(e instanceof ApiError && e.code === 'cart_changed'
        ? 'The cart changed after the waiter read it back. Ask the waiter to read it back again, or check the cart.'
        : messageOf(e))
      onCartChanged()
    } finally {
      setPlacing(false)
    }
  }

  return (
    <div className="waiter">
      {down && (
        <div className="down" role="status">
          <strong>The AI waiter is resting</strong>
          <p>{down}</p>
          <button onClick={() => void chat.reload()}>Try again</button>
        </div>
      )}
      <div className="messages" aria-live="polite">
        {entries.length === 0 && !down && (
          <div className="hello">
            <p>Hi! I’m your waiter. Tell me what you feel like and I’ll help you choose, ask how you’d like it made, and send your order to the kitchen once you’ve said yes.</p>
            <p className="hint">Type, or tap <strong>Speak</strong> and talk in your own language.</p>
            <p className="hint">For allergies I’ll always bring a member of staff to confirm.</p>
            <div className="starters">
              {starters.map((s) => <button key={s} disabled={busy} onClick={() => send(s)}>{s}</button>)}
            </div>
          </div>
        )}
        {entries.map((entry, index) => (
          <div key={index} className={entry.role === 'GUEST' ? 'bubble mine' : 'bubble'}>
            <p>{entry.text}</p>
            {entry.actions.length > 0 && (
              <ul className="did">{entry.actions.map((action) => <li key={action}>{action}</li>)}</ul>
            )}
            {entry.confirm && index === entries.length - 1 && !busy && (
              <div className="confirm-card">
                <strong className="confirm-title">Your order</strong>
                <ul>{entry.confirm.lines.map((line) => <li key={line}>{line}</li>)}</ul>
                <span>Total with tax <strong className="money">{money(entry.confirm.totalPaise)}</strong></span>
                <button className="main" disabled={placing} onClick={() => void place(entry.confirm!)}>
                  {placing ? 'Sending…' : 'Place order'}
                </button>
                <span className="hint">Or just say yes. Want a change? Tell me.</span>
              </div>
            )}
          </div>
        ))}
        {busy && <div className="bubble typing" role="status">Thinking…</div>}
        <div ref={end} />
      </div>
      {(error || dictation.error) && <p className="error" role="alert">{error || dictation.error}</p>}
      <div className="dock">
      <div className="voice-bar">
        <label>
          <span className="visually-hidden">Language</span>
          <select value={language} onChange={(e) => setLanguage(e.target.value)} aria-label="Language the waiter replies in">
            {LANGUAGES.map((l) => <option key={l.code} value={l.code} lang={l.code}>{l.name}</option>)}
          </select>
        </label>
        <label className="aloud">
          <input type="checkbox" checked={aloud} onChange={(e) => { setAloud(e.target.checked); if (!e.target.checked) stopSpeaking() }} />
          Read replies aloud
        </label>
      </div>
      <form className="composer" onSubmit={(e: FormEvent) => { e.preventDefault(); void send(text) }}>
        <label className="visually-hidden" htmlFor="message">Message to the waiter</label>
        {dictation.listening && <p className="listening-note" role="status">Listening… take your time, pauses are fine. Tap Stop & send when you’re done.</p>}
        <input id="message" value={text} maxLength={500} placeholder={down ? 'Not available right now' : dictation.listening ? 'Listening…' : 'Type, or tap Speak'}
          disabled={!!down} onChange={(e) => { if (dictation.listening) dictation.cancel(); setText(e.target.value) }} enterKeyHint="send" autoComplete="off" />
        {text.trim() && !dictation.listening
          ? <button className="main send" disabled={busy || !!down}>Send</button>
          : (
            <button type="button" className={'main speak' + (dictation.listening ? ' listening' : '') + (dictation.supported ? '' : ' unavailable')}
              disabled={busy || !!down} aria-pressed={dictation.listening}
              aria-label={dictation.listening ? 'Stop listening and send' : 'Speak your message'}
              onClick={() => (dictation.listening ? dictation.stop() : dictation.start())}>
              <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true"><path fill="currentColor" d="M12 15a3 3 0 0 0 3-3V6a3 3 0 1 0-6 0v6a3 3 0 0 0 3 3Zm5-3a5 5 0 0 1-10 0H5a7 7 0 0 0 6 6.92V21h2v-2.08A7 7 0 0 0 19 12h-2Z"/></svg>
              {dictation.listening ? 'Stop & send' : 'Speak'}
            </button>
          )}
      </form>
      </div>
    </div>
  )
}
