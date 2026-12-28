import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { api, ApiError, messageOf } from './api'

type Place = { name: string; place: string }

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
  // A link that names a restaurant (?r=code) always asks for the PIN, even on a device that is already signed in,
  // so knowing or typing an address never skips the sign-in screen.
  const [askAgain, setAskAgain] = useState(() => new URLSearchParams(location.search).has('r'))
  const [mode, setMode] = useState<Mode>(() => owners && location.pathname.startsWith('/owner') ? 'owner' : 'pin')
  const [code, setCode] = useState(startingCode)
  const [pin, setPin] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [show, setShow] = useState(false)
  const place = useRestaurantName(code)

  const check = useCallback(() => {
    api<SignedIn | undefined>('GET', url)
      .then((signedIn) => setWho(signedIn ?? null))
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
    setAskAgain(false)
    // Drop the code from the address, so refreshing the page doesn't ask for the PIN again.
    const address = new URL(location.href)
    address.searchParams.delete('r')
    history.replaceState(null, '', address.pathname + address.search + address.hash)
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
      setShow(false)
      setBusy(false)
    }
  }

  if (who === undefined) return <main className="pin-screen"><p className="hint" role="status">Loading…</p></main>
  if (who && !askAgain) return children({ ...who, signOut, expired })
  if (mode === 'signup' && signUp) {
    return <main className="signup-screen">{signUp(signedIn, () => setMode('pin'))}</main>
  }
  const switchTo = (next: Mode) => { setMode(next); setError(''); setShow(false) }
  return (
    <main className="pin-screen">
      <form onSubmit={submit}>
        {mode === 'pin' && place && place !== 'unknown' ? (
          <header className="who">
            <p className="brand">{title}</p>
            <h1>{place.name}</h1>
            <p className="sub">{[place.place, app === 'kitchen' ? 'Kitchen sign-in' : 'Staff sign-in'].filter(Boolean).join(' · ')}</p>
          </header>
        ) : (
          <header className="who">
            <h1>{title}</h1>
            <p className="sub">{app === 'kitchen' ? 'Kitchen sign-in' : mode === 'owner' ? 'Owner sign-in' : 'Staff sign-in'}</p>
          </header>
        )}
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
              onChange={(e) => setCode(e.target.value)} aria-describedby="code-check" />
            <p id="code-check" className={'code-check' + (place === 'unknown' ? ' bad' : '')} aria-live="polite">
              {place === 'unknown' ? 'No restaurant has this code. Check it with the owner.' : place ? `✓ ${place.name}` : ''}
            </p>
            <label htmlFor="pin">PIN</label>
            <div className="with-button">
              <input
                id="pin" type={show ? 'text' : 'password'} inputMode="numeric" autoComplete="off" autoFocus={!!code} maxLength={8}
                value={pin} onChange={(e) => setPin(e.target.value.replace(/\D/g, ''))}
              />
              <RevealButton shown={show} what="PIN" toggle={() => setShow(!show)} />
            </div>
          </>
        ) : (
          <>
            <label htmlFor="email">Email</label>
            <input id="email" className="text" type="email" autoComplete="username" value={email} onChange={(e) => setEmail(e.target.value)} />
            <label htmlFor="password">Password</label>
            <div className="with-button">
              <input id="password" className="text" type={show ? 'text' : 'password'} autoComplete="current-password" value={password}
                onChange={(e) => setPassword(e.target.value)} />
              <RevealButton shown={show} what="password" toggle={() => setShow(!show)} />
            </div>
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

/** Shows or hides what was typed in a password or PIN box, so it can be checked before signing in. */
function RevealButton({ shown, what, toggle }: { shown: boolean; what: string; toggle: () => void }) {
  return (
    <button type="button" className="reveal" aria-pressed={shown} aria-label={shown ? `Hide ${what}` : `Show ${what}`} onClick={toggle}>
      {shown ? 'Hide' : 'Show'}
    </button>
  )
}

/** The restaurant a code belongs to, looked up shortly after typing stops: undefined while unknown, 'unknown' if none has it. */
function useRestaurantName(code: string) {
  const [found, setFound] = useState<Place | 'unknown'>()
  useEffect(() => {
    const wanted = code.trim()
    if (!wanted) { setFound(undefined); return }
    let live = true
    const timer = window.setTimeout(() => {
      api<Place>('GET', `/api/sign-in/restaurant?code=${encodeURIComponent(wanted)}`)
        .then((p) => { if (live) setFound(p) })
        .catch((e) => { if (live) setFound(e instanceof ApiError && e.status === 404 ? 'unknown' : undefined) })
    }, 300)
    return () => { live = false; window.clearTimeout(timer) }
  }, [code])
  return found
}
