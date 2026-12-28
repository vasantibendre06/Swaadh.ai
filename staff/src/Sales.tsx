import { useEffect, useState } from 'react'
import { api, clock, money, useData } from '@swaadh/shared'

type Method = 'CASH' | 'CARD' | 'UPI'
type Period = { salesPaise: number; refundsPaise: number; netPaise: number; byMethod: Record<Method, number>; visits: number; averageBillPaise: number }
type Report = {
  timeZone: string; generatedAt: string; periodDays: number; today: Period; week: Period; previousNetPaise: number
  busiestHours: { hour: number; orders: number }[]
  days: { date: string; netPaise: number; visits: number }[]
  topDishes: { name: string; quantity: number; revenuePaise: number }[]
  returns: { returned: number; remade: number; exchanged: number; offTheBillPaise: number
    recent: { at: string; table: number; dish: string; quantity: number; kind: 'RETURN' | 'REMAKE' | 'EXCHANGE'; reason: string }[] }
  ratings: { count: number; average: number | null; byStars: number[]; recent: { at: string; table: number; stars: number; comment: string }[] }
  openNow: { tables: number; unpaidPaise: number }
}

const kindText = { RETURN: 'Returned', REMAKE: 'Remade', EXCHANGE: 'Exchanged' }
const dayName = (iso: string) => new Date(iso + 'T12:00:00').toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short' })
const plural = (n: number, one: string, many = one + 's') => `${n} ${n === 1 ? one : many}`
const hourName = (h: number) => `${h % 12 || 12} ${h < 12 ? 'am' : 'pm'}`
const when = (iso: string) => `${new Date(iso).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' })}, ${clock(iso)}`

