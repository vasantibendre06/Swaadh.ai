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
  'no-speech': 'I didn’t hear anything. Tap the mic and speak.',
  'audio-capture': 'No microphone was found.',
  'network': 'Listening needs an internet connection. Please type instead.',
  'language-not-supported': 'This phone can’t listen in that language yet. Please type instead.',
}

/**
 * Turns speech into text using the browser's own speech recognition, which is free. Chrome sends the sound to
 * Google to do this, and Safari to Apple; the restaurant's system never receives the recording.
 */
export function useDictation(language: string, onText: (text: string, final: boolean) => void) {
  const [listening, setListening] = useState(false)
  const [error, setError] = useState('')
  const current = useRef<Recognition>(null)
  const latest = useRef(onText)
  latest.current = onText
  useEffect(() => () => current.current?.abort(), [])

  function start() {
    const problem = micProblem()
    if (problem) { setError(problem); return }
    current.current?.abort()
    const r = new SpeechRecognitionClass!()
    r.lang = language
    r.interimResults = true
    r.continuous = false
    r.maxAlternatives = 1
    r.onresult = (e) => {
      let text = ''
      let final = false
      for (let i = 0; i < e.results.length; i++) {
        text += e.results[i][0].transcript
        final = e.results[i].isFinal
      }
      latest.current(text.trim(), final)
    }
    r.onerror = (e) => { if (e.error !== 'aborted') setError(errors[e.error] ?? 'Listening stopped. Please try again, or type.') }
    r.onend = () => setListening(false)
    current.current = r
    setError('')
    setListening(true)
    try { r.start() } catch { setListening(false) }
  }

  function stop() { current.current?.stop() }

  return { listening, error, start, stop, supported: micProblem() == null }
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
