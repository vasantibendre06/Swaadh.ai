import { useState } from 'react'
import { api, messageOf, Sheet } from '@swaadh/shared'
import type { Category } from './types'

export function DishesSheet({ menu, reload, onClose }: { menu: Category[]; reload: () => Promise<void>; onClose: () => void }) {
  const [busy, setBusy] = useState<number>()
  const [error, setError] = useState('')

  async function set(id: number, available: boolean) {
    setBusy(id)
    setError('')
    try {
      await api('POST', `/api/kitchen/dishes/${id}/availability`, { available })
    } catch (e) {
      setError(messageOf(e))
    } finally {
      await reload()
      setBusy(undefined)
    }
  }

  return (
    <Sheet title="Sold out dishes" onClose={onClose}>
      <p>Switch a dish off when it runs out. Guests see it at once.</p>
      {error && <p className="error" role="alert">{error}</p>}
      {menu.map((category) => (
        <section key={category.id} className="stock">
          <h3>{category.name}</h3>
          {category.dishes.map((dish) => (
            <label key={dish.id} className={dish.available ? '' : 'out'}>
              <span>{dish.name}</span>
              <span className="stock-state">{dish.available ? 'Available' : 'Sold out'}</span>
              <input type="checkbox" role="switch" checked={dish.available} disabled={busy === dish.id} onChange={(e) => set(dish.id, e.target.checked)} />
            </label>
          ))}
        </section>
      ))}
    </Sheet>
  )
}
