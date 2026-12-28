import { useState } from 'react'
import { money, useServerNow } from '@swaadh/shared'
import { TableSheet } from './TableSheet'
import type { Table } from './types'

const count = (n: number, thing: string) => `${n} ${thing}${n === 1 ? '' : 's'}`
const seated = (iso: string, now: number) => {
  const minutes = Math.max(0, Math.floor((now - Date.parse(iso)) / 60000))
  return minutes < 60 ? `${minutes} min` : `${Math.floor(minutes / 60)} h ${minutes % 60} min`
}

export function Floor({ tables, version, reload }: { tables: Table[]; version: number; reload: () => void }) {
  const [selected, setSelected] = useState<number>()
  const table = tables.find((t) => t.id === selected)
  const now = useServerNow(undefined)
  return (
    <>
      <div className="tables">
        {tables.map((t) => (
          <button key={t.id} className={t.open ? 'table open' : 'table'} onClick={() => setSelected(t.id)}>
            <span className="number">{t.number}</span>
            <span className="state">{t.open ? (t.duePaise > 0 ? 'To pay' : 'Open') : 'Closed'}</span>
            <span className="detail">
              {t.open ? <>{money(t.duePaise > 0 ? t.duePaise : t.totalPaise)}<br />{count(t.orders, 'order')}{t.openedAt && `, seated ${seated(t.openedAt, now)}`}</> : 'Tap to open'}
            </span>
            {(t.requests > 0 || t.ready > 0) && (
              <span className="flags">
                {t.requests > 0 && <span>{count(t.requests, 'request')}</span>}
                {t.ready > 0 && <span>Food ready</span>}
              </span>
            )}
          </button>
        ))}
      </div>
      {table && <TableSheet key={table.id} table={table} version={version} reload={reload} onClose={() => setSelected(undefined)} />}
    </>
  )
}
