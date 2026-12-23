import { defineConfig } from 'vite';

export default defineConfig({
  build: {
    // The application serves these files itself (ADR 0018).
    outDir: '../src/main/resources/static',
    emptyOutDir: true,
    // Inlined files would be data: addresses, which the security policy blocks.
    assetsInlineLimit: 0,
  },
});
