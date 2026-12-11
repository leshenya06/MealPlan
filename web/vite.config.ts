import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => {
  const { MEAL_PLAN_API } = loadEnv(mode, '.', 'MEAL_PLAN_')
  const proxy = { '/api': MEAL_PLAN_API || 'http://127.0.0.1:5270' }

  return {
    plugins: [vue()],
    server: { host: '127.0.0.1', proxy },
    preview: { host: '127.0.0.1', proxy }
  }
})
