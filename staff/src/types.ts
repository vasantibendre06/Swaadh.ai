import type { OrderStatus, Preference } from '@swaadh/shared'

export type Table = {
  id: number; number: number; open: boolean; openedAt: string | null; phones: number; orders: number
  totalPaise: number; duePaise: number; requests: number; ready: number; guestUrl: string
}
export type Bill = { subtotalPaise: number; taxPaise: number; totalPaise: number }
export type Method = 'CASH' | 'CARD' | 'UPI'
export type Detail = {
  id: number; number: number; openedAt: string; phones: number; bill: Bill; paidPaise: number; duePaise: number
  orders: { id: number; status: OrderStatus; placedAt: string; items: { name: string; quantity: number; unitPricePaise: number; preferences: Preference[]; note: string; cancelled: boolean }[] }[]
  payments: { kind: 'PAYMENT' | 'REFUND'; method: Method; amountPaise: number; recordedAt: string }[]
}
export type HelpRequest = {
  id: number; table: number; guest: number; kind: 'WATER' | 'REFILL' | 'CALL_STAFF' | 'BILL'
  status: 'OPEN' | 'ON_THE_WAY'; note: string; reply: string; createdAt: string
}
export type ToServe = {
  id: number; table: number; readyAt: string; alcohol: boolean
  items: { name: string; quantity: number; preferences: Preference[]; note: string; alcohol: boolean }[]
}
export type Dish = {
  id: number; name: string; description: string; taste: string; pricePaise: number; vegetarian: boolean; spiceLevel: number
  ingredients: string[]; allergens: string[]; preferences: Preference[]; prepMinutes: number; alcohol: boolean; available: boolean
  imageVersion: number | null
}
export type Category = { id: number; name: string; dishes: Dish[] }
export type ReturnKind = 'RETURN' | 'REMAKE' | 'EXCHANGE'
/** A guest's problem with a served dish, waiting for staff to decide. */
export type ReturnRequest = {
  id: number; table: number; guest: number; kind: ReturnKind; quantity: number; dish: string; unitPricePaise: number
  exchangeFor: string | null; exchangePricePaise: number | null; reason: string; createdAt: string
}
export type Complaint = { id: number; table: number; guest: number; text: string; reply: string; createdAt: string }
