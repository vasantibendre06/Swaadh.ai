import { useEffect, useState, type FormEvent } from 'react'
import { api, useData } from '@swaadh/shared'
import { KINDS } from './SignUp'
import { useAction } from './useAction'

type Settings = {
  code: string; name: string; kind: string; area: string; city: string; taxPercent: number; tables: number
  ownerName: string | null; ownerEmail: string | null
}

/** The owner's settings: the restaurant's details, how devices sign in, and tables. */
export function Settings({ reload }: { reload: () => void }) {
  const settings = useData(() => api<Settings>('GET', '/api/staff/owner/restaurant'))
  const s = settings.data
  if (!s) return settings.error ? <p className="error" role="alert">{settings.error.message}</p> : null
  const refresh = () => { void settings.reload(); reload() }
  return (
    <div className="settings">
      <Profile settings={s} reload={refresh} />
      <Devices settings={s} />
      <Tables settings={s} reload={refresh} />
      <section className="panel">
        <h2>Your account</h2>
        <p>{s.ownerName}<br /><span className="hint">{s.ownerEmail}</span></p>
      </section>
    </div>
  )
}

function Profile({ settings, reload }: { settings: Settings; reload: () => void }) {
  const [form, setForm] = useState({ name: settings.name, kind: settings.kind, area: settings.area, city: settings.city, taxPercent: String(settings.taxPercent) })
  const [saved, setSaved] = useState(false)
  const action = useAction(reload)
  const set = (changes: Partial<typeof form>) => { setForm({ ...form, ...changes }); setSaved(false) }
  useEffect(() => setSaved(false), [settings])

  async function save(e: FormEvent) {
    e.preventDefault()
    if (await action.run(() => api('PUT', '/api/staff/owner/restaurant', { ...form, taxPercent: Number(form.taxPercent) }))) setSaved(true)
  }

  return (
    <section className="panel">
      <h2>Your restaurant</h2>
      <form className="settings-form" onSubmit={save}>
        <label>Name<input value={form.name} onChange={(e) => set({ name: e.target.value })} required maxLength={80} /></label>
        <label>Kind of place
          <select value={form.kind} onChange={(e) => set({ kind: e.target.value })}>
            {KINDS.map((k) => <option key={k.value} value={k.value}>{k.label}</option>)}
          </select>
        </label>
        <label>Area<input value={form.area} onChange={(e) => set({ area: e.target.value })} required maxLength={80} /></label>
        <label>City<input value={form.city} onChange={(e) => set({ city: e.target.value })} required maxLength={60} /></label>
        <label>Tax (GST) %<input type="number" inputMode="decimal" min={0} max={28} step={0.01} value={form.taxPercent} onChange={(e) => set({ taxPercent: e.target.value })} required /></label>
        <p className="hint">A new tax rate applies to new orders. Bills already ordered keep theirs.</p>
        {action.error && <p className="error" role="alert">{action.error}</p>}
        <div className="row-actions">
          <button className="main" disabled={action.busy}>Save</button>
          {saved && <span className="done" role="status">Saved</span>}
        </div>
      </form>
    </section>
  )
}

function Devices({ settings }: { settings: Settings }) {
  const [pins, setPins] = useState({ staffPin: '', kitchenPin: '' })
  const [saved, setSaved] = useState('')
  const action = useAction(() => {})
  const staffLink = `${location.origin}/staff?r=${encodeURIComponent(settings.code)}`
  const kitchenLink = `${location.origin}/kitchen?r=${encodeURIComponent(settings.code)}`

  async function save(e: FormEvent) {
    e.preventDefault()
    const changed = [pins.staffPin && 'staff', pins.kitchenPin && 'kitchen'].filter(Boolean).join(' and ')
    if (await action.run(() => api('PUT', '/api/staff/owner/pins', pins))) {
      setPins({ staffPin: '', kitchenPin: '' })
      setSaved(`New ${changed} PIN saved. Devices that used the old one must sign in again.`)
    }
  }

  return (
    <section className="panel">
      <h2>Signing in on staff and kitchen devices</h2>
      <p>Restaurant code: <strong className="code">{settings.code}</strong></p>
      <p className="hint">Waiters open <a href={staffLink}>{staffLink}</a> and the kitchen opens <a href={kitchenLink}>{kitchenLink}</a>. The code is filled in for them; they type their PIN.</p>
      <form className="settings-form" onSubmit={save}>
        <div className="pair">
          <label>New staff PIN<input inputMode="numeric" pattern="\d{4,8}" maxLength={8} autoComplete="off" value={pins.staffPin}
            onChange={(e) => { setPins({ ...pins, staffPin: e.target.value.replace(/\D/g, '') }); setSaved('') }} /></label>
          <label>New kitchen PIN<input inputMode="numeric" pattern="\d{4,8}" maxLength={8} autoComplete="off" value={pins.kitchenPin}
            onChange={(e) => { setPins({ ...pins, kitchenPin: e.target.value.replace(/\D/g, '') }); setSaved('') }} /></label>
        </div>
        <p className="hint">4 to 8 digits. Leave one empty to keep it.</p>
        {action.error && <p className="error" role="alert">{action.error}</p>}
        <div className="row-actions">
          <button className="main" disabled={action.busy || (!pins.staffPin && !pins.kitchenPin)}>Change PINs</button>
          {saved && <span className="done" role="status">{saved}</span>}
        </div>
      </form>
    </section>
  )
}

function Tables({ settings, reload }: { settings: Settings; reload: () => void }) {
  const [count, setCount] = useState('1')
  const [added, setAdded] = useState('')
  const action = useAction(reload)

  async function add(e: FormEvent) {
    e.preventDefault()
    const n = Number(count)
    if (await action.run(() => api('POST', '/api/staff/owner/tables', { count: n }))) {
      setAdded(`Added ${n} ${n === 1 ? 'table' : 'tables'}. Print their QR codes from the QR codes tab.`)
    }
  }

  return (
    <section className="panel">
      <h2>Tables</h2>
      <p>You have {settings.tables} {settings.tables === 1 ? 'table' : 'tables'}.</p>
      <form className="inline-form" onSubmit={add}>
        <label>Add<input type="number" inputMode="numeric" min={1} max={200 - settings.tables} value={count}
          onChange={(e) => { setCount(e.target.value); setAdded('') }} /></label>
        <span>more</span>
        <button disabled={action.busy}>Add tables</button>
      </form>
      {action.error && <p className="error" role="alert">{action.error}</p>}
      {added && <p className="done" role="status">{added}</p>}
    </section>
  )
}