/** The owner's figures: money as recorded (payments minus refunds), by the restaurant's day. */
export function Sales({ version }: { version: number }) {
  const [days, setDays] = useState(7)
  const report = useData(() => api<Report>('GET', `/api/staff/owner/sales?days=${days}`))
  useEffect(() => void report.reload(), [version, days])
  const r = report.data
  if (!r) return report.error ? <p className="error" role="alert">{report.error.message}</p> : null
  const highest = Math.max(1, ...r.days.map((d) => d.netPaise))
  const busiest = Math.max(1, ...r.busiestHours.map((h) => h.orders))
  const span = `last ${r.periodDays} days`
  const change = r.previousNetPaise > 0 ? Math.round((r.week.netPaise - r.previousNetPaise) / r.previousNetPaise * 100) : null

  return (
    <div className="sales">
      <section className="figures" aria-label="Today">
        <Figure label="Today’s sales" value={money(r.today.netPaise)} detail={r.today.refundsPaise ? `after ${money(r.today.refundsPaise)} refunded` : 'payments recorded today'} />
        <Figure label="Visits today" value={String(r.today.visits)} detail="tables closed after paying" />
        <Figure label="Average bill today" value={r.today.visits ? money(r.today.averageBillPaise) : '–'} detail={`${span}: ${r.week.visits ? money(r.week.averageBillPaise) : '–'}`} />
        <Figure label="Open now" value={plural(r.openNow.tables, 'table')} detail={`${money(r.openNow.unpaidPaise)} still to pay`} />
      </section>

      <div className="period" role="radiogroup" aria-label="Period">
        {[7, 30].map((n) => (
          <button key={n} role="radio" aria-checked={days === n} onClick={() => setDays(n)}>Last {n} days</button>
        ))}
      </div>

      <section className="panel">
        <h2>{span[0].toUpperCase() + span.slice(1)}: {money(r.week.netPaise)}</h2>
        <p className={change == null ? 'hint' : change >= 0 ? 'hint up' : 'hint down'}>
          {change == null ? `Nothing recorded in the ${r.periodDays} days before.`
            : `${change >= 0 ? '▲' : '▼'} ${Math.abs(change)}% compared with the ${r.periodDays} days before (${money(r.previousNetPaise)}).`}
        </p>
        <p className="hint">
          Cash {money(r.week.byMethod.CASH)}, card {money(r.week.byMethod.CARD)}, UPI {money(r.week.byMethod.UPI)}
          {r.week.refundsPaise > 0 && `, after ${money(r.week.refundsPaise)} refunded`}. {plural(r.week.visits, 'visit')}.
        </p>
        <ul className={r.periodDays > 7 ? 'days compact' : 'days'}>
          {r.days.map((day) => (
            <li key={day.date}>
              <span className="day">{dayName(day.date)}</span>
              <span className="track"><span className="fill" style={{ width: `${Math.max(0, day.netPaise) / highest * 100}%` }} /></span>
              <span className="money">{money(day.netPaise)}</span>
            </li>
          ))}
        </ul>
      </section>

      <section className="panel">
        <h2>Busiest hours, {span}</h2>
        {r.busiestHours.length === 0 ? <p className="hint">No orders yet.</p> : (
          <ul className="days">
            {r.busiestHours.map((h) => (
              <li key={h.hour}>
                <span className="day">{hourName(h.hour)}–{hourName((h.hour + 1) % 24)}</span>
                <span className="track"><span className="fill" style={{ width: `${h.orders / busiest * 100}%` }} /></span>
                <span>{plural(h.orders, 'order')}</span>
              </li>
            ))}
          </ul>
        )}
      </section>

      <section className="panel">
        <h2>Top dishes, {span}</h2>
        {r.topDishes.length === 0 ? <p className="hint">Nothing sold yet.</p> : (
          <table>
            <thead><tr><th>Dish</th><th className="num">Sold</th><th className="num">Before tax</th></tr></thead>
            <tbody>{r.topDishes.map((d) => <tr key={d.name}><td>{d.name}</td><td className="num">{d.quantity}</td><td className="num">{money(d.revenuePaise)}</td></tr>)}</tbody>
          </table>
        )}
        <p className="hint">Cancelled, returned and free remakes aren’t counted.</p>
      </section>

      <section className="panel">
        <h2>Returns, {span}</h2>
        <p>{r.returns.returned} returned, {r.returns.remade} remade, {r.returns.exchanged} exchanged. {money(r.returns.offTheBillPaise)} came off bills.</p>
        <ul className="list">
          {r.returns.recent.map((x, i) => (
            <li key={i}><strong>{kindText[x.kind]}: {x.quantity} × {x.dish}</strong>, table {x.table}, {when(x.at)}<br /><span className="hint">“{x.reason}”</span></li>
          ))}
        </ul>
      </section>

      <section className="panel">
        <h2>Ratings, {span}</h2>
        {r.ratings.count === 0 ? <p className="hint">No ratings yet.</p> : (
          <>
            <p><strong className="big">{r.ratings.average!.toFixed(1)} ★</strong> from {plural(r.ratings.count, 'rating')}</p>
            <ul className="days stars">
              {[5, 4, 3, 2, 1].map((s) => (
                <li key={s}>
                  <span className="day">{s} ★</span>
                  <span className="track"><span className="fill" style={{ width: `${r.ratings.byStars[s - 1] / r.ratings.count * 100}%` }} /></span>
                  <span>{r.ratings.byStars[s - 1]}</span>
                </li>
              ))}
            </ul>
          </>
        )}
        <ul className="list">
          {r.ratings.recent.map((c, i) => <li key={i}><strong>{'★'.repeat(c.stars)}</strong> table {c.table}, {when(c.at)}<br />“{c.comment}”</li>)}
        </ul>
      </section>
      <p className="hint">Days run midnight to midnight, {r.timeZone} time. Updated {clock(r.generatedAt)}.</p>
    </div>
  )
}

function Figure({ label, value, detail }: { label: string; value: string; detail: string }) {
  return <div className="figure"><span className="label">{label}</span><strong>{value}</strong><span className="hint">{detail}</span></div>
}
