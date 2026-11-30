import { defineConfig, devices } from '@playwright/test'

// E2E chạy trên app thật (không mock): cần BE + FE đang chạy.
//  - Dev:     mvnw spring-boot:run + npm run dev  → E2E_BASE_URL mặc định http://localhost:5173
//  - Compose: docker compose --profile full up    → E2E_BASE_URL=http://localhost:8081
// Dùng Chrome đã cài trên máy (channel 'chrome'), không tải trình duyệt của Playwright.
export default defineConfig({
  testDir: './e2e',
  outputDir: './test-results',
  fullyParallel: false,
  workers: 1,
  retries: 0,
  reporter: [['list']],
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:5173',
    locale: 'vi-VN',
    screenshot: 'only-on-failure',
    trace: 'retain-on-failure',
  },
  projects: [
    { name: 'desktop', use: { ...devices['Desktop Chrome'], channel: 'chrome', viewport: { width: 1440, height: 900 } } },
    { name: 'mobile', use: { ...devices['Pixel 7'], channel: 'chrome' } },
  ],
})
