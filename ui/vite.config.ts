import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

const BACKEND = 'http://127.0.0.1:8765'
const DEV_PAGE = /^http:\/\/(localhost|127\.0\.0\.1):5173$/

// The Spring Boot backend runs on 127.0.0.1:8765. Proxying /api keeps the browser on one origin,
// so the backend needs no CORS configuration.
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api': {
        target: BACKEND,
        // The backend only accepts its own Host and Origin (see LocalOnlyFilter). Present requests
        // from this dev page as coming from the app; anything else is passed on as-is and rejected.
        changeOrigin: true,
        configure: (proxy) => {
          proxy.on('proxyReq', (proxyReq, req) => {
            if (DEV_PAGE.test(req.headers.origin ?? '')) {
              proxyReq.setHeader('origin', BACKEND)
            }
          })
        },
      },
    },
  },
})
