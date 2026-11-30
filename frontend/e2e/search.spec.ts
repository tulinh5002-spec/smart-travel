import { expect, test, type Page } from '@playwright/test'

// Chạy trên app thật với seed (15 địa điểm). PRD US2.1, US2.2.

const cards = (page: Page) => page.locator('#results article h3')
// So cả câu: toContainText('2') sẽ khớp nhầm "Tìm thấy 12"
const found = (page: Page) => page.getByText(/^Tìm thấy \d+ điểm đến$/)

for (const q of ['ba na', 'Bà Nà', 'bana']) {
  test(`tìm "${q}" ra Bà Nà Hills trong top 3`, async ({ page }) => {
    await page.goto(`/search?q=${encodeURIComponent(q)}`)
    await expect(cards(page).first()).toBeVisible()
    const top3 = (await cards(page).allTextContents()).slice(0, 3)
    expect(top3).toContain('Bà Nà Hills')
  })
}

test('bộ lọc nằm trên URL, tải lại vẫn giữ, Đặt lại xoá', async ({ page }) => {
  await page.goto('/search')
  await expect(found(page)).toHaveText('Tìm thấy 15 điểm đến')
  // Màn hẹp: bộ lọc thu gọn, phải mở trước
  const toggle = page.getByRole('button', { name: /Bộ lọc/ })
  if (await toggle.isVisible()) await toggle.click()
  await page.getByRole('button', { name: 'Ăn uống', exact: true }).click()
  await expect(page).toHaveURL(/category=FOOD/)
  await expect(found(page)).toHaveText('Tìm thấy 2 điểm đến')
  await page.getByLabel('Sắp xếp').selectOption('price')
  await expect(page).toHaveURL(/sort=price/)

  await page.reload()
  if (await toggle.isVisible()) await toggle.click()
  await expect(page.getByRole('button', { name: 'Ăn uống', exact: true })).toHaveAttribute('aria-pressed', 'true')
  await expect(page.getByLabel('Sắp xếp')).toHaveValue('price')
  await expect(found(page)).toHaveText('Tìm thấy 2 điểm đến')

  await page.getByRole('button', { name: 'Đặt lại' }).click()
  await expect(page).not.toHaveURL(/category=/)
  await expect(found(page)).toHaveText('Tìm thấy 15 điểm đến')
})

test('không có kết quả thì gợi ý xoá bộ lọc', async ({ page }) => {
  await page.goto('/search?category=HOTEL&priceMax=0')
  await expect(page.getByText('Không tìm thấy điểm đến phù hợp')).toBeVisible()
  await page.getByRole('button', { name: 'Xoá bộ lọc' }).click()
  await expect(found(page)).toHaveText('Tìm thấy 15 điểm đến')
})

test('phân trang 12 mục mỗi trang', async ({ page }) => {
  await page.goto('/search')
  await expect(cards(page)).toHaveCount(12)
  await page.getByRole('button', { name: 'Trang 2' }).click()
  await expect(page).toHaveURL(/page=2/)
  await expect(cards(page)).toHaveCount(3)
})

test('gợi ý khi gõ: từ 2 ký tự, chọn gợi ý mở trang chi tiết, Enter mở trang kết quả', async ({ page }) => {
  await page.goto('/search')
  const box = page.getByRole('combobox', { name: 'Tìm điểm đến' })
  await box.fill('h')
  await page.waitForTimeout(400)
  await expect(page.getByRole('listbox')).toBeHidden()

  await box.fill('hoi')
  // Chỉ lấy option của listbox gợi ý (trang còn <select> khu vực/sắp xếp cũng có role option)
  const options = page.getByRole('listbox', { name: 'Gợi ý' }).getByRole('option')
  await expect(options.first()).toBeVisible()
  expect(await options.count()).toBeLessThanOrEqual(8)
  await expect(options.filter({ hasText: 'Phố cổ Hội An' })).toBeVisible()

  await box.press('Enter')
  await expect(page).toHaveURL(/\/search\?q=hoi$/)

  await box.fill('cau ro')
  await expect(options.filter({ hasText: 'Cầu Rồng' })).toBeVisible()
  await box.press('ArrowDown')
  await box.press('Enter')
  await expect(page).toHaveURL(/\/places\/cau-rong$/)
})

test('bấm thẻ mở trang chi tiết', async ({ page }) => {
  await page.goto('/search?q=cau+rong')
  await cards(page).filter({ hasText: 'Cầu Rồng' }).first().click()
  await expect(page).toHaveURL(/\/places\/cau-rong$/)
})

test('?page vượt quá số trang thì về trang 1 thay vì báo "không tìm thấy"', async ({ page }) => {
  await page.goto('/search?page=9')
  await expect(cards(page)).toHaveCount(12)
  await expect(page).not.toHaveURL(/page=/)
  await expect(page.getByText('Không tìm thấy điểm đến phù hợp')).toBeHidden()
})

