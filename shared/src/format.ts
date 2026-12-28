const whole = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 0 })
const exact = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' })

/** Shows paise only when there are some. */
export const money = (paise: number) => (paise % 100 === 0 ? whole : exact).format(paise / 100)

/** "Just now", "4 min ago". */
export const ago = (iso: string, now: number) => {
  const minutes = Math.floor((now - Date.parse(iso)) / 60000)
  return minutes < 1 ? 'Just now' : `${minutes} min ago`
}

/** Where a dish's photo is served. The version makes a new photo a new address. */
export const dishImage = (id: number, version: number) => `/api/dishes/${id}/image?v=${version}`

export const clock = (iso: string) => new Date(iso).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' })

export type Preference = 'LESS_SPICY' | 'LESS_OIL' | 'NO_ONION' | 'LESS_SUGAR' | 'NO_ICE'

export const preferenceLabel: Record<Preference, string> = {
  LESS_SPICY: 'Less spicy',
  LESS_OIL: 'Less oil',
  NO_ONION: 'No onion',
  LESS_SUGAR: 'Less sugar',
  NO_ICE: 'No ice',
}

/** One line such as "Less oil, extra gravy". Empty if the dish is as on the menu. */
export const personalText = (preferences: Preference[], note: string) =>
  [...preferences.map((p) => preferenceLabel[p]), note].filter(Boolean).join(', ')

export type OrderStatus = 'NEW' | 'COOKING' | 'READY' | 'SERVED' | 'CANCELLED'
