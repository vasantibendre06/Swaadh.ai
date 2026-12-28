import { useEffect, useRef, useState } from 'react'
import { api, PinGate, useChime, useData, useLive, type Session } from '@swaadh/shared'
import { Floor } from './Floor'
import { MenuEditor } from './MenuEditor'
import { QrCodes } from './QrCodes'
import { Requests } from './Requests'
import { Sales } from './Sales'
import { Settings } from './Settings'
import { SignUp } from './SignUp'
import { Serve } from './Serve'
import type { Category, HelpRequest, Table, ToServe, ReturnRequest, Complaint } from './types'

export function App() {
  return (
    <PinGate app="staff" title="Swaadh" owners signUp={(done, back) => <SignUp done={done} back={back} />}>
      {(session) => <Staff session={session} />}
    </PinGate>
  )
}

type Tab = 'tables' | 'requests' | 'serve' | 'menu' | 'qr' | 'sales' | 'settings'

function Staff({ session }: { session: Session }) {
  const [tab, setTab] = useState<Tab>(session.role === 'OWNER' ? 'sales' : 'tables')
  // The owner works at /owner, staff at /staff: the address shows who is signed in.
  useEffect(() => {
    const path = session.role === 'OWNER' ? '/owner' : '/staff'
    if (location.pathname !== path) history.replaceState(null, '', path + location.search + location.hash)
  }, [session.role])
  const tables = useData(() => api<Table[]>('GET', '/api/staff/tables'))
  const requests = useData(() => api<HelpRequest[]>('GET', '/api/staff/requests'))
  const returns = useData(() => api<ReturnRequest[]>('GET', '/api/staff/returns'))
  const complaints = useData(() => api<Complaint[]>('GET', '/api/staff/complaints'))
  const ready = useData(() => api<ToServe[]>('GET', '/api/staff/ready'))
  const menu = useData(() => api<Category[]>('GET', '/api/staff/menu'))
  const [version, setVersion] = useState(0)
  const reloadAll = () => {
    void tables.reload(); void requests.reload(); void ready.reload(); void menu.reload()
    void returns.reload(); void complaints.reload()
    setVersion((v) => v + 1)
  }
  const connected = useLive('/api/staff/events', { staff: reloadAll })
  const chime = useChime()
  const error = tables.error ?? requests.error ?? ready.error ?? menu.error ?? returns.error ?? complaints.error

  useEffect(() => {
    if (error?.status === 401) session.expired()
  }, [error, session])

  // Ring when a guest asks for something or food is ready to take out.
  const heard = useRef<Set<string>>(null)
  useEffect(() => {
    if (!requests.data || !ready.data || !returns.data || !complaints.data) return
    const waiting = [...requests.data.map((r) => `request ${r.id}`), ...ready.data.map((o) => `order ${o.id}`),
      ...returns.data.map((r) => `return ${r.id}`), ...complaints.data.map((c) => `complaint ${c.id}`)]
    if (heard.current && waiting.some((thing) => !heard.current!.has(thing))) chime.ring()
    heard.current = new Set([...(heard.current ?? []), ...waiting])
  }, [requests.data, ready.data, returns.data, complaints.data, chime.ring])

  const tabs: { id: Tab; label: string; count?: number }[] = [
    { id: 'tables', label: 'Tables' },
    { id: 'requests', label: 'Requests', count: (requests.data?.length ?? 0) + (returns.data?.length ?? 0) + (complaints.data?.length ?? 0) },
    { id: 'serve', label: 'To serve', count: ready.data?.length },
    { id: 'menu', label: 'Menu' },
    { id: 'qr', label: 'QR codes' },
    ...(session.role === 'OWNER' ? [{ id: 'sales' as Tab, label: 'Sales' }, { id: 'settings' as Tab, label: 'Settings' }] : []),
  ]

  return (
    <>
      <header className="bar">
        <h1>{session.restaurant}</h1>
        <span>{session.role === 'OWNER' ? 'Owner' : 'Staff'}</span>
        {!chime.on && <button className="sound" onClick={chime.start}>Turn on sound</button>}
        <button onClick={session.signOut}>Sign out</button>
      </header>
      <nav className="tabs" aria-label="Sections">
        {tabs.map((t) => (
          <button key={t.id} aria-current={tab === t.id ? 'page' : undefined} onClick={() => setTab(t.id)}>
            {t.label}{t.count ? <span className="count">{t.count}</span> : null}
          </button>
        ))}
      </nav>
      {!connected && <p className="offline" role="status">Reconnecting. What you see may be out of date.</p>}
      {error && error.status !== 401 && <p className="offline" role="alert">{error.message}</p>}
      <main className="page">
        {tab === 'tables' && tables.data && <Floor tables={tables.data} version={version} reload={reloadAll} />}
        {tab === 'requests' && requests.data && returns.data && complaints.data && (
          <Requests requests={requests.data} returns={returns.data} complaints={complaints.data} reload={reloadAll} />
        )}
        {tab === 'serve' && ready.data && <Serve orders={ready.data} reload={reloadAll} />}
        {tab === 'menu' && menu.data && <MenuEditor menu={menu.data} owner={session.role === 'OWNER'} reload={reloadAll} />}
        {tab === 'qr' && <QrCodes />}
        {tab === 'sales' && session.role === 'OWNER' && <Sales version={version} />}
        {tab === 'settings' && session.role === 'OWNER' && <Settings reload={reloadAll} />}
      </main>
    </>
  )
}
