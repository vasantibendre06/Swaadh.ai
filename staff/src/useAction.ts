import { useState } from 'react'
import { messageOf } from '@swaadh/shared'

/** Runs one action at a time and keeps its error message. Always reloads afterwards, so the screen shows the truth. */
export function useAction(reload: () => void) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  async function run(work: () => Promise<unknown>) {
    setBusy(true)
    setError('')
    try {
      await work()
      return true
    } catch (e) {
      setError(messageOf(e))
      return false
    } finally {
      reload()
      setBusy(false)
    }
  }
  return { busy, error, run }
}
