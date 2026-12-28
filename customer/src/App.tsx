import { StaffReplyPopup, useStaffReplies } from './StaffReply'
import { useEffect, useRef, useState, type ReactNode } from 'react'
import { api, messageOf, money, useData, useLive } from '@swaadh/shared'
import { CartSheet, Totals } from './CartSheet'
import { ChangeSheet } from './ChangeSheet'
import { DishSheet } from './DishSheet'
import { HelpSheet } from './HelpSheet'
import { Menu } from './Menu'
import { Orders } from './Orders'
import { ProblemSheet } from './ProblemSheet'
import { Rating } from './Rating'
import { Waiter } from './Waiter'
import type { Category, Dish, JoinedTable, OrderLine, PastVisit, TableState } from './types'

const code = location.pathname.split('/')[2] ?? ''
const base = `/api/tables/${encodeURIComponent(code)}`

export function App() {
  if (!code) return <Notice title="Scan the QR code on your table" text="It opens the menu for your table." />
  return <Table />
}

function Table() {
  const table = useData(() => api<TableState>('GET', base))
  const menu = useData(() => api<Category[]>('GET', `${base}/menu`))
  const connected = useLive(`${base}/events`, {
    table: table.reload,
    // Prices and sold-out marks show in the cart too.
    menu: () => { void menu.reload(); void table.reload() },
  })
  const [joinError, setJoinError] = useState('')
  const wasJoined = useRef(false)
  const state = table.data
  const joined = state?.guest != null
  if (joined) wasJoined.current = true

  async function join() {
    setJoinError('')
    try {
      await api('POST', `${base}/join`)
      await table.reload()
    } catch (e) {
      setJoinError(messageOf(e))
    }
  }

  // Join by itself on arrival and when staff open the table, but not for a phone left over from the last visit.
  const shouldJoin = !!state && state.open && !joined && !wasJoined.current && !(state.guest == null && state.pastVisit)
  const joining = useRef(false)
  useEffect(() => {
    if (!shouldJoin || joining.current) return
    joining.current = true
    void join().finally(() => { joining.current = false })
  }, [shouldJoin])

  if (table.error?.status === 404) return <Notice title="This QR code isn’t valid" text="Please ask a member of staff for help." />
  if (!state) return table.error ? <Notice title="Can’t load your table" text={table.error.message} action="Try again" onAction={table.reload} /> : null
  if (state.guest == null) {
    const past = state.pastVisit
    if (wasJoined.current || past) {
      return (
        <Notice title="Thank you for visiting" text={`Table ${state.table} has been closed.`} action={state.open ? 'Start a new visit' : undefined} onAction={join} error={joinError}>
          {past && (
            <div className="orders">
              <Rating rating={past.rating} onRate={async (stars, comment) => {
                await api('POST', `${base}/rating`, { stars, comment })
                await table.reload()
              }} />
              <Receipt past={past} />
            </div>
          )}
        </Notice>
      )
    }
    if (state.open) return joinError ? <Notice title="Can’t join this table" text={joinError} action="Try again" onAction={join} /> : null
    return <Notice title={`Welcome to ${state.restaurant}`} text={`A member of staff will open table ${state.table} for you. The menu will appear here by itself.`} />
  }
  return <Visit state={state} menu={menu.data} menuError={menu.error?.message} connected={connected} reload={table.reload} />
}