test('ô tìm kiếm: gõ tiếp ngay sau Enter không bị URL ghi đè; Xoá bộ lọc và Back vẫn đồng bộ ô nhập', async ({ page }) => {
  await page.goto('/search')
  const box = page.getByRole('combobox', { name: 'Tìm điểm đến' })
  await box.fill('hoi')
  await box.press('Enter')
  // Gõ ngay, không chờ URL: kiểm đúng khoảng giữa lúc push history và lúc React commit (lỗi cũ: bị ghi đè thành "hoi")
  await box.fill('cau ro')
  await expect(page).toHaveURL(/q=hoi$/)
  await page.waitForTimeout(600)
  await expect(box).toHaveValue('cau ro')

  await box.press('Enter')
  await expect(page).toHaveURL(/q=cau\+ro$/)
  await page.goBack()
  await expect(page).toHaveURL(/q=hoi$/)
  await expect(box).toHaveValue('hoi')

  await page.goto('/search?q=khongcogi')
  await page.getByRole('button', { name: 'Xoá bộ lọc' }).click()
  await expect(box).toHaveValue('')
})

test('bấm trang 2 từ cuối danh sách thì danh sách kết quả hiện trong màn hình', async ({ page }) => {
  await page.goto('/search')
  await expect(cards(page)).toHaveCount(12)
  const page2 = page.getByRole('button', { name: 'Trang 2' })
  await page2.scrollIntoViewIfNeeded()
  await page2.click()
  await expect(cards(page)).toHaveCount(3)
  await expect.poll(async () => {
    const top = await page.locator('#results').evaluate((el) => el.getBoundingClientRect().top)
    return top >= -10 && top < (await page.evaluate(() => window.innerHeight)) / 2
  }, { timeout: 5000 }).toBe(true)
})

test('đổi bộ lọc không làm trang nhảy lên đầu', async ({ page }) => {
  await page.goto('/search')
  const toggle = page.getByRole('button', { name: /Bộ lọc/ })
  if (await toggle.isVisible()) await toggle.click()
  const chip = page.getByRole('button', { name: 'Biển', exact: true })
  await chip.scrollIntoViewIfNeeded()
  await page.evaluate(() => window.scrollBy(0, 200))
  const before = await page.evaluate(() => window.scrollY)
  expect(before).toBeGreaterThan(150)
  await chip.click()
  await expect(page).toHaveURL(/tags=bien/)
  // Chờ danh sách mới về (hết aria-busy) rồi mới đo, không phụ thuộc thời gian BE trả về
  await expect(page.locator('#results')).toHaveAttribute('aria-busy', 'false')
  await expect(found(page)).not.toHaveText('Tìm thấy 15 điểm đến')
  expect(Math.abs((await page.evaluate(() => window.scrollY)) - before)).toBeLessThan(50)
})

test('F5 giữ vị trí cuộn của chính trang đó', async ({ page }) => {
  await page.goto('/search')
  await expect(cards(page)).toHaveCount(12)
  await page.evaluate(() => window.scrollTo(0, 600))
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(550)
  await page.reload()
  await expect(cards(page)).toHaveCount(12)
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(550)
})

test('Enter rồi Back thật nhanh khi máy chậm (CPU ×6): ô nhập theo URL sau Back', async ({ page, context, browserName }) => {
  test.skip(browserName !== 'chromium', 'Giả lập CPU chậm cần CDP (chỉ Chromium)')
  await page.goto('/search')
  const cdp = await context.newCDPSession(page)
  await cdp.send('Emulation.setCPUThrottlingRate', { rate: 6 })
  const box = page.getByRole('combobox', { name: 'Tìm điểm đến' })
  await box.fill('hoi')
  await box.press('Enter')
  await expect(page).toHaveURL(/q=hoi$/)
  await box.fill('cau ro')
  await page.waitForTimeout(1500)
  await box.press('Enter')
  await expect(page).toHaveURL(/q=cau\+ro$/)
  await page.goBack()
  await expect(page).toHaveURL(/q=hoi$/)
  // Lỗi cũ (11/15 lần): router bỏ mục vừa push, ô giữ "cau ro"
  await expect(box).toHaveValue('hoi', { timeout: 8000 })
  await cdp.send('Emulation.setCPUThrottlingRate', { rate: 1 })
})

test('ký tự điều khiển (vd tab) trong ô tìm kiếm được thay bằng dấu cách khi gửi, kết quả khớp chữ đang hiện', async ({ page }) => {
  await page.goto('/search')
  const box = page.getByRole('combobox', { name: 'Tìm điểm đến' })
  await box.fill('ba\tna')
  await box.press('Enter')
  await expect(page).toHaveURL(/q=ba\+na$/)
  await expect(box).toHaveValue('ba na')
  await expect(cards(page).first()).toBeVisible()
  const top3 = (await cards(page).allTextContents()).slice(0, 3)
  expect(top3).toContain('Bà Nà Hills')
})
