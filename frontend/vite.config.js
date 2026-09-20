import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    host: true,
    port: 5173,
    // In production Caddy routes /api to the backend. In development the dev
    // server does the same, so application code always calls relative paths
    // and never knows the backend's host in either environment.
    proxy: {
      '/api': {
        target: process.env.VITE_API_PROXY_TARGET || 'http://backend:8080',
        changeOrigin: true,
      },
    },
  },
})
