import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import '@swaadh/shared/base.css'
import './customer.css'
import { App } from './App'

createRoot(document.getElementById('root')!).render(<StrictMode><App /></StrictMode>)
