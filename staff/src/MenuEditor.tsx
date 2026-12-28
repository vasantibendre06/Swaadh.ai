import { useState, type FormEvent } from 'react'
import { api, ApiError, dishImage, messageOf, money, preferenceLabel, Sheet, type Preference } from '@swaadh/shared'
import { MenuImport } from './MenuImport'
import { useAction } from './useAction'
import type { Category, Dish } from './types'

export function MenuEditor({ menu, owner, reload }: { menu: Category[]; owner: boolean; reload: () => void }) {
  const [editing, setEditing] = useState<{ dish?: Dish; categoryId: number }>()
  const [reading, setReading] = useState(false)
  const [section, setSection] = useState('')
  const action = useAction(reload)
  return (
    <>
      <p className="hint">{owner ? 'Add and edit dishes and drinks. Changes reach guests at once. Bills already ordered keep their old prices.' : 'Switch dishes off when they run out. Only the owner can edit dishes and prices.'}</p>
      {owner && (
        <div className="menu-tools">
          <button className="main" onClick={() => setReading(true)}>Read a printed menu</button>
          <form className="inline-form" onSubmit={(e) => {
            e.preventDefault()
            void action.run(() => api('POST', '/api/staff/owner/categories', { name: section })).then((ok) => ok && setSection(''))
          }}>
            <label>New section<input value={section} maxLength={60} placeholder="for example Drinks" onChange={(e) => setSection(e.target.value)} /></label>
            <button disabled={action.busy || !section.trim()}>Add section</button>
          </form>
        </div>
      )}
      {action.error && <p className="error" role="alert">{action.error}</p>}
      {owner && (() => {
        const all = menu.flatMap((category) => category.dishes)
        const missing = all.filter((dish) => !dish.imageVersion).length
        return missing > 0 && (
          <p className="photo-nudge">
            <strong>{missing} of {all.length} {all.length === 1 ? 'dish has' : 'dishes have'} no photo yet.</strong> Guests see a simple
            drawing until you add one. Tap <em>Add photo</em> next to a dish to take a picture or choose one.
          </p>
        )
      })()}
      {menu.length === 0 && (
        <div className="empty">
          <p>{owner ? 'Your menu is empty. Read your printed menu with a photo, or add a section and then dishes by hand.' : 'The owner hasn’t added a menu yet.'}</p>
        </div>
      )}
      {menu.map((category) => (
        <section key={category.id} className="menu-section">
          <div className="menu-head">
            <h2>{category.name}</h2>
            {owner && <button onClick={() => setEditing({ categoryId: category.id })}>Add dish</button>}
          </div>
          <ul>
            {category.dishes.map((dish) => (
              <li key={dish.id} className={(dish.available ? '' : 'out') + (owner ? ' with-photo' : '')}>
                {owner && <QuickPhoto dish={dish} reload={reload} />}
                <div>
                  <strong>{dish.name}</strong>
                  <span className="hint">{money(dish.pricePaise)}, {dish.prepMinutes} min{dish.allergens.length ? `, contains ${dish.allergens.join(', ')}` : ''}</span>
                </div>
                <label className="switch">
                  <span>{dish.available ? 'Available' : 'Sold out'}</span>
                  <input type="checkbox" role="switch" checked={dish.available} disabled={action.busy}
                    onChange={(e) => action.run(() => api('POST', `/api/staff/dishes/${dish.id}/availability`, { available: e.target.checked }))} />
                </label>
                {owner && <button onClick={() => setEditing({ dish, categoryId: category.id })}>Edit</button>}
              </li>
            ))}
          </ul>
        </section>
      ))}
      {reading && <MenuImport onClose={() => setReading(false)} reload={reload} />}
      {editing && <DishForm menu={menu} dish={editing.dish} categoryId={editing.categoryId} reload={reload} onClose={() => setEditing(undefined)} />}
    </>
  )
}

const allPreferences = Object.keys(preferenceLabel) as Preference[]
const lines = (text: string) => text.split(/[,\n]/).map((s) => s.trim()).filter(Boolean)