function Visit({ state, menu, menuError, connected, reload }: {
  state: JoinedTable; menu?: Category[]; menuError?: string; connected: boolean; reload: () => Promise<void>
}) {
  const [tab, setTab] = useState<'menu' | 'waiter' | 'orders'>('menu')
  const [dishId, setDishId] = useState<number>()
  const [changing, setChanging] = useState<{ orderId: number; itemId: number }>()
  const [problemId, setProblemId] = useState<number>()
  const problemItem = state.orders.flatMap((order) => order.items).find((item) => item.id === problemId)
  const [cartOpen, setCartOpen] = useState(false)
  const [helpOpen, setHelpOpen] = useState(false)
  const asking = state.requests.filter((request) => request.status !== 'DONE').length
  const [toast, setToast] = useState('')
  const staffReply = useStaffReplies(state.requests, state.complaints)
  const dish: Dish | undefined = menu?.flatMap((category) => category.dishes).find((d) => d.id === dishId)
  const changingOrder = state.orders.find((order) => order.id === changing?.orderId)
  const changingItem = changingOrder?.items.find((item) => item.id === changing?.itemId)
  const count = state.cart.lines.reduce((sum, line) => sum + line.quantity, 0)

  useEffect(() => {
    if (!toast) return
    const timer = setTimeout(() => setToast(''), 3500)
    return () => clearTimeout(timer)
  }, [toast])

  async function sendChange(item: OrderLine, action: 'change' | 'cancel', body?: unknown) {
    const result = await api<{ outcome: 'DONE' | 'ASKED_KITCHEN' }>('POST', `${base}/items/${item.id}/${action}`, body)
    await reload()
    setChanging(undefined)
    setToast(result.outcome === 'ASKED_KITCHEN' ? 'We’ve asked the kitchen' : action === 'cancel' ? `${item.name} cancelled` : `${item.name} changed`)
  }

  function show(next: 'menu' | 'waiter' | 'orders') {
    setTab(next)
    scrollTo(0, 0)
  }

  return (
    <>
      <header className="top">
        <div>
          <h1>{state.restaurant}</h1>
          <p>Table {state.table}, you are guest {state.guest}</p>
        </div>
        <button className="ask" onClick={() => setHelpOpen(true)}>Ask staff{asking > 0 && ` (${asking})`}</button>
      </header>
      {!connected && <p className="offline" role="status">Reconnecting. What you see may be out of date.</p>}
      <nav className="tabs" aria-label="Pages">
        <button aria-current={tab === 'menu' ? 'page' : undefined} onClick={() => show('menu')}>Menu</button>
        <button aria-current={tab === 'waiter' ? 'page' : undefined} onClick={() => show('waiter')}>AI waiter</button>
        <button aria-current={tab === 'orders' ? 'page' : undefined} onClick={() => show('orders')}>
          Orders{state.orders.length > 0 && ` (${state.orders.length})`}
        </button>
      </nav>
      <main className={count ? 'with-cart' : ''}>
        {tab === 'waiter' ? <Waiter base={base} onCartChanged={() => void reload()}
          onPlaced={() => { void reload(); setToast('Your order has gone to the kitchen') }} />
          : tab === 'orders' ? <Orders orders={state.orders} bill={state.bill} paidPaise={state.paidPaise} duePaise={state.duePaise}
              serverTime={state.serverTime} rating={state.rating}
              onChange={(order, item) => setChanging({ orderId: order.id, itemId: item.id })}
              onProblem={(item) => setProblemId(item.id)}
              onRate={async (stars, comment) => {
                await api('POST', `${base}/rating`, { stars, comment })
                await reload()
                setToast('Thank you!')
              }} />
          : menu ? <Menu menu={menu} cart={state.cart} onPick={(picked) => setDishId(picked.id)} />
          : menuError ? <p className="empty error">{menuError}</p> : null}
      </main>
      <p className={toast ? 'toast shown' : 'toast'} role="status">{toast}</p>
      <StaffReplyPopup notice={staffReply.notice} dismiss={staffReply.dismiss} />
      {count > 0 && tab !== 'waiter' && (
        <div className="cart-bar">
          <button className="main" onClick={() => setCartOpen(true)}>
            <span>View cart, {count} {count === 1 ? 'item' : 'items'}</span>
            <span className="money">{money(state.cart.bill.totalPaise)}</span>
          </button>
        </div>
      )}
      {dish && (
        <DishSheet
          dish={dish}
          section={menu?.find((category) => category.dishes.some((d) => d.id === dish.id))?.name ?? ''}
          onClose={() => setDishId(undefined)}
          onAdd={async (quantity, preferences, note) => {
            await api('POST', `${base}/cart`, { dishId: dish.id, quantity, preferences, note })
            await reload()
            setDishId(undefined)
            setToast(`Added ${quantity} ${dish.name}`)
          }}
        />
      )}
      {changingOrder && changingItem && (
        <ChangeSheet
          key={changingItem.id}
          item={changingItem}
          offered={menu?.flatMap((category) => category.dishes).find((d) => d.id === changingItem.dishId)?.preferences ?? []}
          instant={changingOrder.status === 'NEW'}
          onClose={() => setChanging(undefined)}
          onSend={(action, body) => sendChange(changingItem, action, body)}
        />
      )}
      {problemItem && (
        <ProblemSheet
          key={problemItem.id}
          item={problemItem}
          dishes={menu?.flatMap((category) => category.dishes) ?? []}
          onClose={() => setProblemId(undefined)}
          onSend={async (body) => {
            await api('POST', `${base}/items/${problemItem.id}/return`, body)
            await reload()
            setProblemId(undefined)
            setToast('Sent to staff')
          }}
        />
      )}
      {helpOpen && (
        <HelpSheet
          requests={state.requests}
          complaints={state.complaints}
          onComplain={async (text) => {
            await api('POST', `${base}/complaints`, { text })
            await reload()
          }}
          onClose={() => setHelpOpen(false)}
          onAsk={async (kind) => {
            await api('POST', `${base}/requests`, { kind })
            await reload()
          }}
        />
      )}
      {cartOpen && (
        <CartSheet
          cart={state.cart}
          me={state.guest}
          onClose={() => setCartOpen(false)}
          onQuantity={async (line, quantity) => {
            await (quantity === 0 ? api('DELETE', `${base}/cart/${line.id}`) : api('PATCH', `${base}/cart/${line.id}`, { quantity }))
            await reload()
          }}
          onPlace={async () => {
            try {
              await api('POST', `${base}/orders`, { cartVersion: state.cart.version, totalPaise: state.cart.bill.totalPaise })
            } finally {
              await reload()
            }
            setCartOpen(false)
            show('orders')
            setToast('Your order has gone to the kitchen')
          }}
        />
      )}
    </>
  )
}

function Notice({ title, text, action, onAction, error, children }: {
  title: string; text: string; action?: string; onAction?: () => void; error?: string; children?: ReactNode
}) {
  return (
    <main className={children ? 'notice with-more' : 'notice'}>
      <h1>{title}</h1>
      <p>{text}</p>
      {error && <p className="error" role="alert">{error}</p>}
      {action && <button className="main" onClick={onAction}>{action}</button>}
      {children}
    </main>
  )
}

/** The final bill of a visit staff have closed, so guests can check what they paid. */
function Receipt({ past }: { past: PastVisit }) {
  return (
    <section className="order receipt">
      <h2>Your bill</h2>
      <ul className="lines">
        {past.items.map((item, i) => (
          <li key={i}><strong>{item.quantity} × {item.name}</strong><span className="money">{item.totalPaise ? money(item.totalPaise) : 'Free'}</span></li>
        ))}
      </ul>
      <Totals bill={past.bill} />
      <p className="hint">Paid {money(past.paidPaise)}. Thank you!</p>
    </section>
  )
}
