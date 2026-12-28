import type { OrderStatus, Preference } from '@swaadh/shared'

export type Dish = {
  id: number; name: string; description: string; taste: string; pricePaise: number; vegetarian: boolean
  spiceLevel: number; ingredients: string[]; allergens: string[]; preferences: Preference[]
  prepMinutes: number; alcohol: boolean; available: boolean
  /** Set when the dish has a photo. */
  imageVersion: number | null
  /** Who took the photo and its license, when it isn't the restaurant's own. */
  imageCredit: string | null
}
export type Category = { id: number; name: string; dishes: Dish[] }
export type Bill = { subtotalPaise: number; taxPaise: number; totalPaise: number }
export type CartLine = {
  id: number; dishId: number; name: string; unitPricePaise: number; quantity: number
  preferences: Preference[]; note: string; addedBy: number; available: boolean
}
export type Cart = { version: number; lines: CartLine[]; bill: Bill }
export type OrderLine = {
  id: number; dishId: number; name: string; unitPricePaise: number; quantity: number
  preferences: Preference[]; note: string; status: 'ACTIVE' | 'CANCELLED' | 'RETURNED'
  /** The latest change or cancel request for this dish. */
  request: 'PENDING' | 'ACCEPTED' | 'DECLINED' | 'EXPIRED' | null
  /** The latest return, remake or exchange request, after serving. */
  afterService: AfterService | null
}
export type ReturnKind = 'RETURN' | 'REMAKE' | 'EXCHANGE'
export type AfterService = { kind: ReturnKind; status: 'OPEN' | 'APPROVED' | 'DECLINED'; quantity: number; reply: string }
export type Order = {
  id: number; status: OrderStatus; placedAt: string; dueAt: string | null
  /** Set when staff sent this order as a remake or an exchange. */
  reason: ReturnKind | null; items: OrderLine[]
}
export type Complaint = { id: number; text: string; status: 'OPEN' | 'RESOLVED'; reply: string; createdAt: string }
/** allowed: the bill is paid and this phone hasn't rated yet. */
export type RatingState = { allowed: boolean; stars: number | null }

export type HelpKind = 'WATER' | 'REFILL' | 'CALL_STAFF' | 'BILL'
export type HelpRequest = { id: number; kind: HelpKind; status: 'OPEN' | 'ON_THE_WAY' | 'DONE'; reply: string; createdAt: string }
export type JoinedTable = {
  restaurant: string; table: number; open: true; guest: number; cart: Cart; orders: Order[]; bill: Bill
  paidPaise: number; duePaise: number; requests: HelpRequest[]; complaints: Complaint[]; rating: RatingState
  serverTime: string
}
/** A visit staff closed in the last few hours, shown to a phone that was at it. */
export type PastVisit = { items: { name: string; quantity: number; totalPaise: number }[]; bill: Bill; paidPaise: number; rating: RatingState }
/** What the server shows a phone that hasn't joined the current visit. */
export type OtherTable = { restaurant: string; table: number; open: boolean; guest: null; pastVisit: PastVisit | null }
export type TableState = JoinedTable | OtherTable