function DishForm({ menu, dish, categoryId, reload, onClose }: { menu: Category[]; dish?: Dish; categoryId: number; reload: () => void; onClose: () => void }) {
  const [form, setForm] = useState({
    categoryId, name: dish?.name ?? '', description: dish?.description ?? '', taste: dish?.taste ?? '',
    price: dish ? String(dish.pricePaise / 100) : '', prepMinutes: String(dish?.prepMinutes ?? 15),
    spiceLevel: dish?.spiceLevel ?? 0, vegetarian: dish?.vegetarian ?? true, alcohol: dish?.alcohol ?? false,
    available: dish?.available ?? true, ingredients: dish?.ingredients.join(', ') ?? '', allergens: dish?.allergens.join(', ') ?? '',
    preferences: dish?.preferences ?? [] as Preference[],
  })
  const set = (changes: Partial<typeof form>) => setForm({ ...form, ...changes })
  const action = useAction(reload)

  async function save(e: FormEvent) {
    e.preventDefault()
    const body = {
      ...form, price: form.price.trim(), prepMinutes: Number(form.prepMinutes),
      ingredients: lines(form.ingredients), allergens: lines(form.allergens),
    }
    const ok = await action.run(() => dish ? api('PUT', `/api/staff/owner/dishes/${dish.id}`, body) : api('POST', '/api/staff/owner/dishes', body))
    if (ok) onClose()
  }

  return (
    <Sheet title={dish ? `Edit ${dish.name}` : 'Add a dish'} onClose={onClose}>
      {dish ? <Photo dish={dish} reload={reload} /> : <p className="hint">You can add a photo once the dish is saved.</p>}
      <form className="dish-form" onSubmit={save}>
        <label>Section
          <select value={form.categoryId} onChange={(e) => set({ categoryId: Number(e.target.value) })}>
            {menu.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
          </select>
        </label>
        <label>Name <input required maxLength={100} value={form.name} onChange={(e) => set({ name: e.target.value })} /></label>
        <label>Description <textarea required rows={2} maxLength={500} value={form.description} onChange={(e) => set({ description: e.target.value })} /></label>
        <label>Taste, in a few words <input required maxLength={200} value={form.taste} onChange={(e) => set({ taste: e.target.value })} /></label>
        <div className="pair">
          <label>Price in rupees <input required inputMode="decimal" value={form.price} onChange={(e) => set({ price: e.target.value })} /></label>
          <label>Prep time, minutes <input required inputMode="numeric" value={form.prepMinutes} onChange={(e) => set({ prepMinutes: e.target.value })} /></label>
        </div>
        <label>Ingredients, separated by commas <textarea required rows={2} value={form.ingredients} onChange={(e) => set({ ingredients: e.target.value })} /></label>
        <label>Allergens, separated by commas. Leave empty if none. <input value={form.allergens} onChange={(e) => set({ allergens: e.target.value })} /></label>
        <p className="warning">Guests and the AI waiter repeat exactly what you write here, so check allergens carefully.</p>
        <fieldset className="row">
          <legend>Spice level</legend>
          {['None', 'Mild', 'Medium', 'Hot'].map((label, level) => (
            <label key={level}><input type="radio" name="spice" checked={form.spiceLevel === level} onChange={() => set({ spiceLevel: level })} /> {label}</label>
          ))}
        </fieldset>
        <fieldset className="row">
          <legend>Guests can ask for</legend>
          {allPreferences.map((p) => (
            <label key={p}><input type="checkbox" checked={form.preferences.includes(p)}
              onChange={(e) => set({ preferences: e.target.checked ? [...form.preferences, p] : form.preferences.filter((x) => x !== p) })} /> {preferenceLabel[p]}</label>
          ))}
        </fieldset>
        <fieldset className="row">
          <legend>About this dish</legend>
          <label><input type="checkbox" checked={form.vegetarian} onChange={(e) => set({ vegetarian: e.target.checked })} /> Vegetarian</label>
          <label><input type="checkbox" checked={form.alcohol} onChange={(e) => set({ alcohol: e.target.checked })} /> Contains alcohol (ID check)</label>
          <label><input type="checkbox" checked={form.available} onChange={(e) => set({ available: e.target.checked })} /> Available now</label>
        </fieldset>
        {action.error && <p className="error" role="alert">{action.error}</p>}
        <button className="main wide" disabled={action.busy}>{dish ? 'Save changes' : 'Add to menu'}</button>
      </form>
    </Sheet>
  )
}

/** Sends a photo for a dish: shrunk on the phone first, so it uploads quickly. Returns the new image version. */
async function uploadPhoto(dishId: number, file: File): Promise<number> {
  const body = await shrink(file)
  const response = await fetch(`/api/staff/owner/dishes/${dishId}/image`, { method: 'PUT', headers: { 'Content-Type': 'image/jpeg' }, body })
  const data = await response.json().catch(() => ({}))
  if (!response.ok) throw new ApiError(response.status, data.code ?? 'error', data.message ?? 'The photo couldn’t be saved.')
  return data.imageVersion
}

/** The dish's photo in the menu list, which is also the button to add or change it. */
function QuickPhoto({ dish, reload }: { dish: Dish; reload: () => void }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  return (
    <label className={dish.imageVersion ? 'quick-photo' : 'quick-photo empty-photo'} title={error || undefined}>
      {dish.imageVersion
        ? <img src={dishImage(dish.id, dish.imageVersion)} alt="" width={56} height={56} loading="lazy" />
        : <span aria-hidden="true">+</span>}
      <span className={dish.imageVersion ? 'visually-hidden' : 'quick-label'}>
        {busy ? 'Saving…' : error ? 'Try again' : dish.imageVersion ? `Change photo of ${dish.name}` : 'Add photo'}
      </span>
      {dish.imageVersion ? null : <span className="visually-hidden"> of {dish.name}</span>}
      <input type="file" accept="image/*" disabled={busy} onChange={async (e) => {
        const file = e.target.files?.[0]
        e.target.value = ''
        if (!file) return
        setBusy(true)
        setError('')
        try { await uploadPhoto(dish.id, file); reload() } catch (err) { setError(messageOf(err)) } finally { setBusy(false) }
      }} />
    </label>
  )
}

/** Shrinks a photo to at most `size` pixels across and turns it into a JPEG, so phone photos upload quickly. */
export async function shrink(file: File, size = 1200, quality = 0.85): Promise<Blob> {
  let bitmap: ImageBitmap
  try {
    bitmap = await createImageBitmap(file)
  } catch {
    throw new Error('That file can’t be opened as a photo. Please use a JPEG or PNG.')
  }
  const scale = Math.min(1, size / Math.max(bitmap.width, bitmap.height))
  const canvas = document.createElement('canvas')
  canvas.width = Math.round(bitmap.width * scale)
  canvas.height = Math.round(bitmap.height * scale)
  canvas.getContext('2d')!.drawImage(bitmap, 0, 0, canvas.width, canvas.height)
  bitmap.close()
  return new Promise((resolve, reject) => canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error('The photo couldn’t be prepared.'))), 'image/jpeg', quality))
}

