import { useEffect, useRef, useState } from 'react'
import { api, PinGate, useChime, useData, useLive, useServerNow, type OrderStatus, type Session } from '@swaadh/shared'
import { DishesSheet } from './DishesSheet'
import { TicketCard } from './TicketCard'
import type { Board, Category, Ticket } from './types'

export function App() {
  return <PinGate app="kitchen" title="Kitchen">{(session) => <Kitchen session={session} />}</PinGate>
}

const columns: { status: OrderStatus; title: string; none: string; order: (a: Ticket, b: Ticket) => number }[] = [
  { status: 'NEW', title: 'New', none: 'No new orders', order: (a, b) => a.placedAt.localeCompare(b.placedAt) },
  { status: 'COOKING', title: 'Cooking', none: 'Nothing cooking', order: (a, b) => Date.parse(a.dueAt!) - Date.parse(b.dueAt!) },
  { status: 'READY', title: 'Ready', none: 'Nothing waiting', order: (a, b) => a.readyAt!.localeCompare(b.readyAt!) },
]

function Kitchen({ session }: { session: Session }) {
  const { data: board, error, reload } = useData(() => api<Board>('GET', '/api/kitchen/board'))
  const menu = useData(() => api<Category[]>('GET', '/api/kitchen/menu'))
  const connected = useLive('/api/kitchen/events', { kitchen: () => { void reload(); void menu.reload() } })
  const now = useServerNow(board?.serverTime)
  const [dishesOpen, setDishesOpen] = useState(false)
  const chime = useChime()
  const soldOut = menu.data?.flatMap((category) => category.dishes).filter((dish) => !dish.available).length ?? 0

  useEffect(() => {
    if (error?.status === 401) session.expired()
  }, [error, session])

  // Ring for every new order and every new request, but not for those already there when the page opens.
  const heard = useRef<Set<string>>(null)
  useEffect(() => {
    if (!board) return
    const waiting = board.tickets.flatMap((ticket) => [
      ...(ticket.status === 'NEW' ? [`order ${ticket.id}`] : []),
      ...ticket.items.flatMap((item) => (item.request ? [`request ${item.request.id}`] : [])),
    ])
    if (heard.current && waiting.some((thing) => !heard.current!.has(thing))) chime.ring()
    heard.current = new Set([...(heard.current ?? []), ...waiting])
  }, [board, chime.ring])

  return (
    <>
      <header className="bar">
        <h1>Kitchen <span className="where">{session.restaurant}</span></h1>
        {!chime.on && <button className="sound" onClick={chime.start}>Sound is off. Tap to turn on</button>}
        <button onClick={() => setDishesOpen(true)}>Sold out dishes ({soldOut})</button>
        <button onClick={session.signOut}>Sign out</button>
      </header>
      {!connected && <p className="offline" role="status">Not connected. New orders may be missing.</p>}
      {error && <p className="offline" role="alert">{error.message}</p>}
      <main className="board">
        {board && columns.map((column) => {
          const tickets = board.tickets.filter((ticket) => ticket.status === column.status).sort(column.order)
          return (
            <section key={column.status} className={`column ${column.status.toLowerCase()}`}>
              <h2>{column.title} <span>{tickets.length}</span></h2>
              {tickets.length === 0 && <p className="none">{column.none}</p>}
              {tickets.map((ticket) => <TicketCard key={ticket.id} ticket={ticket} now={now} reload={reload} />)}
            </section>
          )
        })}
      </main>
      {dishesOpen && menu.data && <DishesSheet menu={menu.data} reload={menu.reload} onClose={() => setDishesOpen(false)} />}
    </>
  )
}
