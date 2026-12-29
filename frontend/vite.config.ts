
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
  plugins: [react(), tailwindcss()],

  server: {
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,

        rewrite: (path) => path.replace(/^\/api/, ''),

        configure: (proxy) => {
          proxy.on('proxyReq', (proxyReq) => {
            const apiKey = process.env.API_KEY

            if (apiKey) {
              proxyReq.setHeader('X-API-Key', apiKey)
            }
          })
        },
      },
    },
  },
})
