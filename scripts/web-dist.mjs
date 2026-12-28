// Puts the start page and the three web apps together in web-dist/, the folder Vercel publishes.
import { cpSync, rmSync } from 'node:fs'

rmSync('web-dist', { recursive: true, force: true })
cpSync('site', 'web-dist', { recursive: true })
for (const app of ['customer', 'kitchen', 'staff']) cpSync(`${app}/dist`, `web-dist/${app}`, { recursive: true })
console.log('web-dist ready')
