import { defineConfig } from 'vitest/config'

// 几何工具是纯函数，不需要 DOM；组件级测试（@vue/test-utils）留到以后
export default defineConfig({
  test: {
    environment: 'node',
    include: ['src/**/*.test.js'],
  },
})
