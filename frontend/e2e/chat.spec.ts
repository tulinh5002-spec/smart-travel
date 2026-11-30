import { expect, test, type Page } from '@playwright/test'

const email = process.env.E2E_EMAIL
const password = process.env.E2E_PASSWORD

async function login(page: Page) {
  await page.goto('/login')
  await page.getByLabel('Email').fill(email!)
  await page.getByLabel('Mật khẩu', { exact: true }).fill(password!)
  await page.getByRole('button', { name: 'Đăng nhập' }).click()
  await expect(page.getByRole('button', { name: 'Menu tài khoản' })).toBeVisible()
}

const input = (page: Page) => page.getByRole('textbox', { name: 'Câu hỏi cho trợ lý AI' })
const messages = (page: Page) => page.getByRole('list', { name: 'Lịch sử trò chuyện' })

async function aiOnline(page: Page): Promise<boolean> {
  const res = await page.request.get('/api/v1/ai/status')
  return res.ok() && (await res.json()).online === true
}

test('khách: màn trống, bộ đếm, không tràn ngang; "Hỏi AI về địa điểm này" điền sẵn câu hỏi', async ({ page }) => {
  await page.goto('/chat')
  await expect(page.getByText('Xin chào! Mình có thể giúp gì cho chuyến đi Đà Nẵng của bạn?')).toBeVisible()
  // desktop hiện "x/20 câu trong giờ này", mobile chỉ "x/20" (bản kia ẩn)
  await expect(page.getByText(/^\d+\/20( câu trong giờ này)?$/).filter({ visible: true }).first()).toBeVisible()
  await expect(page.getByText('Phiên bản demo')).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)

  await page.goto('/places/ba-na-hills')
  await page.getByRole('link', { name: /Hỏi AI về địa điểm này/ }).click()
  await expect(page).toHaveURL(/\/chat$/)
  await expect(input(page)).toHaveValue(/Bà Nà Hills/)
})

test('user hỏi thật (Ollama): stream → câu trả lời đúng giờ DB, F5 giữ lịch sử, đổi tên, xoá', async ({ page }, info) => {
  test.skip(!email || !password, 'Đặt E2E_EMAIL và E2E_PASSWORD để chạy ca này')
  test.skip(info.project.name !== 'desktop', 'Một lần hỏi thật mất 1–3 phút (CPU): chỉ chạy desktop')
  test.setTimeout(420_000)
  await login(page)
  test.skip(!(await aiOnline(page)), 'AI đang tắt')
  await page.goto('/chat')
  await expect(input(page)).toBeEnabled()

  await input(page).fill('Bà Nà Hills mở cửa mấy giờ?')
  await input(page).press('Enter')
  // (3 chấm / nút Dừng có unit test; ở đây Ollama có thể trả nhanh nhờ cache prompt nên không kiểm)
  await expect(messages(page).getByText('Bà Nà Hills mở cửa mấy giờ?')).toBeVisible()
  await expect(page).toHaveURL(/\/chat\?s=[0-9a-f-]{36}$/, { timeout: 60_000 })
  await expect(messages(page).getByRole('button', { name: /Tạo lại/ })).toBeVisible({ timeout: 360_000 })
  const answer = messages(page).locator('> li').last()
  await expect(answer).toContainText(/08:00|8:00|8 giờ/)
  await expect(answer).toContainText(/17:00|17 giờ|5 giờ chiều/)
  await expect(answer.getByRole('link', { name: 'Bà Nà Hills' })).toBeVisible()

  // F5: lịch sử đọc lại từ BE (chờ khôi phục phiên đăng nhập, không báo "không tìm thấy")
  await page.reload()
  await expect(messages(page).locator('> li')).toHaveCount(2)
  await expect(page.getByText(/Không tìm thấy cuộc trò chuyện/)).toHaveCount(0)
  await expect(page.getByText(/\d+\/60 câu trong giờ này/)).toBeVisible()

  const history = page.getByRole('complementary', { name: 'Lịch sử trò chuyện' })
  await history.getByRole('button', { name: /^Đổi tên: / }).first().click()
  const dialog = page.getByRole('dialog', { name: 'Đổi tên cuộc trò chuyện' })
  await dialog.getByRole('textbox', { name: 'Tên mới' }).fill('E2E giờ Bà Nà')
  await dialog.getByRole('button', { name: 'Lưu' }).click()
  await expect(history.getByRole('button', { name: 'E2E giờ Bà Nà', exact: true })).toBeVisible()

  await history.getByRole('button', { name: 'Xoá: E2E giờ Bà Nà' }).click()
  await page.getByRole('dialog', { name: 'Xoá cuộc trò chuyện?' }).getByRole('button', { name: 'Xoá' }).click()
  await expect(page).toHaveURL(/\/chat$/)
  await expect(history.getByRole('button', { name: 'E2E giờ Bà Nà', exact: true })).toHaveCount(0)
})
