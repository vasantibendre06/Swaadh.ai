import { useState } from 'react'
import { messageOf, money, Sheet, type Preference, dishImage } from '@swaadh/shared'
import { DietMark, spice } from './Menu'
import { Personalise } from './Personalise'
import { Stepper } from './Stepper'
import { DishArt } from './DishArt'
import type { Dish } from './types'

export function DishSheet({ dish, section, onClose, onAdd }: {
  dish: Dish; section: string; onClose: () => void; onAdd: (quantity: number, preferences: Preference[], note: string) => Promise<void>
}) {
  const [quantity, setQuantity] = useState(1)
  const [chosen, setChosen] = useState<Preference[]>([])
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function add() {
    setBusy(true)
    setError('')
    try {
      await onAdd(quantity, chosen, note)
    } catch (e) {
      setError(messageOf(e))
      setBusy(false)
    }
  }

  return (
    <Sheet title={dish.name} onClose={onClose}>
      {dish.imageVersion
        ? (
          <figure className="hero-figure">
            <img className="hero" src={dishImage(dish.id, dish.imageVersion)} alt={dish.name} width={560} height={350} />
            {dish.imageCredit && <figcaption className="credit">Photo: {dish.imageCredit}</figcaption>}
          </figure>
        )
        : <DishArt dish={dish} section={section} className="hero art" />}
      <p>{dish.description}</p>
      <dl className="facts">
        <div><dt>Diet</dt><dd><DietMark vegetarian={dish.vegetarian} />{dish.vegetarian ? 'Vegetarian' : 'Non-vegetarian'}</dd></div>
        <div><dt>Taste</dt><dd>{dish.taste}</dd></div>
        <div><dt>Spice</dt><dd>{spice[dish.spiceLevel]}</dd></div>
        <div><dt>Ingredients</dt><dd>{dish.ingredients.join(', ')}</dd></div>
        <div><dt>Allergens</dt><dd>{dish.allergens.length ? <strong>{dish.allergens.join(', ')}</strong> : 'None recorded'}. If you have an allergy, please tell staff before ordering.</dd></div>
      </dl>
      {dish.available ? (
        <>
          <Personalise offered={dish.preferences} chosen={chosen} onChosen={setChosen} note={note} onNote={setNote} />
          {error && <p className="error" role="alert">{error}</p>}
          <div className="sheet-actions">
            <Stepper value={quantity} min={1} onChange={setQuantity} label={dish.name} />
            <button className="main" disabled={busy} onClick={add}>
              Add to cart <span className="money">{money(dish.pricePaise * quantity)}</span>
            </button>
          </div>
        </>
      ) : <p className="error">Sold out for now.</p>}
    </Sheet>
  )
}
