import { expect, test } from '@playwright/test'

// PRD US2.0: các khối trang chủ lấy dữ liệu thật, không có số giả định.

test('dòng số liệu khớp GET /stats/public', async ({ page, request }) => {
  const stats = await (await request.get('/api/v1/stats/public')).json()
  await page.goto('/')
  const figures = page.locator('dl').filter({ hasText: 'Điểm đến tuyển chọn' })
  await figures.scrollIntoViewIfNeeded()
  for (const [label, n] of [
    ['Điểm đến tuyển chọn', stats.places], ['Quán ăn & cà phê', stats.foodPlaces],
    ['Chủ đề du lịch', stats.tags], ['Loại hình trải nghiệm', stats.categories],
  ] as const) {
    await expect(figures.locator('div', { hasText: label }).locator('dd')).toHaveText(n.toLocaleString('vi-VN'))
  }
})

test('"Những nơi không thể bỏ lỡ" hiện 8 địa điểm thật, bấm mở trang chi tiết', async ({ page }) => {
  await page.goto('/')
  const section = page.locator('section', { has: page.getByRole('heading', { name: 'Những nơi không thể bỏ lỡ' }) })
  await expect(section.locator('article')).toHaveCount(8)
  const link = section.locator('article h3 a').first()
  const name = await link.textContent()
  await link.click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(name!)
})

test('tab chủ đề: số điểm khớp API, đổi tab đổi danh sách', async ({ page, request }) => {
  const night = await (await request.get('/api/v1/places?tags=ve-dem&size=1')).json()
  await page.goto('/')
  const tab = page.getByRole('tab', { name: /Về đêm/ })
  await tab.scrollIntoViewIfNeeded()
  await expect(tab).toContainText(new RegExp(`(^|\\D)${night.total} điểm đến`))
  await tab.click()
  await expect(tab).toHaveAttribute('aria-selected', 'true')
  const panel = page.getByRole('tabpanel', { name: /Về đêm/ })
  await expect(panel.locator('article').first()).toBeVisible()
  expect(await panel.locator('article').count()).toBe(Math.min(3, night.total))
})

test('lịch trình mẫu không hiện tổng tiền, "Tùy chỉnh" mang số ngày sang planner', async ({ page }) => {
  await page.goto('/')
  const section = page.locator('section', { has: page.getByRole('heading', { name: 'Hành trình được yêu thích' }) })
  await expect(section.locator('article')).toHaveCount(3)
  await expect(section).not.toContainText(/\d{1,3}(\.\d{3})+đ/)
  await expect(section.getByRole('link', { name: 'Tùy chỉnh' }).first()).toHaveAttribute('href', /^\/planner\?days=3&places=/)
})

test('tab chủ đề dùng được bằng bàn phím (←/→/Home/End, chỉ tab đang chọn nhận Tab)', async ({ page }) => {
  await page.goto('/')
  const tabs = page.getByRole('tab')
  await expect(tabs).toHaveCount(6)
  await tabs.first().scrollIntoViewIfNeeded()
  await expect(tabs.first()).toHaveAttribute('tabindex', '0')
  await expect(tabs.nth(1)).toHaveAttribute('tabindex', '-1')
  await tabs.first().focus()
  await page.keyboard.press('ArrowRight')
  await expect(tabs.nth(1)).toBeFocused()
  await expect(tabs.nth(1)).toHaveAttribute('aria-selected', 'true')
  await page.keyboard.press('ArrowLeft')
  await page.keyboard.press('ArrowLeft')
  await expect(tabs.nth(5)).toBeFocused()
  await page.keyboard.press('Home')
  await expect(tabs.first()).toHaveAttribute('aria-selected', 'true')
  const panelId = await tabs.first().getAttribute('aria-controls')
  // id của useId có dấu ':' nên chọn theo thuộc tính thay vì #id
  await expect(page.locator(`[id="${panelId}"]`)).toHaveAttribute('role', 'tabpanel')
})

test('ô tìm kiếm trang chủ: ký tự điều khiển (tab) thành dấu cách, /search ra đúng kết quả', async ({ page }) => {
  await page.goto('/')
  await page.getByRole('search').getByLabel('Điểm đến').fill('ba\tna')
  await page.getByRole('button', { name: 'Tìm kiếm' }).click()
  await expect(page).toHaveURL(/\/search\?q=ba\+na$/)
  await expect(page.getByRole('combobox', { name: 'Tìm điểm đến' })).toHaveValue('ba na')
  await expect(page.locator('#results article h3').first()).toBeVisible()
  const top3 = (await page.locator('#results article h3').allTextContents()).slice(0, 3)
  expect(top3).toContain('Bà Nà Hills')
})

test('link cũ có tab trong q (vd /search?q=ba%09na) vẫn tìm theo từ khoá', async ({ page }) => {
  await page.goto('/search?q=ba%09na')
  await expect(page.getByRole('combobox', { name: 'Tìm điểm đến' })).toHaveValue('ba na')
  await expect(page.locator('#results article h3').first()).toBeVisible()
  const top3 = (await page.locator('#results article h3').allTextContents()).slice(0, 3)
  expect(top3).toContain('Bà Nà Hills')
})
