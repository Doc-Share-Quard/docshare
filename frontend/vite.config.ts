import { defineConfig } from 'vite'

export default defineConfig(({ command }) => ({
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      '/api/v1': process.env.DOCSHARE_BACKEND ?? 'http://127.0.0.1:8080',
      '/health/': process.env.DOCSHARE_BACKEND ?? 'http://127.0.0.1:8080',
    },
  },
  // Исключаем моки из любой сборки, даже при NODE_ENV=development.
  define: command === 'build' ? {
    'import.meta.env.VITE_MOCK_AUTH': 'false',
    'import.meta.env.VITE_MOCK_FILES': 'false',
  } : {},
}))
