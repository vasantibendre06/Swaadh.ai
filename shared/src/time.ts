import { useEffect, useMemo, useState } from 'react'

/** The server's current time, redrawn often enough that seconds never lag. Phones with a wrong clock still count down correctly. */
export function useServerNow(serverTime: string | undefined) {
  const offset = useMemo(() => (serverTime ? Date.parse(serverTime) - Date.now() : 0), [serverTime])
  const [, tick] = useState(0)
  useEffect(() => {
    const timer = setInterval(() => tick((count) => count + 1), 250)
    return () => clearInterval(timer)
  }, [])
  return Date.now() + offset
}

/** 754000 becomes "12:34". */
export function minutesAndSeconds(milliseconds: number) {
  const seconds = Math.max(0, Math.ceil(milliseconds / 1000))
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`
}
