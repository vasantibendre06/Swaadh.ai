import { useCallback, useEffect, useRef, useState } from 'react'
import { ApiError } from './api'

/** Loads data and lets the caller reload it. A slow old reply never replaces a newer one. */
export function useData<T>(load: () => Promise<T>) {
  const [data, setData] = useState<T>()
  const [error, setError] = useState<ApiError>()
  const latest = useRef(0)
  const loader = useRef(load)
  loader.current = load

  const reload = useCallback(async () => {
    const mine = ++latest.current
    try {
      const result = await loader.current()
      if (mine === latest.current) {
        setData(result)
        setError(undefined)
      }
    } catch (e) {
      if (mine === latest.current) setError(e instanceof ApiError ? e : new ApiError(0, 'error', String(e)))
    }
  }, [])

  useEffect(() => {
    void reload()
  }, [reload])

  return { data, error, reload }
}

/**
 * Listens for live updates. Each one calls its handler, and so does every new connection,
 * so nothing is missed while a phone was asleep. Returns false while disconnected.
 */
export function useLive(url: string, handlers: Record<string, () => void>) {
  const [connected, setConnected] = useState(true)
  const current = useRef(handlers)
  current.current = handlers

  useEffect(() => {
    let source: EventSource
    let retry: ReturnType<typeof setTimeout> | undefined
    const all = () => Object.values(current.current).forEach((handler) => handler())
    const connect = () => {
      source = new EventSource(url)
      source.onopen = () => {
        setConnected(true)
        all()
      }
      source.onerror = () => {
        setConnected(false)
        if (source.readyState === EventSource.CLOSED) {
          clearTimeout(retry)
          retry = setTimeout(connect, 4000)
        }
      }
      for (const name of Object.keys(current.current)) source.addEventListener(name, () => current.current[name]())
    }
    connect()
    return () => {
      clearTimeout(retry)
      source.close()
    }
  }, [url])

  return connected
}
