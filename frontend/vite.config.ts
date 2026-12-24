import { fileURLToPath, URL } from 'node:url'

import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    // Bind IPv4 explicitly: Node resolves "localhost" to ::1 on this machine, which
    // makes http://127.0.0.1:5173 unreachable while http://localhost:5173 works.
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    proxy: {
      // Dev-only CORS workaround: the backend sends no Access-Control-Allow-Origin,
      // so the browser reaches it through this same-origin proxy instead.
      // VITE_API_BASE_URL stays empty in development (relative /api requests).
      '/api': {
        target: 'http://127.0.0.1:8080',
        changeOrigin: true,
      },
    },
  },
})
