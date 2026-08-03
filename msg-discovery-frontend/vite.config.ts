import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// The dev server proxies /api to the backend's published Docker port so `npm run dev`
// works against the compose stack without any CORS setup.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 3002,
    proxy: {
      '/api': {
        target: process.env.VITE_API_TARGET ?? 'http://localhost:9091',
        changeOrigin: true,
      },
    },
  },
})
