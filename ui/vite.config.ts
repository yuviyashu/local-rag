import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// The Spring Boot backend (local-rag-poc) runs on 127.0.0.1:8765. Proxying /api keeps
// the browser on one origin, so the backend needs no CORS configuration.
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api': 'http://127.0.0.1:8765',
    },
  },
})
