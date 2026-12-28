import { useCallback, useEffect, useRef, useState } from 'react'

/** A two-note bell made in the browser. Browsers keep it silent until someone has tapped the page. */
export function useChime() {
  const context = useRef<AudioContext>(null)
  const [on, setOn] = useState(false)

  const start = useCallback(async () => {
    context.current ??= new AudioContext()
    await context.current.resume()
    setOn(context.current.state === 'running')
  }, [])

  const ring = useCallback(() => {
    const audio = context.current
    if (audio?.state !== 'running') return
    for (const [index, pitch] of [880, 1175, 880, 1175].entries()) {
      const at = audio.currentTime + index * 0.22
      const note = audio.createOscillator()
      const volume = audio.createGain()
      note.type = 'triangle'
      note.frequency.value = pitch
      volume.gain.setValueAtTime(0.7, at)
      volume.gain.exponentialRampToValueAtTime(0.001, at + 0.6)
      note.connect(volume).connect(audio.destination)
      note.start(at)
      note.stop(at + 0.6)
    }
  }, [])

  // Any tap on the screen is enough to allow sound.
  useEffect(() => {
    const allow = () => void start()
    if (navigator.userActivation?.hasBeenActive) allow()
    addEventListener('pointerdown', allow)
    addEventListener('keydown', allow)
    return () => {
      removeEventListener('pointerdown', allow)
      removeEventListener('keydown', allow)
      void context.current?.close()
      context.current = null
    }
  }, [start])

  return { on, start, ring }
}