function Photo({ dish, reload }: { dish: Dish; reload: () => void }) {
  const [version, setVersion] = useState(dish.imageVersion)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const url = `/api/staff/owner/dishes/${dish.id}/image`

  async function upload(file: File | undefined) {
    if (!file) return
    setBusy(true)
    setError('')
    try {
      setVersion(await uploadPhoto(dish.id, file))
      reload()
    } catch (e) {
      setError(messageOf(e))
    } finally {
      setBusy(false)
    }
  }

  async function remove() {
    setBusy(true)
    setError('')
    try {
      await api('DELETE', url)
      setVersion(null)
      reload()
    } catch (e) {
      setError(messageOf(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="photo-field">
      {version ? <img src={dishImage(dish.id, version)} alt={`Photo of ${dish.name}`} width={120} height={120} />
        : <div className="no-photo" aria-hidden="true">No photo</div>}
      <div>
        <label className="button">
          {busy ? 'Saving…' : version ? 'Change photo' : 'Add photo'}
          <input type="file" accept="image/jpeg,image/png,image/webp,image/*" disabled={busy}
            onChange={(e) => { void upload(e.target.files?.[0]); e.target.value = '' }} />
        </label>
        {version && <button type="button" className="quiet" disabled={busy} onClick={remove}>Remove photo</button>}
        <p className="hint">Guests see it on the menu. A square photo of the plate works best.</p>
        {error && <p className="error" role="alert">{error}</p>}
      </div>
    </div>
  )
}
