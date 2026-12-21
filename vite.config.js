import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import {cpSync} from 'node:fs'
export default defineConfig({
  plugins: [vue(), {
    name:'offline-pdf-resources',
    closeBundle() {
      for (const dir of ['cmaps','standard_fonts','wasm']) {
        cpSync('node_modules/pdfjs-dist/'+dir,'dist/pdf/'+dir,{recursive:true})
      }
    }
  }],
  build: {
    target: ['chrome95', 'safari15.4', 'firefox100'],
    rollupOptions: {
      output: { manualChunks: { math: ['katex'], language: ['@lezer/common','@lezer/lr','@lezer/highlight','@lezer/markdown','@lezer/javascript','@lezer/css','@lezer/html'], editor: ['@codemirror/view','@codemirror/commands','@codemirror/lang-markdown','@codemirror/search'] } }
    }
  }
})
