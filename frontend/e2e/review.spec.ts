import { expect, test, type Page } from '@playwright/test'

const email = process.env.E2E_EMAIL
const password = process.env.E2E_PASSWORD
const SLUG = 'ngu-hanh-son'

async function login(page: Page) {
  await page.goto('/login')
  await page.getByLabel('Email').fill(email!)
  await page.getByLabel('Mật khẩu', { exact: true }).fill(password!)
  await page.getByRole('button', { name: 'Đăng nhập' }).click()
  await expect(page.getByRole('button', { name: 'Menu tài khoản' })).toBeVisible()
}

const star = (page: Page, name: string) =>
  reviews(page).locator('label').filter({ has: page.getByRole('radio', { name, exact: true }) })

const reviews = (page: Page) => page.getByRole('region', { name: /Đánh giá/ })

test('khách thấy khối review và nút đăng nhập để viết', async ({ page }) => {
  await page.goto(`/places/${SLUG}`)
  const section = reviews(page)
  await expect(section.getByRole('heading', { name: /Đánh giá/ })).toBeVisible()
  await section.getByRole('link', { name: 'Đăng nhập để viết review' }).click()
  await expect(page).toHaveURL(/\/login$/)
  // Không tràn ngang (Pixel 7)
  await page.goto(`/places/${SLUG}`)
  await reviews(page).scrollIntoViewIfNeeded()
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
})

test('viết, sửa rồi xoá review; rating ở đầu trang cập nhật ngay', async ({ page }) => {
  test.skip(!email || !password, 'Đặt E2E_EMAIL và E2E_PASSWORD để chạy ca này')
  page.on('dialog', (d) => void d.accept())
  await login(page)
  await page.goto(`/places/${SLUG}`)
  const section = reviews(page)
  // Chờ danh sách tải xong (có hay chưa có review đều được)
  await expect(section.locator('[aria-busy="false"]')).toHaveCount(1)

  // Dọn review cũ của lần chạy trước (nếu có)
  const mineItem = section.locator('li', { hasText: 'Review của bạn' })
  if (await mineItem.count()) {
    await mineItem.getByRole('button', { name: 'Xoá' }).click()
    await expect(mineItem).toHaveCount(0)
  }

  const content = `E2E ${Date.now()}: cảnh đẹp, nên đi sớm`
  await section.getByRole('button', { name: 'Viết review' }).click()
  // Bấm vào hình sao (label), rồi dùng phím mũi tên như nhóm radio
  await star(page, '2 sao').click()
  await expect(section.getByRole('radio', { name: '2 sao' })).toBeChecked()
  await page.keyboard.press('ArrowLeft')
  await expect(section.getByRole('radio', { name: '1 sao' })).toBeChecked()
  await section.getByLabel('Nội dung').fill(content)
  await section.getByRole('button', { name: 'Gửi review' }).click()

  const item = section.locator('li', { hasText: content })
  await expect(item).toBeVisible()
  await expect(item.getByText('Review của bạn')).toBeVisible()
  await expect(section.getByRole('button', { name: 'Sửa review' }).first()).toBeVisible()

  // Rating trên đầu trang lấy từ /places/{slug} đã tải lại
  const header = await page.request.get(`/api/v1/places/${SLUG}`).then((r) => r.json())
  await expect(page.locator('h1 ~ div').getByText(String(header.avgRating.toFixed(1)), { exact: true })).toBeVisible()

  await item.getByRole('button', { name: 'Sửa review' }).click()
  await star(page, '5 sao').click()
  await section.getByLabel('Nội dung').fill(`${content} (đã sửa)`)
  await section.getByRole('button', { name: 'Lưu thay đổi' }).click()
  const edited = section.locator('li', { hasText: '(đã sửa)' })
  await expect(edited).toBeVisible()
  await expect(edited.getByRole('img', { name: '5 trên 5 sao' })).toBeVisible()

  await edited.getByRole('button', { name: 'Xoá' }).click()
  await expect(section.locator('li', { hasText: content })).toHaveCount(0)
  await expect(section.getByRole('button', { name: 'Viết review' })).toBeVisible()
})
