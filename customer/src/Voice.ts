import { useEffect, useRef, useState } from 'react'

/** The languages the waiter offers, each in its own name. The codes match the server's list. */
export const LANGUAGES: { code: string; name: string }[] = [
  { code: 'en-IN', name: 'English' },
  { code: 'hi-IN', name: 'हिन्दी' },
  { code: 'mr-IN', name: 'मराठी' },
  { code: 'gu-IN', name: 'ગુજરાતી' },
  { code: 'te-IN', name: 'తెలుగు' },
  { code: 'ta-IN', name: 'தமிழ்' },
  { code: 'kn-IN', name: 'ಕನ್ನಡ' },
  { code: 'ml-IN', name: 'മലയാളം' },
  { code: 'bn-IN', name: 'বাংলা' },
  { code: 'pa-IN', name: 'ਪੰਜਾਬੀ' },
  { code: 'ur-IN', name: 'اردو' },
  { code: 'fr-FR', name: 'Français' },
  { code: 'de-DE', name: 'Deutsch' },
  { code: 'es-ES', name: 'Español' },
  { code: 'it-IT', name: 'Italiano' },
  { code: 'ar-SA', name: 'العربية' },
  { code: 'zh-CN', name: '中文' },
  { code: 'ja-JP', name: '日本語' },
  { code: 'ru-RU', name: 'Русский' },
]

const KEY = 'swaadh.language'

/** The guest's last choice, else the phone's own language if it is on the list, else English. */
export function useLanguage() {
  const [language, setLanguage] = useState(() => {
    const saved = localStorage.getItem(KEY)
    if (saved && LANGUAGES.some((l) => l.code === saved)) return saved
    const phone = navigator.languages.map((l) => l.toLowerCase())
    const match = phone.map((p) => LANGUAGES.find((l) => l.code.toLowerCase() === p || l.code.slice(0, 2) === p.slice(0, 2))).find(Boolean)
    return match?.code ?? 'en-IN'
  })
  return [language, (code: string) => { localStorage.setItem(KEY, code); setLanguage(code) }] as const
}

type Recognition = {
  lang: string; interimResults: boolean; continuous: boolean; maxAlternatives: number
  onresult: ((e: { results: ArrayLike<ArrayLike<{ transcript: string }> & { isFinal: boolean }> }) => void) | null
  onerror: ((e: { error: string }) => void) | null
  onend: (() => void) | null
  start(): void; stop(): void; abort(): void
}
type RecognitionClass = new () => Recognition
const Recognizer = (window as unknown as { SpeechRecognition?: RecognitionClass; webkitSpeechRecognition?: RecognitionClass })
const SpeechRecognitionClass = Recognizer.SpeechRecognition ?? Recognizer.webkitSpeechRecognition

/** Why the mic can't be used here, or null if it can. */
export function micProblem(): string | null {
  const agent = navigator.userAgent
  if (!window.isSecureContext) {
    return 'The mic only works on the secure (https) link. Scan the table’s QR code again, or type instead.'
  }
  if (/FBAN|FBAV|Instagram|Line\/|; wv\)|GSA\//.test(agent)) {
    return 'The mic doesn’t work inside this app. Open this page in Chrome or Safari, or type instead.'
  }
  if (/Firefox\//.test(agent)) return 'Firefox can’t turn speech into text. Open this page in Chrome or Safari, or type instead.'
  if (!SpeechRecognitionClass) return 'This browser can’t turn speech into text. Open this page in Chrome or Safari, or type instead.'
  return null
}

const errors: Record<string, string> = {
  'not-allowed': 'The mic is blocked. Allow the microphone for this page in your browser settings.',
  'service-not-allowed': 'The mic is blocked. Allow the microphone for this page in your browser settings.',
  'no-speech': 'I didn’t hear anything. Check the language next to the box, tap Speak and talk.',
  'audio-capture': 'No microphone was found.',
  'network': 'Listening needs an internet connection. Please type instead.',
  'language-not-supported': 'This phone can’t listen in that language yet. Please type instead.',
}

