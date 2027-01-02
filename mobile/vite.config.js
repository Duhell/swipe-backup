import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { quasar, transformAssetUrls } from '@quasar/vite-plugin'

export default defineConfig({
  resolve: { dedupe: ['vue'] },
  plugins: [vue({ template: { transformAssetUrls } }), quasar()],
  build: { target: 'chrome89' },
})
