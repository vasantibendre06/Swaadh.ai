import type { Dish } from './types'

type Kind = 'tea' | 'glass' | 'beer' | 'wine' | 'bread' | 'rice' | 'curry' | 'grill' | 'sweet' | 'soup' | 'salad' | 'plate'

const rules: [Kind, RegExp][] = [
  ['beer', /\b(beer|lager|ale|stout|pint)\b/],
  ['wine', /\b(wine|cocktail|martini|mocktail|sangria|whisky|whiskey|rum|vodka|gin|champagne)\b/],
  ['tea', /\b(chai|tea|coffee|espresso|cappuccino|latte|kaapi|kahwa|americano|mocha|hot chocolate)\b/],
  ['glass', /\b(lassi|juice|shake|smoothie|soda|lime|nimbu|mojito|cooler|water|cola|drink|beverage|buttermilk|chaas|sharbat|jaljeera|milk)\b/],
  ['sweet', /\b(gulab|jamun|kulfi|ice cream|halwa|kheer|rasmalai|rasgulla|jalebi|dessert|sweet|cake|brownie|pastry|ladoo|barfi|payasam|phirni|shrikhand)\b/],
  ['bread', /\b(naan|roti|paratha|kulcha|chapati|phulka|bhatura|puri|bread|pav|bun|toast|sandwich)\b/],
  ['rice', /\b(rice|biryani|pulao|pulav|khichdi|fried rice|noodles?)\b/],
  ['grill', /\b(tikka|kebab|kabab|tandoori|seekh|grill|grilled|skewer|wings)\b/],
  ['soup', /\b(soup|shorba|rasam)\b/],
  ['salad', /\b(salad|raita|chaat|sprouts)\b/],
  ['curry', /\b(curry|dal|daal|masala|makhani|korma|paneer|chicken|mutton|gravy|sabzi|kadai|kadhai|chole|rajma|sambar|thali|bowl)\b/],
]

function kindOf(dish: Dish, section: string): Kind {
  if (dish.alcohol) return /beer|lager|ale/i.test(dish.name) ? 'beer' : 'wine'
  for (const text of [dish.name, section]) {
    const lower = text.toLowerCase()
    const hit = rules.find(([, pattern]) => pattern.test(lower))
    if (hit) return hit[0]
  }
  return 'plate'
}

const drawings: Record<Kind, string> = {
  tea: 'M5 10h11v4a5 5 0 0 1-5 5h-1a5 5 0 0 1-5-5v-4Zm11 1h1.5a2 2 0 0 1 0 4H16M8 3c0 1.2 1 1.2 1 2.4S8 6.6 8 7.8M12 3c0 1.2 1 1.2 1 2.4S12 6.6 12 7.8M4 21h14',
  glass: 'M6 6h12l-1.5 14a1 1 0 0 1-1 1h-7a1 1 0 0 1-1-1L6 6Zm.6 5h10.8M14 6l2-4h3',
  beer: 'M6 8h9v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V8Zm9 3h2a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-2M6 8a2.5 2.5 0 0 1 2.4-3.2A3 3 0 0 1 13.6 5 2.2 2.2 0 0 1 15 8M9 12v6M12 12v6',
  wine: 'M7 3h10l-.6 5a4.4 4.4 0 0 1-8.8 0L7 3Zm5 9.5V20m-4 1h8M7.4 6h9.2',
  bread: 'M3 13c0-4 4-7 9-7s9 3 9 7-4 6-9 6-9-2-9-6Zm5-2.5h.01M12 9.5h.01M15.5 11h.01M9.5 14.5h.01M14 15h.01',
  rice: 'M3 12h18a9 9 0 0 1-18 0Zm2.5 0a6.5 4.5 0 0 1 13 0M9 8.5h.01M12 7.2h.01M15 8.5h.01M10.5 10h.01M13.5 10h.01',
  curry: 'M3 12h18a9 9 0 0 1-18 0Zm5-4c0-1.2 1-1.2 1-2.4S8 4.4 8 3.2M12 8c0-1.2 1-1.2 1-2.4S12 4.4 12 3.2M16 8c0-1.2 1-1.2 1-2.4S16 4.4 16 3.2',
  grill: 'M4 20 20 4M7.5 13.5l3 3 2-2-3-3-2 2Zm4-4 3 3 2-2-3-3-2 2Zm4-4 2 2',
  sweet: 'M5 12h14l-1.6 7.2a1 1 0 0 1-1 .8H7.6a1 1 0 0 1-1-.8L5 12Zm2.5 0a4.5 4.5 0 0 1 9 0M12 4.5V6',
  soup: 'M3 11h18a9 9 0 0 1-18 0Zm13-2 5-6M8 7c0-1.2 1-1.2 1-2.4M12 7c0-1.2 1-1.2 1-2.4',
  salad: 'M3 12h18a9 9 0 0 1-18 0Zm4 0c0-3 2-5 4-5m2 5c0-2.5 1.5-4.5 4-4.5M10 12c.5-2 2-3 3.5-3',
  plate: 'M12 5a7 7 0 1 1 0 14 7 7 0 0 1 0-14Zm0 3.5a3.5 3.5 0 1 1 0 7 3.5 3.5 0 0 1 0-7ZM2 4v5a1.5 1.5 0 0 0 3 0V4M3.5 9v11M22 4c-1.5 0-2.5 2-2.5 5h2.5v11',
}

const tints: Record<Kind, [string, string]> = {
  tea: ['#f6ebe1', '#8a5a35'], glass: ['#fdf1d8', '#a8701a'], beer: ['#fcefcf', '#9a6b10'], wine: ['#f6e4ec', '#7b1645'],
  bread: ['#f8ecdc', '#9a6a33'], rice: ['#f1f1e6', '#6f6b3f'], curry: ['#fbe7dc', '#a64b24'], grill: ['#f9e3dc', '#9c3b22'],
  sweet: ['#f8e6ef', '#9c3a67'], soup: ['#fbecd9', '#a35b1d'], salad: ['#e6f3e8', '#2f7a46'], plate: ['#efe9f1', '#6a5874'],
}

/** A drawing for a dish that has no photo yet, chosen from its name and section. It is clearly a drawing, not a photo. */
export function DishArt({ dish, section, className }: { dish: Dish; section: string; className: string }) {
  const kind = kindOf(dish, section)
  const [background, ink] = tints[kind]
  return (
    <span className={className + ' dish-art'} style={{ background, color: ink }} aria-hidden="true">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={1.5} strokeLinecap="round" strokeLinejoin="round">
        <path d={drawings[kind]} />
      </svg>
    </span>
  )
}
