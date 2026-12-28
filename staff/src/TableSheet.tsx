import { useEffect, useState } from 'react'
import { api, clock, money, personalText, Sheet, useData } from '@swaadh/shared'
import { QRCodeSVG } from 'qrcode.react'
import { useAction } from './useAction'
import type { Detail, Method, Table } from './types'

const methods: { id: Method; label: string }[] = [{ id: 'CASH', label: 'Cash' }, { id: 'CARD', label: 'Card' }, { id: 'UPI', label: 'UPI' }]
const statusText = { NEW: 'New', COOKING: 'Cooking', READY: 'Ready', SERVED: 'Served', CANCELLED: 'Cancelled' }

export function TableSheet({ table, version, reload, onClose }: { table: Table; version: number; reload: () => void; onClose: () => void }) {
  const detail = useData(() => (table.open ? api<Detail>('GET', `/api/staff/tables/${table.id}`) : Promise.resolve(undefined)))
  useEffect(() => void detail.reload(), [version, table.open])
  const action = useAction(reload)
  const d = detail.data

  return (
    <Sheet title={`Table ${table.number}`} onClose={onClose}>
      {!table.open && (
        <>
          <p>Guests can order once you open this table.</p>
          {action.error && <p className="error" role="alert">{action.error}</p>}
          <button className="main wide" disabled={action.busy} onClick={() => action.run(() => api('POST', `/api/staff/tables/${table.id}/open`))}>Open table</button>
        </>
      )}
      {table.open && d && (
        <>
          <p className="hint">Open since {clock(d.openedAt)}, {d.phones} {d.phones === 1 ? 'phone' : 'phones'} joined.</p>
          {d.orders.length === 0 && <p className="hint">No orders yet.</p>}
          {d.orders.map((order) => (
            <section key={order.id} className="bill-order">
              <h3>Order {order.id} <span>{statusText[order.status]}, {clock(order.placedAt)}</span></h3>
              <ul>
                {order.items.map((item, index) => (
                  <li key={index} className={item.cancelled ? 'cancelled' : ''}>
                    <span>{item.quantity} × {item.name}{personalText(item.preferences, item.note) && <em> ({personalText(item.preferences, item.note)})</em>}</span>
                    <span className="money">{item.cancelled ? 'Cancelled' : money(item.unitPricePaise * item.quantity)}</span>
                  </li>
                ))}
              </ul>
            </section>
          ))}
          <dl className="totals">
            <div><dt>Items</dt><dd className="money">{money(d.bill.subtotalPaise)}</dd></div>
            <div><dt>Tax</dt><dd className="money">{money(d.bill.taxPaise)}</dd></div>
            <div><dt>Total</dt><dd className="money">{money(d.bill.totalPaise)}</dd></div>
            {d.payments.map((p, index) => (
              <div key={index} className="paid-line">
                <dt>{p.kind === 'REFUND' ? 'Refunded' : 'Paid'} by {methods.find((m) => m.id === p.method)!.label}, {clock(p.recordedAt)}</dt>
                <dd className="money">{p.kind === 'REFUND' ? '+' : '−'}{money(p.amountPaise)}</dd>
              </div>
            ))}
            <div className="grand"><dt>{d.duePaise < 0 ? 'Refund owed' : 'To pay'}</dt><dd className="money">{money(Math.abs(d.duePaise))}</dd></div>
          </dl>
          {d.duePaise !== 0 && <PaymentForm key={d.duePaise} tableId={table.id} due={d.duePaise} reload={reload} />}
          <details className="qr-small">
            <summary>Show the table’s QR code</summary>
            <QRCodeSVG value={table.guestUrl} size={180} marginSize={2} title={`QR code for table ${table.number}`} />
            <a href={table.guestUrl} target="_blank" rel="noreferrer">Open the guest app</a>
          </details>
          {action.error && <p className="error" role="alert">{action.error}</p>}
          <button className="wide" disabled={action.busy} onClick={async () => { if (await action.run(() => api('POST', `/api/staff/tables/${table.id}/close`))) onClose() }}>
            Close table
          </button>
        </>
      )}
      {table.open && detail.error && <p className="error">{detail.error.message}</p>}
    </Sheet>
  )
}

/** Records cash, card or UPI taken at the table or counter. Online payment would go here later. */
function PaymentForm({ tableId, due, reload }: { tableId: number; due: number; reload: () => void }) {
  const refund = due < 0
  const [method, setMethod] = useState<Method>()
  const [rupees, setRupees] = useState((Math.abs(due) / 100).toFixed(2).replace(/\.00$/, ''))
  const action = useAction(reload)
  const paise = Math.round(Number(rupees) * 100)
  const valid = Number.isFinite(paise) && paise >= 1 && paise <= Math.abs(due) && /^\d+(\.\d{1,2})?$/.test(rupees.trim())

  return (
    <form className="pay" onSubmit={(e) => {
      e.preventDefault()
      void action.run(() => api('POST', `/api/staff/tables/${tableId}/payments`, { kind: refund ? 'REFUND' : 'PAYMENT', method, amountPaise: paise }))
    }}>
      <h3>{refund ? 'Give a refund' : 'Record a payment'}</h3>
      <div className="methods" role="radiogroup" aria-label="How">
        {methods.map((m) => (
          <button type="button" key={m.id} role="radio" aria-checked={method === m.id} onClick={() => setMethod(m.id)}>{m.label}</button>
        ))}
      </div>
      <label>Amount in rupees <input inputMode="decimal" value={rupees} onChange={(e) => setRupees(e.target.value)} /></label>
      {action.error && <p className="error" role="alert">{action.error}</p>}
      <button className="main wide" disabled={action.busy || !method || !valid}>
        {refund ? 'Record refund' : 'Record payment'}{valid ? ` of ${money(paise)}` : ''}
      </button>
    </form>
  )
}
