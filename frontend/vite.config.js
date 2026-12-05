import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The React app runs on http://localhost:5173 and the Spring Boot backend on http://localhost:8080.
// The proxy forwards /api and /ws to the backend, so the browser thinks everything comes
// from ONE address -> no CORS problems, and the code can just call fetch('/api/...').
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
      '/ws': { target: 'ws://localhost:8080', ws: true },
    },
  },
});
