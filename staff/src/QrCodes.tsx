import { api, useData } from '@swaadh/shared'
import { QRCodeSVG } from 'qrcode.react'
import type { Table } from './types'

/** One card per table, laid out for printing on A4 and cutting out. */
export function QrCodes() {
  const { data } = useData(() => api<{ restaurant: string; tables: Table[] }>('GET', '/api/staff/qr-codes'))
  if (!data) return null
  const address = data.tables[0] ? new URL(data.tables[0].guestUrl).host : ''
  return (
    <>
      <div className="qr-intro">
        <p>Print these and put one on each table. Guests can order only after you open the table, so a photo of a code can’t be used to order from home.</p>
        <p className="hint">The codes point to {address}. If that address changes, for example on another Wi-Fi, print them again or set PUBLIC_URL.</p>
        <button className="main" onClick={() => print()}>Print QR codes</button>
      </div>
      <div className="qr-sheet">
        {data.tables.map((t) => (
          <figure key={t.id} className="qr-card">
            <figcaption><strong>{data.restaurant}</strong><span>Table {t.number}</span></figcaption>
            <QRCodeSVG value={t.guestUrl} size={220} marginSize={2} title={`QR code for table ${t.number}`} />
            <p>Scan to see the menu and order</p>
          </figure>
        ))}
      </div>
    </>
  )
}
