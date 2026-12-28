import type { OrderStatus, Preference } from '@swaadh/shared'

export type Request = { id: number; kind: 'CHANGE' | 'CANCEL'; quantity: number; preferences: Preference[]; note: string }
export type Line = {
  id: number; name: string; quantity: number; preferences: Preference[]; note: string; cancelled: boolean; request: Request | null
}
export type Ticket = {
  id: number; table: number; status: OrderStatus; placedAt: string; dueAt: string | null; readyAt: string | null
  suggestedMinutes: number
  /** Set when staff sent it after a problem with a served dish. Cook it first. */
  reason: 'RETURN' | 'REMAKE' | 'EXCHANGE' | null
  items: Line[]
}
export type Board = { serverTime: string; tickets: Ticket[] }
export type Category = { id: number; name: string; dishes: { id: number; name: string; available: boolean }[] }
