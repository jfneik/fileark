import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 构建产物落到 fileark-web 静态资源目录，供 Spring Boot 打包
export default defineConfig({
  plugins: [vue()],
  build: {
    outDir: '../fileark-web/src/main/resources/static',
    emptyOutDir: true,
    chunkSizeWarningLimit: 900,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (!id.includes('node_modules')) return
          if (id.includes('lucide-vue-next')) return 'vendor-icons'
          if (id.includes('@fontsource-variable')) return 'vendor-fonts'
          if (id.includes('element-plus') || id.includes('@element-plus')) return 'vendor-ep'
          if (id.includes('/vue/') || id.includes('@vue/') || id.includes('axios')) return 'vendor-vue'
          return 'vendor-misc'
        }
      }
    }
  },
  server: {
    port: 5174,
    proxy: {
      '/api': 'http://localhost:8080'
    }
  }
})
