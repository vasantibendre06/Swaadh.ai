import { useState } from 'react'
import { messageOf } from '@swaadh/shared'
import type { RatingState } from './types'

/** Stars and a comment once the bill is paid. Thanks the guest once they have rated. */
export function Rating({ rating, onRate }: { rating: RatingState; onRate: (stars: number, comment: string) => Promise<void> }) {
  const [stars, setStars] = useState(0)
  const [comment, setComment] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  if (rating.stars != null) {
    return <section className="order rating"><h2>Thank you for your rating</h2><p className="stars" aria-label={`${rating.stars} out of 5 stars`}>{'★'.repeat(rating.stars)}{'☆'.repeat(5 - rating.stars)}</p></section>
  }
  if (!rating.allowed) return null

  async function send() {
    setBusy(true)
    setError('')
    try {
      await onRate(stars, comment)
    } catch (e) {
      setError(messageOf(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="order rating">
      <h2>How was your visit?</h2>
      <div className="stars" role="radiogroup" aria-label="Your rating">
        {[1, 2, 3, 4, 5].map((n) => (
          <button key={n} role="radio" aria-checked={stars === n} aria-label={`${n} ${n === 1 ? 'star' : 'stars'}`}
            className={n <= stars ? 'on' : ''} onClick={() => setStars(n)}>★</button>
        ))}
      </div>
      <label className="note">
        Anything you’d like to tell us? (optional)
        <textarea rows={2} maxLength={500} value={comment} onChange={(e) => setComment(e.target.value)} />
      </label>
      {error && <p className="error" role="alert">{error}</p>}
      <button className="main wide" disabled={busy || stars === 0} onClick={send}>Send rating</button>
    </section>
  )
}
