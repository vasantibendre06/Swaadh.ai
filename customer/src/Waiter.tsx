import { useEffect, useRef, useState, type FormEvent } from 'react'
import { LANGUAGES, speak, stopSpeaking, useDictation, useLanguage } from './Voice'
import { api, ApiError, messageOf, useData } from '@swaadh/shared'

type Entry = { role: 'GUEST' | 'WAITER'; text: string; actions: string[]; at: string }
type Chat = { available: boolean; unavailableMessage: string | null; messages: Entry[] }

const starters = ['What do you recommend?', 'Something vegetarian and not spicy', 'Two garlic naan and a butter chicken, less oily']

/** Chat with the AI waiter. The menu, cart and Ask staff keep working when the model is off. */
export function Waiter({ base, onCartChanged }: { base: string; onCartChanged: () => void }) {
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
      const answer = await api<{ reply: string; actions: string[] }>('POST', `${base}/chat`, { message, language })
      setEntries((list) => [...list, { role: 'WAITER', text: answer.reply, actions: answer.actions, at: new Date().toISOString() }])
      setDown(undefined)
      if (answer.actions.length) onCartChanged()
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
            <p>Hi! I can tell you about any dish, suggest something, and add it to your cart. You still tap Place order yourself.</p>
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
        <input id="message" value={text} maxLength={500} placeholder={down ? 'Not available right now' : dictation.listening ? 'Listening…' : 'Ask about a dish, or order'}
          disabled={!!down} onChange={(e) => setText(e.target.value)} enterKeyHint="send" autoComplete="off" />
        <button type="button" className={(dictation.listening ? 'mic listening' : 'mic') + (dictation.supported ? '' : ' unavailable')}
          disabled={busy || !!down}
          aria-pressed={dictation.listening} aria-label={dictation.listening ? 'Stop listening' : 'Speak your message'}
          title={dictation.listening ? 'Stop listening' : 'Speak your message'}
          onClick={() => (dictation.listening ? dictation.stop() : dictation.start())}>
          <svg viewBox="0 0 24 24" width="24" height="24" aria-hidden="true"><path fill="currentColor" d="M12 15a3 3 0 0 0 3-3V6a3 3 0 1 0-6 0v6a3 3 0 0 0 3 3Zm5-3a5 5 0 0 1-10 0H5a7 7 0 0 0 6 6.92V21h2v-2.08A7 7 0 0 0 19 12h-2Z"/></svg>
        </button>
        <button className="main" disabled={busy || !!down || !text.trim()}>Send</button>
      </form>
      </div>
    </div>
  )
}
