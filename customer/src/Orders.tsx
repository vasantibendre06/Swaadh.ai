import { clock, minutesAndSeconds, money, useServerNow } from '@swaadh/shared'
import { Personal, Totals } from './CartSheet'
import { Rating } from './Rating'
import type { AfterService, Bill, Order, OrderLine, RatingState } from './types'

const askedFor = { RETURN: 'take it off your bill', REMAKE: 'make it again', EXCHANGE: 'swap it' }

export function Orders({ orders, bill, paidPaise, duePaise, serverTime, rating, onChange, onProblem, onRate }: {
  orders: Order[]; bill: Bill; paidPaise: number; duePaise: number; serverTime: string; rating: RatingState
  onChange: (order: Order, item: OrderLine) => void; onProblem: (item: OrderLine) => void
  onRate: (stars: number, comment: string) => Promise<void>
}) {
  const now = useServerNow(serverTime)
  if (!orders.length) return <p className="empty">Nothing ordered yet. Add dishes from the menu, then place your order.</p>
  return (
    <div className="orders">
      {[...orders].reverse().map((order) => (
        <section key={order.id} className="order">
          <header>
            <Progress order={order} now={now} />
            <span className="when">{order.reason === 'REMAKE' ? 'Remake' : order.reason === 'EXCHANGE' ? 'Exchange' : 'Order'} {order.id}, {clock(order.placedAt)}</span>
          </header>
          <ul className="lines">
            {order.items.map((item) => (
              <li key={item.id} className={item.status !== 'ACTIVE' ? 'cancelled' : ''}>
                <div>
                  <strong>{item.quantity} × {item.name}</strong>
                  <Personal preferences={item.preferences} note={item.note} />
                </div>
                <span className="money">{item.status === 'CANCELLED' ? 'Cancelled' : item.status === 'RETURNED' ? 'Returned'
                  : order.reason === 'REMAKE' ? 'Free' : money(item.unitPricePaise * item.quantity)}</span>
                {item.afterService && <After after={item.afterService} />}
                {item.status === 'ACTIVE' && order.status === 'SERVED' && item.afterService?.status !== 'OPEN' && (
                  <button className="change" onClick={() => onProblem(item)}>Problem with this dish?</button>
                )}
                {item.status === 'ACTIVE' && order.status !== 'SERVED' && (
                  item.request === 'PENDING'
                    ? <p className="answer">Waiting for the kitchen to answer your request.</p>
                    : (
                      <>
                        {item.request === 'DECLINED' && <p className="answer">Sorry, the kitchen couldn’t do that. This dish is still coming.</p>}
                        <button className="change" onClick={() => onChange(order, item)}>
                          {order.status === 'NEW' ? 'Change or cancel' : 'Add a request'}
                        </button>
                      </>
                    )
                )}
              </li>
            ))}
          </ul>
        </section>
      ))}
      <section className="order">
        <h2>{duePaise === 0 && paidPaise > 0 ? 'Bill paid. Thank you!' : 'Bill so far'}</h2>
        <Totals bill={bill} />
        {paidPaise !== 0 && (
          <dl className="totals">
            <div><dt>Paid</dt><dd className="money">{money(paidPaise)}</dd></div>
            <div className="grand"><dt>{duePaise < 0 ? 'Refund owed to you' : 'Still to pay'}</dt><dd className="money">{money(Math.abs(duePaise))}</dd></div>
          </dl>
        )}
        {duePaise > 0 && <p className="hint">Pay at your table or at the counter. Tap Ask staff for the bill.</p>}
        {duePaise < 0 && <p className="hint">A member of staff will give you the refund.</p>}
      </section>
      <Rating rating={rating} onRate={onRate} />
    </div>
  )
}

function After({ after }: { after: AfterService }) {
  const what = askedFor[after.kind]
  const text = after.status === 'OPEN' ? `You asked staff to ${what}. Waiting for their answer.`
    : after.status === 'APPROVED' ? `Staff agreed to ${what}.` : `Sorry, staff couldn’t ${what}.`
  return <p className="answer">{text}{after.reply && ` “${after.reply}”`}</p>
}

function Progress({ order, now }: { order: Order; now: number }) {
  switch (order.status) {
    case 'NEW': return <h2>Sent to the kitchen</h2>
    case 'READY': return <h2>Ready, on its way to you</h2>
    case 'SERVED': return <h2>Served</h2>
    case 'CANCELLED': return <h2>Cancelled</h2>
    case 'COOKING': {
      const left = Date.parse(order.dueAt!) - now
      return left > 0
        ? <><h2>Cooking</h2><p className="countdown" role="timer"><strong>{minutesAndSeconds(left)}</strong> to go</p></>
        : <><h2>Cooking</h2><p className="countdown late">Running a little late. Sorry for the wait.</p></>
    }
  }
}
