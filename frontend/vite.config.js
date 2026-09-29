import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    host: true,
    port: 5173,
    // Vite rejects a request whose Host header it does not know, as a
    // defence against DNS rebinding. Caddy preserves the original Host,
    // so every proxied request arrives as stream.sarl and is refused
    // unless the hostname is listed here.
    allowedHosts: ['stream.sarl', 'localhost', '132.145.67.147'],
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
  // Vitest (npm test): a browser-like DOM, with the network mocked at the api module or at fetch.
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.js'],
  },
})
