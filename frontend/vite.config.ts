import { defineConfig } from 'vite'

export default defineConfig(({ command }) => ({
  server: { port: 5173, strictPort: true },
  // Исключаем моки из любой сборки, даже при NODE_ENV=development.
  define: command === 'build' ? {
    'import.meta.env.VITE_MOCK_AUTH': 'false',
    'import.meta.env.VITE_MOCK_FILES': 'false',
  } : {},
}))