/** Android's Chrome repeats earlier words in continuous mode, so there each sentence is its own short session. */
const SHORT_SESSIONS = /Android/i.test(navigator.userAgent)

/**
 * Turns speech into text using the browser's own speech recognition, which is free. Chrome sends the sound to
 * Google to do this, and Safari to Apple; the restaurant's system never receives the recording.
 *
 * Listening goes on through pauses until the guest taps Stop: whenever the browser ends a session by itself (after
 * a pause, a silence or a time limit), a new one starts and the words are added to what was already heard.
 * onText gets everything heard so far; final is true once, when the guest has tapped Stop.
 */
export function useDictation(language: string, onText: (text: string, final: boolean) => void) {
  const [listening, setListening] = useState(false)
  const [error, setError] = useState('')
  const current = useRef<Recognition>(null)
  const wanted = useRef(false)
  const heard = useRef('')
  const latest = useRef(onText)
  latest.current = onText
  useEffect(() => () => { wanted.current = false; current.current?.abort() }, [])

  const join = (...parts: string[]) => parts.map((p) => p.trim()).filter(Boolean).join(' ')

  function finish() {
    current.current = null
    setListening(false)
    const text = heard.current
    heard.current = ''
    if (text) latest.current(text, true)
    else setError(errors['no-speech'])
  }

  function session() {
    const r = new SpeechRecognitionClass!()
    let done = ''
    r.lang = language
    r.interimResults = true
    r.continuous = !SHORT_SESSIONS
    r.maxAlternatives = 1
    r.onresult = (e) => {
      let finals = ''
      let interim = ''
      for (let i = 0; i < e.results.length; i++) {
        if (e.results[i].isFinal) finals = join(finals, e.results[i][0].transcript)
        else interim = join(interim, e.results[i][0].transcript)
      }
      // Keep the words not yet marked final too: the session may end before the browser confirms them.
      done = join(finals, interim)
      latest.current(join(heard.current, finals, interim), false)
    }
    r.onerror = (e) => {
      // A pause or silence is normal while someone thinks; only real problems stop listening.
      if (e.error === 'no-speech' || e.error === 'aborted') return
      wanted.current = false
      setError(errors[e.error] ?? 'Listening stopped. Please try again, or type.')
    }
    r.onend = () => {
      if (current.current !== r) return
      heard.current = join(heard.current, done)
      if (wanted.current) {
        try { r.start(); done = ''; return } catch { /* start a fresh one below */ }
        session()
        return
      }
      finish()
    }
    current.current = r
    try { r.start() } catch { wanted.current = false; finish() }
  }

  function start() {
    const problem = micProblem()
    if (problem) { setError(problem); return }
    wanted.current = false
    current.current?.abort()
    heard.current = ''
    wanted.current = true
    setError('')
    setListening(true)
    session()
  }

  /** The guest tapped Stop: take the last words and hand over everything heard. */
  function stop() {
    wanted.current = false
    const r = current.current
    r?.stop()
    // If the speech service doesn't answer soon, finish with what was heard so the guest isn't stuck.
    window.setTimeout(() => { if (r && current.current === r) { r.abort(); finish() } }, 1500)
  }

  /** Stops at once and drops what was heard, for example when the guest starts typing instead. */
  function cancel() {
    wanted.current = false
    const r = current.current
    current.current = null
    heard.current = ''
    r?.abort()
    setListening(false)
  }

  return { listening, error, start, stop, cancel, supported: micProblem() == null }
}

/** Reads a reply aloud in the chosen language, if the phone has a voice for it. */
export function speak(text: string, language: string) {
  if (!('speechSynthesis' in window)) return
  const voices = speechSynthesis.getVoices()
  const voice = voices.find((v) => v.lang.replace('_', '-') === language) ?? voices.find((v) => v.lang.slice(0, 2) === language.slice(0, 2))
  if (!voice && voices.length) return
  speechSynthesis.cancel()
  const utterance = new SpeechSynthesisUtterance(text)
  utterance.lang = language
  if (voice) utterance.voice = voice
  speechSynthesis.speak(utterance)
}

export function stopSpeaking() {
  if ('speechSynthesis' in window) speechSynthesis.cancel()
}
