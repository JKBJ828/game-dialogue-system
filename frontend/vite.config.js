import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { mockApiPlugin } from './mock/mockApiPlugin.js'

export default defineConfig(({ mode }) => {
  const useMock = mode === 'mock' || process.env.VITE_USE_MOCK === 'true'
  return {
    plugins: [
      vue(),
      ...(useMock ? [mockApiPlugin()] : [])
    ],
    build: {
      rollupOptions: {
        output: {
          manualChunks(id) {
            if (id.includes('/node_modules/element-plus/')) return 'element'
            if (id.includes('/node_modules/')) return 'vendor'
          }
        }
      }
    },
    server: {
      port: 5173,
      proxy: useMock
        ? undefined
        : {
            '/api': {
              target: 'http://127.0.0.1:8080',
              changeOrigin: true
            }
          }
    }
  }
})
