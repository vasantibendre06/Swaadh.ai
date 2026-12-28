import { useEffect, useRef, useState } from 'react'
import { dishImage, money } from '@swaadh/shared'
import { DishArt } from './DishArt'
import type { Cart, Category, Dish } from './types'

export const spice = ['Not spicy', 'Mild', 'Medium spicy', 'Hot']

export function DietMark({ vegetarian }: { vegetarian: boolean }) {
  const label = vegetarian ? 'Vegetarian' : 'Non-vegetarian'
  return <span className={vegetarian ? 'diet veg' : 'diet'} role="img" aria-label={label} title={label} />
}

export function Menu({ menu, cart, onPick }: { menu: Category[]; cart: Cart; onPick: (dish: Dish) => void }) {
  const [query, setQuery] = useState('')
  const [vegOnly, setVegOnly] = useState(false)
  const [active, setActive] = useState<number>()
  const bar = useRef<HTMLElement>(null)
  const inCart = (dish: Dish) => cart.lines.filter((line) => line.dishId === dish.id).reduce((sum, line) => sum + line.quantity, 0)
  const words = query.trim().toLowerCase().split(/\s+/).filter(Boolean)
  const matches = (dish: Dish) => (!vegOnly || dish.vegetarian) && words.every((word) =>
    [dish.name, dish.taste, dish.description, ...dish.ingredients].some((text) => text.toLowerCase().includes(word)))
  const shown = menu.map((category) => ({ ...category, dishes: category.dishes.filter(matches) })).filter((category) => category.dishes.length)

  // Highlight the section being read, and keep its button in view in the bar.
  useEffect(() => {
    const sections = shown.map((category) => document.getElementById(`section-${category.id}`)).filter((el): el is HTMLElement => !!el)
    const observer = new IntersectionObserver((entries) => {
      const top = entries.filter((entry) => entry.isIntersecting).sort((a, b) => a.boundingClientRect.top - b.boundingClientRect.top)[0]
      if (top) setActive(Number(top.target.id.replace('section-', '')))
    }, { rootMargin: '-72px 0px -60% 0px' })
    sections.forEach((section) => observer.observe(section))
    return () => observer.disconnect()
  }, [shown.map((category) => category.id).join()])
  useEffect(() => {
    const chip = bar.current?.querySelector<HTMLElement>('[aria-current]')
    if (chip && bar.current) bar.current.scrollTo({ left: chip.offsetLeft - 16, behavior: 'smooth' })
  }, [active])

  return (
    <>
      <div className="finder">
        <label className="search">
          <span className="visually-hidden">Search the menu</span>
          <input type="search" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search the menu" enterKeyHint="search" />
        </label>
        <label className={vegOnly ? 'veg-only on' : 'veg-only'}>
          <input type="checkbox" checked={vegOnly} onChange={(e) => setVegOnly(e.target.checked)} />
          <DietMark vegetarian /> Veg only
        </label>
      </div>
      {shown.length > 0 && (
        <nav className="categories" aria-label="Menu sections" ref={bar}>
          {shown.map((category) => (
            <a key={category.id} href={`#section-${category.id}`} aria-current={active === category.id ? 'location' : undefined}>{category.name}</a>
          ))}
        </nav>
      )}
      {shown.length === 0 && (
        <div className="empty">
          <p>No dishes match{query.trim() && ` “${query.trim()}”`}{vegOnly && ' in vegetarian'}.</p>
          <button onClick={() => { setQuery(''); setVegOnly(false) }}>Show the whole menu</button>
        </div>
      )}
      {shown.map((category) => (
        <section key={category.id} id={`section-${category.id}`} className="category">
          <h2>{category.name}</h2>
          <ul>
            {category.dishes.map((dish) => (
              <li key={dish.id} className={dish.available ? 'dish' : 'dish sold-out'}>
                <button className="has-image" onClick={() => onPick(dish)}>
                  {dish.imageVersion
                    ? <img className="dish-photo" src={dishImage(dish.id, dish.imageVersion)} alt="" width={96} height={96} loading="lazy" decoding="async" />
                    : <DishArt dish={dish} section={category.name} className="dish-photo" />}
                  <span className="dish-name"><DietMark vegetarian={dish.vegetarian} />{dish.name}</span>
                  <span className="dish-price money">{money(dish.pricePaise)}</span>
                  <span className="dish-taste">{dish.taste}</span>
                  <span className="dish-facts">
                    {dish.spiceLevel > 0 && <span className={`heat heat-${dish.spiceLevel}`}>{spice[dish.spiceLevel]}</span>}
                    <span>{dish.allergens.length ? `Contains ${dish.allergens.join(', ')}` : 'No allergens recorded'}</span>
                  </span>
                  <span className={inCart(dish) && dish.available ? 'dish-action added' : 'dish-action'}>
                    {!dish.available ? 'Sold out' : inCart(dish) ? `${inCart(dish)} in cart` : 'Add'}
                  </span>
                </button>
              </li>
            ))}
          </ul>
        </section>
      ))}
    </>
  )
}
