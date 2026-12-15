import react from '@vitejs/plugin-react';
import { type Plugin, defineConfig } from 'vite';
import { firebaseConfig } from './src/config';

// Content Security Policy: prehliadač spustí iba náš kód a prihlásenie Google a dáta pošle iba do Firebase.
// GitHub Pages nevie posielať HTTP hlavičky, preto <meta>. Iba v zostavenej verzii (vite dev používa inline skripty).
const csp = [
  "default-src 'self'",
  "script-src 'self' https://apis.google.com",
  "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com",
  "font-src 'self' https://fonts.gstatic.com",
  "img-src 'self' data: https://*.googleusercontent.com",
  "connect-src 'self' https://*.googleapis.com https://apis.google.com",
  `frame-src https://${firebaseConfig.authDomain}`,
  "object-src 'none'",
  "base-uri 'none'",
  "form-action 'self'",
].join('; ');

const cspPlugin: Plugin = {
  name: 'csp',
  apply: 'build',
  transformIndexHtml: () => [
    { tag: 'meta', attrs: { 'http-equiv': 'Content-Security-Policy', content: csp }, injectTo: 'head-prepend' },
  ],
};

export default defineConfig({
  plugins: [react(), cspPlugin],
  base: '/',
  build: { outDir: 'dist', sourcemap: false },
});
