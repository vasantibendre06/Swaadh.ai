import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { api, ApiError, messageOf } from './api'

export type Role = 'KITCHEN' | 'STAFF' | 'OWNER'
export type SignedIn = { role: Role; restaurant: string; code: string }
export type Session = SignedIn & { signOut: () => void; expired: () => void }

const CODE_KEY = 'swaadh.restaurant-code'

/** The restaurant code from a ?r= link, else the last one used on this device. */
function startingCode() {
  const fromLink = new URLSearchParams(location.search).get('r')
  if (fromLink) localStorage.setItem(CODE_KEY, fromLink)
  return fromLink ?? localStorage.getItem(CODE_KEY) ?? ''
}

type Mode = 'pin' | 'owner' | 'signup'

/**
 * Shows the sign-in screen until this device is signed in. Staff and kitchen use their restaurant's code and PIN;
 * on the staff app the owner can also sign in with email and password, or create a restaurant. The server checks
 * every request as well.
 */
export function PinGate({ app, title, children, owners, signUp }: {
  app: 'kitchen' | 'staff'; title: string; children: (session: Session) => ReactNode
  /** Offer the owner's email sign-in. */
  owners?: boolean
  /** The create-account form; it calls done once the server has signed the new owner in. */
  signUp?: (done: (signedIn: SignedIn) => void, back: () => void) => ReactNode
}) {
  const url = `/api/${app}/sign-in`
  const [who, setWho] = useState<SignedIn | null>()
  const [mode, setMode] = useState<Mode>('pin')
  const [code, setCode] = useState(startingCode)
  const [pin, setPin] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const check = useCallback(() => {
    api<SignedIn>('GET', url)
      .then(setWho)
      .catch((e) => {
        setWho(null)
        if (!(e instanceof ApiError && e.status === 401)) setError(messageOf(e))
      })
  }, [url])
  useEffect(check, [check])

  const expired = useCallback(() => setWho(null), [])
  const signOut = useCallback(() => {
    api('DELETE', url).then(() => setWho(null)).catch((e) => alert(messageOf(e)))
  }, [url])

  function signedIn(result: SignedIn) {
    localStorage.setItem(CODE_KEY, result.code)
    setCode(result.code)
    setWho(result)
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      signedIn(mode === 'owner'
        ? await api<SignedIn>('POST', `${url}/owner`, { email, password })
        : await api<SignedIn>('POST', url, { code: code.trim(), pin }))
    } catch (e) {
      setError(messageOf(e))
    } finally {
      setPin('')
      setPassword('')
      setBusy(false)
    }
  }

  if (who === undefined) return null
  if (who) return children({ ...who, signOut, expired })
  if (mode === 'signup' && signUp) {
    return <main className="signup-screen">{signUp(signedIn, () => setMode('pin'))}</main>
  }
  const switchTo = (next: Mode) => { setMode(next); setError('') }
  return (
    <main className="pin-screen">
      <form onSubmit={submit}>
        <h1>{title}</h1>
        {owners && (
          <div className="mode" role="radiogroup" aria-label="Who is signing in">
            <button type="button" role="radio" aria-checked={mode === 'pin'} onClick={() => switchTo('pin')}>Staff PIN</button>
            <button type="button" role="radio" aria-checked={mode === 'owner'} onClick={() => switchTo('owner')}>Owner</button>
          </div>
        )}
        {mode === 'pin' ? (
          <>
            <label htmlFor="code">Restaurant code</label>
            <input id="code" className="text" value={code} autoCapitalize="none" autoCorrect="off" spellCheck={false}
              autoComplete="organization" maxLength={60} placeholder="for example chai-corner"
              onChange={(e) => setCode(e.target.value)} />
            <label htmlFor="pin">PIN</label>
            <input
              id="pin" type="password" inputMode="numeric" autoComplete="off" autoFocus={!!code} maxLength={8}
              value={pin} onChange={(e) => setPin(e.target.value.replace(/\D/g, ''))}
            />
          </>
        ) : (
          <>
            <label htmlFor="email">Email</label>
            <input id="email" className="text" type="email" autoComplete="username" value={email} onChange={(e) => setEmail(e.target.value)} />
            <label htmlFor="password">Password</label>
            <input id="password" className="text" type="password" autoComplete="current-password" value={password}
              onChange={(e) => setPassword(e.target.value)} />
          </>
        )}
        {error && <p className="error" role="alert">{error}</p>}
        <button className="main" disabled={busy || (mode === 'pin' ? pin.length < 4 || !code.trim() : !email || !password)}>
          {busy ? 'Signing in…' : 'Sign in'}
        </button>
        {mode === 'pin' && <p className="hint">The owner finds the code and PINs in Settings.</p>}
        {signUp && (
          <p className="new-here">New to Swaadh? <button type="button" className="link" onClick={() => switchTo('signup')}>Create an account for your restaurant</button></p>
        )}
      </form>
    </main>
  )
}
