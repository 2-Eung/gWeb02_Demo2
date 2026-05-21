import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
  },
  build: {
    rollupOptions: {
      output: {
        manualChunks: {
          charts: ['recharts'],
          graph: ['cytoscape'],
          table: ['@tanstack/react-query', '@tanstack/react-table'],
        },
      },
    },
  },
});
