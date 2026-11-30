import { expect, test } from '@playwright/test'

// /weather (PRD US6.1). Ca thành công cần BE gọi được Open-Meteo thật (mạng ngoài).

test('/weather: thời tiết hiện tại, dự báo 7 ngày, gợi ý; không lỗi, không tràn ngang', async ({ page }) => {
  const errors: string[] = []
  page.on('response', (r) => {
    if (r.status() >= 400 && !(r.status() === 401 && r.url().endsWith('/api/v1/auth/refresh'))) {
      errors.push(`${r.status()} ${r.request().method()} ${r.url()}`)
    }
  })
  page.on('pageerror', (e) => errors.push(e.message))

  await page.goto('/weather')
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  const strip = page.getByRole('region', { name: 'Dự báo 7 ngày' })
  await expect(strip.getByRole('listitem')).toHaveCount(7)
  await expect(strip.getByRole('listitem').first()).toContainText('Hôm nay')
  await expect(page.getByRole('region', { name: 'Gợi ý cho hôm nay' }).getByRole('article')).toHaveCount(3)
  await expect(page.getByText(/Khí hậu theo tháng|Mùa đẹp nhất|Lập lịch trình cho tháng/)).toHaveCount(0)

  // °F
  const firstTemp = await strip.getByRole('listitem').first().textContent()
  await page.getByRole('button', { name: '°F' }).click()
  await expect(strip.getByRole('listitem').first()).not.toHaveText(firstTemp ?? '')

  const [sw, iw] = await page.evaluate(() => [document.documentElement.scrollWidth, window.innerWidth])
  expect(sw).toBeLessThanOrEqual(iw)
  await page.screenshot({ path: `test-results/weather-${test.info().project.name}.png`, fullPage: true })
  expect(errors).toEqual([])
})

test('/weather: dự báo lỗi (503) hiện thông báo, không vỡ trang; "Thử lại" gọi lại', async ({ page }) => {
  let calls = 0
  await page.route('**/api/v1/weather/forecast', (r) => {
    calls++
    return r.fulfill({ status: 503, contentType: 'application/problem+json', body: '{"status":503,"code":"WEATHER_UNAVAILABLE"}' })
  })
  await page.goto('/weather')
  await expect(page.getByText('Chưa lấy được dự báo thời tiết')).toBeVisible()
  await expect(page.getByRole('region', { name: /Dự báo/ })).toHaveCount(0)
  await expect(page.getByRole('region', { name: 'Gợi ý cho hôm nay' })).toHaveCount(0)
  expect(calls).toBe(1)
  await page.getByRole('button', { name: 'Thử lại' }).click()
  await expect.poll(() => calls).toBe(2)
  const [sw, iw] = await page.evaluate(() => [document.documentElement.scrollWidth, window.innerWidth])
  expect(sw).toBeLessThanOrEqual(iw)
})
