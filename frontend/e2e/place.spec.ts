import { expect, test } from '@playwright/test'

// PRD US2.3 trên app thật với seed. Cầu Rồng ở trung tâm nên có địa điểm lân cận.

test('chi tiết địa điểm có đủ các khối chính', async ({ page }) => {
  await page.goto('/places/ngu-hanh-son')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Danh thắng Ngũ Hành Sơn')
  for (const h of ['Giới thiệu', 'Hoạt động nổi bật', 'Mẹo du lịch', 'Bảng giá', 'Giờ mở cửa', 'Vị trí']) {
    await expect(page.getByRole('heading', { level: 2, name: h })).toBeVisible()
  }
  // Bảng giá: nhãn, giá, tháng khảo sát
  await expect(page.getByRole('row', { name: /Vé tham quan/ })).toContainText('40.000đ')
  await expect(page.getByRole('row', { name: /Vé tham quan/ })).toContainText(/khảo sát tháng \d{2}\/\d{4}/)
  // Giờ mở cửa 7 ngày, đúng một dòng là hôm nay
  const hours = page.locator('table').filter({ hasText: 'Thứ Hai' })
  await expect(hours.getByRole('row')).toHaveCount(7)
  await expect(hours.locator('tr[aria-current="date"]')).toHaveCount(1)
  await expect(hours.locator('tr[aria-current="date"]')).toContainText(/Đang mở|Đã đóng/)
  // Thẻ giá bên phải + nút
  await expect(page.getByText('Chi phí ước tính')).toBeVisible()
  await expect(page.getByRole('link', { name: 'Hỏi AI về địa điểm này' })).toHaveAttribute('href', /^\/chat\?q=/)
  await expect(page.getByRole('link', { name: 'Chỉ đường' })).toHaveAttribute('href', /google\.com\/maps\/dir/)
  await expect(page.locator('iframe[title^="Bản đồ"]')).toHaveAttribute('src', /openstreetmap\.org\/export\/embed/)
})

test('địa điểm lân cận có km, "Có thể bạn cũng thích" ≤ 3 và không trùng lân cận', async ({ page }) => {
  await page.goto('/places/cau-rong')
  const nearby = page.locator('section', { has: page.getByRole('heading', { name: 'Địa điểm lân cận' }) }).locator('article')
  await expect(nearby.first()).toBeVisible()
  await expect(nearby.first()).toContainText(/\d+(,\d)? km/)
  const nearNames = await nearby.locator('h3').allTextContents()

  const similar = page.locator('section', { has: page.getByRole('heading', { name: 'Có thể bạn cũng thích' }) }).locator('article h3')
  const simNames = await similar.allTextContents()
  expect(simNames.length).toBeLessThanOrEqual(3)
  for (const n of simNames) expect(nearNames).not.toContain(n)
})

// Hành vi nhiều ảnh (ảnh nhỏ, ‹ ›, ảnh lỗi) kiểm ở src/features/places/components/Gallery.test.tsx vì seed chỉ có 1 ảnh/điểm
test('ảnh đại diện hiển thị ở đầu trang chi tiết', async ({ page }) => {
  await page.goto('/places/ba-na-hills')
  await expect(page.getByRole('img', { name: 'Bà Nà Hills' }).first()).toBeVisible()
})

test('slug không tồn tại hiện trang 404', async ({ page }) => {
  await page.goto('/places/khong-co-dia-diem-nay')
  await expect(page.getByText('404').first()).toBeVisible()
})

test('bấm địa điểm lân cận chuyển trang chi tiết', async ({ page }) => {
  await page.goto('/places/cau-rong')
  const first = page.locator('section', { has: page.getByRole('heading', { name: 'Địa điểm lân cận' }) }).locator('article h3 a').first()
  const name = await first.textContent()
  await first.click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(name!)
})

test('sang địa điểm khác từ cuối trang thì trang mới bắt đầu ở đầu', async ({ page }) => {
  await page.goto('/places/cau-rong')
  const similar = page.locator('section', { has: page.getByRole('heading', { name: 'Có thể bạn cũng thích' }) }).locator('article h3 a').first()
  await similar.scrollIntoViewIfNeeded()
  expect(await page.evaluate(() => window.scrollY)).toBeGreaterThan(500)
  await similar.click()
  await expect(page).not.toHaveURL(/cau-rong$/)
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBeLessThan(50)
})

test('mở lại trang chi tiết đã từng cuộn (điều hướng mới, không phải Back) thì bắt đầu ở đầu trang', async ({ page }) => {
  await page.goto('/places/ba-na-hills')
  // Chờ nội dung tải xong (trang đủ dài) rồi mới cuộn xuống cuối
  await page.getByRole('heading', { name: 'Có thể bạn cũng thích' }).scrollIntoViewIfNeeded()
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(800)
  // Tải cứng sang URL khác trong cùng tab: không được nhận vị trí cuộn của trang trước (key "default" dùng chung)
  await page.goto('/places/cau-rong')
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  await page.waitForTimeout(300)
  expect(await page.evaluate(() => window.scrollY)).toBeLessThan(50)
  // Kiểm lại sau mốc ổn định (quá thời gian chờ tối đa của route loader 1,5 s): khôi phục vị trí muộn cũng phải bị bắt
  await page.waitForTimeout(1500)
  expect(await page.evaluate(() => window.scrollY)).toBeLessThan(50)
  // Từ trang khác bấm link tới trang đã từng cuộn
  await page.getByRole('link', { name: 'Khám phá', exact: true }).first().click()
  await expect(page).toHaveURL(/\/search$/)
  await page.locator('#results article h3 a', { hasText: 'Bà Nà Hills' }).click()
  await expect(page).toHaveURL(/ba-na-hills$/)
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBeLessThan(50)
})

