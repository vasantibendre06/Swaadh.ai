import { useState } from 'react'
import { api, ApiError, messageOf, Sheet } from '@swaadh/shared'
import { shrink } from './MenuEditor'

type Row = {
  key: number; include: boolean; section: string; name: string; price: string; description: string
  vegetarian: '' | 'yes' | 'no'; alcohol: boolean
}
type DraftItem = { section: string; name: string; price: number | null; description: string; vegetarian: boolean | null; alcohol: boolean | null }

let nextKey = 1

/** Printed menus often shout: "HOT BEVERAGES" reads better as "Hot Beverages". Mixed case is left alone. */
const tidy = (text: string) => (text === text.toUpperCase() && /[A-Z]{3}/.test(text)
  ? text.toLowerCase().replace(/(^|[\s(/-])(\p{L})/gu, (_, gap: string, letter: string) => gap + letter.toUpperCase())
  : text)

/**
 * The owner photographs their printed menu; the AI reads each page into rows for the owner to check. Nothing is
 * added until the owner presses Add, and every row needs a price and veg or non-veg first.
 */
export function MenuImport({ onClose, reload }: { onClose: () => void; reload: () => void }) {
  const [rows, setRows] = useState<Row[]>([])
  const [progress, setProgress] = useState('')
  const [error, setError] = useState('')
  const [result, setResult] = useState('')
  const [saving, setSaving] = useState(false)
  const reading = progress !== ''

  async function read(files: FileList | null) {
    if (!files?.length) return
    setError('')
    setResult('')
    const list = Array.from(files)
    for (let i = 0; i < list.length; i++) {
      setProgress(list.length > 1 ? `Reading page ${i + 1} of ${list.length}…` : 'Reading your menu…')
      try {
        // Bigger than dish photos, so small print stays readable.
        const body = await shrink(list[i], 2000, 0.9)
        const response = await fetch('/api/staff/owner/menu/read', { method: 'POST', headers: { 'Content-Type': 'image/jpeg' }, body })
        const data = await response.json().catch(() => ({}))
        if (!response.ok) throw new ApiError(response.status, data.code ?? 'error', data.message ?? 'This page couldn’t be read.')
        const found = (data.items as DraftItem[]).map((item): Row => ({
          key: nextKey++, include: true, section: tidy(item.section), name: tidy(item.name),
          price: item.price == null ? '' : String(item.price), description: item.description,
          vegetarian: item.vegetarian == null ? '' : item.vegetarian ? 'yes' : 'no', alcohol: !!item.alcohol,
        }))
        setRows((existing) => [...existing, ...found])
      } catch (e) {
        setError(`${list.length > 1 ? `Page ${i + 1}: ` : ''}${messageOf(e)}`)
      }
    }
    setProgress('')
  }

  const update = (key: number, changes: Partial<Row>) => setRows((all) => all.map((r) => (r.key === key ? { ...r, ...changes } : r)))
  const chosen = rows.filter((r) => r.include)
  const incomplete = chosen.filter((r) => !r.name.trim() || r.price.trim() === '' || Number.isNaN(Number(r.price)) || r.vegetarian === '')

  async function add() {
    setSaving(true)
    setError('')
    try {
      const done = await api<{ added: number; skipped: string[] }>('POST', '/api/staff/owner/menu/import', {
        items: chosen.map((r) => ({
          section: r.section, name: r.name, price: Number(r.price), description: r.description,
          vegetarian: r.vegetarian === 'yes', alcohol: r.alcohol,
        })),
      })
      setRows([])
      setResult(`Added ${done.added} ${done.added === 1 ? 'dish' : 'dishes'} to your menu.`
        + (done.skipped.length ? ` Already on the menu, so skipped: ${done.skipped.join(', ')}.` : '')
        + ' Open a dish to add its photo, ingredients and allergens.')
      reload()
    } catch (e) {
      setError(messageOf(e))
    } finally {
      setSaving(false)
    }
  }

  return (
    <Sheet title="Read a printed menu" onClose={onClose}>
      <p>Take a clear, straight-on photo of each page in good light. The AI reads the dishes and prices; you check every line before anything reaches guests.</p>
      <label className={reading ? 'button pick disabled' : 'button pick'}>
        {rows.length ? 'Add more pages' : 'Choose menu photos'}
        <input type="file" accept="image/*" multiple disabled={reading} onChange={(e) => { void read(e.target.files); e.target.value = '' }} />
      </label>
      {reading && <p className="reading" role="status">{progress} This can take a few minutes on this computer.</p>}
      {error && <p className="error" role="alert">{error}</p>}
      {result && <p className="done" role="status">{result}</p>}

      {rows.length > 0 && (
        <>
          <p className="hint">{rows.length} lines read. Fix anything that looks wrong. Prices the AI couldn’t read are empty.</p>
          <ul className="draft">
            {rows.map((r) => {
              const missing = r.include && (r.price.trim() === '' || r.vegetarian === '' || !r.name.trim())
              return (
                <li key={r.key} className={!r.include ? 'off' : missing ? 'missing' : ''}>
                  <label className="keep"><input type="checkbox" checked={r.include} onChange={(e) => update(r.key, { include: e.target.checked })} /> <span className="visually-hidden">Add</span></label>
                  <label className="name"><span className="visually-hidden">Name</span><input value={r.name} maxLength={100} onChange={(e) => update(r.key, { name: e.target.value })} /></label>
                  <label className="price"><span className="visually-hidden">Price in rupees</span>
                    <span className="rupee" aria-hidden="true">₹</span>
                    <input inputMode="decimal" value={r.price} placeholder="price" onChange={(e) => update(r.key, { price: e.target.value.replace(/[^\d.]/g, '') })} />
                  </label>
                  <label className="section"><span className="visually-hidden">Section</span><input value={r.section} maxLength={60} placeholder="Section" onChange={(e) => update(r.key, { section: e.target.value })} /></label>
                  <label className="diet"><span className="visually-hidden">Diet</span>
                    <select value={r.vegetarian} onChange={(e) => update(r.key, { vegetarian: e.target.value as Row['vegetarian'] })}>
                      <option value="">Veg or non-veg?</option>
                      <option value="yes">Veg</option>
                      <option value="no">Non-veg</option>
                    </select>
                  </label>
                  <label className="alcohol"><input type="checkbox" checked={r.alcohol} onChange={(e) => update(r.key, { alcohol: e.target.checked })} /> Alcohol</label>
                  <button type="button" className="quiet" onClick={() => setRows((all) => all.filter((x) => x.key !== r.key))}>Remove</button>
                </li>
              )
            })}
          </ul>
          {incomplete.length > 0 && <p className="hint">{incomplete.length} ticked {incomplete.length === 1 ? 'line needs' : 'lines need'} a name, price and veg or non-veg.</p>}
          <button className="main wide" disabled={saving || reading || chosen.length === 0 || incomplete.length > 0} onClick={add}>
            {saving ? 'Adding…' : `Add ${chosen.length} ${chosen.length === 1 ? 'dish' : 'dishes'} to the menu`}
          </button>
        </>
      )}
    </Sheet>
  )
}
