import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig({
  base: '/customer/',
  plugins: [react()],
  // Keep fonts as files: the security policy doesn't allow them inside the page.
  build: { assetsInlineLimit: 0 },
})