test('F5 ở trang chi tiết giữ vị trí cuộn (trang phải đủ cao khi khôi phục)', async ({ page }) => {
  await page.goto('/places/ba-na-hills')
  await page.getByRole('heading', { name: 'Có thể bạn cũng thích' }).waitFor()
  await page.evaluate(() => window.scrollTo(0, 1200))
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(1150)
  await page.reload()
  await page.getByRole('heading', { name: 'Có thể bạn cũng thích' }).waitFor()
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(1150)
})

// ---- Ca lỗi của route loader (placeLoader) ----

test('slug không tồn tại: chỉ 1 request, trang 404 hiện nhanh, có header', async ({ page }) => {
  let calls = 0
  page.on('request', (r) => { if (r.url().includes('/api/v1/places/khong-ton-tai-xyz')) calls++ })
  const t0 = Date.now()
  await page.goto('/places/khong-ton-tai-xyz')
  await expect(page.getByText('404').first()).toBeVisible()
  // Trước khi sửa: 4 request, ~5,6 s. Ngưỡng rộng để không chập chờn khi máy bận; điểm chính là chỉ 1 request.
  expect(Date.now() - t0).toBeLessThan(4000)
  await page.waitForTimeout(1500)
  expect(calls).toBe(1)
  await expect(page.locator('header').first()).toBeVisible()
})

test('BE lỗi mạng: hiện "Thử lại" kèm header, không retry lặp', async ({ page }) => {
  let calls = 0
  await page.route('**/api/v1/places/ba-na-hills', (route) => { calls++; return route.abort() })
  await page.goto('/places/ba-na-hills')
  await expect(page.getByRole('button', { name: 'Thử lại' })).toBeVisible({ timeout: 4000 })
  await expect(page.locator('header').first()).toBeVisible()
  await page.waitForTimeout(1500)
  expect(calls).toBeLessThanOrEqual(2)
})

test('BE treo: tải cứng vẫn thấy header + khung chờ; bấm link trong app vẫn chuyển trang', async ({ page }) => {
  await page.route('**/api/v1/places/ba-na-hills', () => { /* không trả lời: treo */ })
  await page.goto('/places/ba-na-hills')
  await expect(page.locator('header').first()).toBeVisible({ timeout: 2500 })
  await expect(page.locator('[aria-busy="true"]').first()).toBeVisible({ timeout: 2500 })

  await page.goto('/search?q=ba+na')
  await page.locator('#results article h3 a', { hasText: 'Bà Nà Hills' }).click()
  // Trong lúc chờ loader: có thanh tiến trình, link không như bị hỏng. toBeVisible() coi opacity:0 là "visible" nên
  // kiểm thêm opacity thật sự lên 1 (thanh hiện sau 150 ms bằng animation)
  const bar = page.getByRole('progressbar', { name: 'Đang tải trang' })
  await expect(bar).toBeVisible()
  await expect.poll(() => bar.evaluate((e) => getComputedStyle(e).opacity)).toBe('1')
  // Loader chờ tối đa 1,5 s; ngưỡng rộng để máy bận/CI không chập chờn
  await expect(page).toHaveURL(/\/places\/ba-na-hills$/, { timeout: 4000 })
  await expect(page.getByRole('progressbar', { name: 'Đang tải trang' })).toBeHidden()
})

test('BE lỗi 503 một lần rồi bình thường: tự thử lại, thấy nội dung, không hiện "Thử lại"', async ({ page }) => {
  let calls = 0
  await page.route('**/api/v1/places/ba-na-hills', (route) => {
    calls++
    return calls === 1 ? route.fulfill({ status: 503, contentType: 'application/json', body: '{"status":503}' }) : route.fallback()
  })
  await page.goto('/places/ba-na-hills')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Bà Nà Hills', { timeout: 6000 })
  await expect(page.getByRole('button', { name: 'Thử lại' })).toHaveCount(0)
  expect(calls).toBe(2)
})

test('BE treo lâu: request hết giờ, thử lại 1 lần rồi hiện "Thử lại" (không kẹt khung chờ mãi)', async ({ page }, testInfo) => {
  // ~19 s mỗi lần; logic không phụ thuộc kích thước màn hình nên chỉ chạy desktop
  test.skip(testInfo.project.name === 'mobile', 'không phụ thuộc viewport')
  test.setTimeout(60_000)
  let calls = 0
  await page.route('**/api/v1/places/ba-na-hills', () => { calls++ /* treo, không trả lời */ })
  await page.goto('/places/ba-na-hills')
  await expect(page.getByRole('button', { name: 'Thử lại' })).toBeVisible({ timeout: 30_000 })
  // Chờ thêm để bắt cả request thứ 3 nếu có (retry lặp)
  await page.waitForTimeout(1500)
  expect(calls).toBe(2)
})
