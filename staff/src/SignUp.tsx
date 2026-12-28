import { useRef, useState, type FormEvent, type ReactNode } from 'react'
import { api, ApiError, messageOf, type SignedIn } from '@swaadh/shared'

export const KINDS: { value: string; label: string }[] = [
  { value: 'RESTAURANT', label: 'Restaurant' },
  { value: 'CAFE', label: 'Cafe' },
  { value: 'BAR', label: 'Bar or pub' },
  { value: 'BAKERY', label: 'Bakery' },
  { value: 'FOOD_COURT', label: 'Food court stall' },
  { value: 'CLOUD_KITCHEN', label: 'Cloud kitchen' },
]

function randomPin(avoid = '') {
  const digits = new Uint32Array(1)
  let pin = ''
  do {
    crypto.getRandomValues(digits)
    pin = String(digits[0] % 10000).padStart(4, '0')
  } while (pin === avoid || /^(\d)\1{3}$/.test(pin))
  return pin
}

const STEPS = ['You', 'Your restaurant', 'Set up'] as const
const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]{2,}$/

/** A new owner creates their restaurant in three short steps. The server signs them in at the end. */
export function SignUp({ done, back }: { done: (signedIn: SignedIn) => void; back: () => void }) {
  const [step, setStep] = useState(0)
  const [form, setForm] = useState(() => {
    const staffPin = randomPin()
    return {
      ownerName: '', email: '', password: '', name: '', kind: 'RESTAURANT', area: '', city: '',
      tables: 10, taxPercent: '5', staffPin, kitchenPin: randomPin(staffPin),
    }
  })
  const [showPassword, setShowPassword] = useState(false)
  const [problem, setProblem] = useState('')
  const [busy, setBusy] = useState(false)
  const heading = useRef<HTMLHeadingElement>(null)
  const set = (changes: Partial<typeof form>) => { setForm({ ...form, ...changes }); setProblem('') }

  /** What's missing on a step, in plain words, or '' when it's ready. */
  function check(n: number) {
    if (n === 0) {
      if (!form.ownerName.trim()) return 'Enter your name.'
      if (!EMAIL.test(form.email.trim())) return 'Enter a valid email address.'
      if (form.password.length < 8) return 'Choose a password of at least 8 characters.'
    }
    if (n === 1) {
      if (!form.name.trim()) return 'Enter your restaurant’s name.'
      if (!form.area.trim() || !form.city.trim()) return 'Enter the area and city.'
    }
    if (n === 2) {
      const tax = Number(form.taxPercent)
      if (form.taxPercent === '' || Number.isNaN(tax) || tax < 0 || tax > 28) return 'Enter a tax rate between 0 and 28%.'
      if (!/^\d{4,8}$/.test(form.staffPin) || !/^\d{4,8}$/.test(form.kitchenPin)) return 'PINs must be 4 to 8 digits.'
      if (form.staffPin === form.kitchenPin) return 'Use different PINs for staff and the kitchen.'
    }
    return ''
  }

  function go(n: number) {
    setStep(n)
    setProblem('')
    requestAnimationFrame(() => heading.current?.focus())
  }

  async function submit(e: FormEvent) {
    e.preventDefault()
    const missing = check(step)
    if (missing) { setProblem(missing); return }
    if (step < STEPS.length - 1) { go(step + 1); return }
    setBusy(true)
    try {
      done(await api<SignedIn>('POST', '/api/staff/sign-up', {
        ownerName: form.ownerName, email: form.email, password: form.password, tables: form.tables,
        staffPin: form.staffPin, kitchenPin: form.kitchenPin,
        restaurant: { name: form.name, kind: form.kind, area: form.area, city: form.city, taxPercent: Number(form.taxPercent) },
      }))
    } catch (err) {
      setBusy(false)
      // Send the owner back to the step with the problem.
      if (err instanceof ApiError && err.code === 'email_taken') go(0)
      setProblem(messageOf(err))
    }
  }

  return (
    <form className="signup" onSubmit={submit} noValidate>
      <header className="signup-top">
        <span className="brand">Swaadh</span>
        <button type="button" className="link" onClick={back}>I have an account</button>
      </header>

      <div className="signup-card">
        <ol className="progress" aria-label={`Step ${step + 1} of ${STEPS.length}`}>
          {STEPS.map((name, i) => (
            <li key={name} className={i < step ? 'done' : i === step ? 'now' : ''} aria-current={i === step ? 'step' : undefined}>
              <span className="dot" aria-hidden="true">{i < step ? '✓' : i + 1}</span>
              <span className="name">{name}</span>
            </li>
          ))}
        </ol>

        <h1 ref={heading} tabIndex={-1}>
          {step === 0 ? 'Create your account' : step === 1 ? 'Tell us about your place' : 'Almost done'}
        </h1>
        <p className="lead">
          {step === 0 ? 'Free, and takes about a minute. You’ll use this to sign in as the owner.'
            : step === 1 ? 'Guests see this name on their phones.'
            : 'You can change all of this later in Settings.'}
        </p>

        {step === 0 && (
          <div className="fields">
            <Field label="Your name">
              <input value={form.ownerName} onChange={(e) => set({ ownerName: e.target.value })} autoComplete="name" maxLength={80} autoFocus />
            </Field>
            <Field label="Email">
              <input type="email" inputMode="email" value={form.email} onChange={(e) => set({ email: e.target.value })} autoComplete="email" maxLength={254} />
            </Field>
            <Field label="Password" hint="At least 8 characters">
              <div className="with-button">
                <input type={showPassword ? 'text' : 'password'} value={form.password} onChange={(e) => set({ password: e.target.value })}
                  autoComplete="new-password" maxLength={200} />
                <button type="button" className="reveal" aria-pressed={showPassword} onClick={() => setShowPassword(!showPassword)}>
                  {showPassword ? 'Hide' : 'Show'}
                </button>
              </div>
            </Field>
          </div>
        )}

        {step === 1 && (
          <div className="fields">
            <Field label="Restaurant name">
              <input value={form.name} onChange={(e) => set({ name: e.target.value })} maxLength={80} placeholder="for example Chai Corner" />
            </Field>
            <fieldset className="choices">
              <legend>Kind of place</legend>
              <div className="chips">
                {KINDS.map((k) => (
                  <label key={k.value} className={form.kind === k.value ? 'chip on' : 'chip'}>
                    <input type="radio" name="kind" value={k.value} checked={form.kind === k.value} onChange={() => set({ kind: k.value })} />
                    {k.label}
                  </label>
                ))}
              </div>
            </fieldset>
            <div className="two">
              <Field label="Area">
                <input value={form.area} onChange={(e) => set({ area: e.target.value })} maxLength={80} placeholder="Baner" />
              </Field>
              <Field label="City">
                <input value={form.city} onChange={(e) => set({ city: e.target.value })} maxLength={60} placeholder="Pune" autoComplete="address-level2" />
              </Field>
            </div>
          </div>
        )}

        {step === 2 && (
          <div className="fields">
            <div className="two">
              <div className="field">
                <span className="label" id="tables-label">Tables</span>
                <div className="counter" role="group" aria-labelledby="tables-label">
                  <button type="button" aria-label="One table fewer" disabled={form.tables <= 1} onClick={() => set({ tables: form.tables - 1 })}>−</button>
                  <output aria-live="polite">{form.tables}</output>
                  <button type="button" aria-label="One table more" disabled={form.tables >= 200} onClick={() => set({ tables: form.tables + 1 })}>+</button>
                </div>
              </div>
              <Field label="Tax (GST)" hint="Usually 5%">
                <div className="with-suffix">
                  <input type="number" inputMode="decimal" min={0} max={28} step={0.01} value={form.taxPercent} onChange={(e) => set({ taxPercent: e.target.value })} />
                  <span aria-hidden="true">%</span>
                </div>
              </Field>
            </div>
            <fieldset className="choices">
              <legend>PINs for your devices</legend>
              <p className="hint">Waiters sign in with the staff PIN and the kitchen screen with the kitchen PIN. Write them down.</p>
              <div className="pins">
                <Pin label="Staff PIN" value={form.staffPin} onChange={(v) => set({ staffPin: v })} />
                <Pin label="Kitchen PIN" value={form.kitchenPin} onChange={(v) => set({ kitchenPin: v })} />
              </div>
              <button type="button" className="link small" onClick={() => {
                const staffPin = randomPin()
                set({ staffPin, kitchenPin: randomPin(staffPin) })
              }}>Suggest new PINs</button>
            </fieldset>
            <div className="summary">
              <strong>{form.name || 'Your restaurant'}</strong>
              <span>{KINDS.find((k) => k.value === form.kind)?.label}, {form.area}, {form.city}</span>
              <span>{form.tables} {form.tables === 1 ? 'table' : 'tables'}, each with its own QR code</span>
            </div>
          </div>
        )}

        {problem && <p className="error" role="alert">{problem}</p>}

        <div className="actions">
          {step > 0 && <button type="button" className="back" onClick={() => go(step - 1)} disabled={busy}>Back</button>}
          <button className="main" disabled={busy}>
            {step < STEPS.length - 1 ? 'Continue' : busy ? 'Creating…' : 'Create my restaurant'}
          </button>
        </div>
      </div>
    </form>
  )
}

function Field({ label, hint, children }: { label: string; hint?: string; children: ReactNode }) {
  return (
    <label className="field">
      <span className="label">{label}</span>
      {children}
      {hint && <span className="hint">{hint}</span>}
    </label>
  )
}

function Pin({ label, value, onChange }: { label: string; value: string; onChange: (value: string) => void }) {
  return (
    <label className="pin">
      <span className="label">{label}</span>
      <input inputMode="numeric" autoComplete="off" maxLength={8} value={value} onChange={(e) => onChange(e.target.value.replace(/\D/g, ''))} />
    </label>
  )
}
