import { useState } from 'react'
import { ago, api, personalText, useServerNow } from '@swaadh/shared'
import { useAction } from './useAction'
import type { ToServe } from './types'

export function Serve({ orders, reload }: { orders: ToServe[]; reload: () => void }) {
  const now = useServerNow(undefined)
  if (!orders.length) return <p className="none">Nothing waiting. Orders appear here when the kitchen marks them ready.</p>
  return <ul className="cards">{orders.map((o) => <ServeCard key={o.id} order={o} now={now} reload={reload} />)}</ul>
}

function ServeCard({ order, now, reload }: { order: ToServe; now: number; reload: () => void }) {
  const [checked, setChecked] = useState(false)
  const action = useAction(reload)
  return (
    <li className="card">
      <h2>Table {order.table}</h2>
      <p className="hint">Order {order.id}, ready {ago(order.readyAt, now).toLowerCase()}</p>
      <ul className="serve-items">
        {order.items.map((item, index) => (
          <li key={index}>
            <strong>{item.quantity} × {item.name}</strong>
            {item.alcohol && <span className="badge">Alcohol</span>}
            {personalText(item.preferences, item.note) && <em>{personalText(item.preferences, item.note)}</em>}
          </li>
        ))}
      </ul>
      {order.alcohol && (
        <label className="id-check">
          <input type="checkbox" checked={checked} onChange={(e) => setChecked(e.target.checked)} />
          I’ve checked the guest’s ID and they are of legal drinking age
        </label>
      )}
      {action.error && <p className="error" role="alert">{action.error}</p>}
      <button className="main wide" disabled={action.busy || (order.alcohol && !checked)}
        onClick={() => action.run(() => api('POST', `/api/staff/orders/${order.id}/served`, { idChecked: checked }))}>
        Mark as served
      </button>
    </li>
  )
}
