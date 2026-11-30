import { act, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { PlaceDetailSkeleton } from '@/features/places/components/PlaceDetailSkeleton'
import { resetAnnounceForTest } from '@/features/places/loadingAnnounce'

const mountAndWait = () => {
  const r = render(<PlaceDetailSkeleton />)
  act(() => vi.advanceTimersByTime(150))
  return r
}

describe('PlaceDetailSkeleton', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'performance'] })
    resetAnnounceForTest()
    window.history.replaceState(null, '', '/places/a')
  })
  afterEach(() => vi.useRealTimers())

  it('thông báo "Đang tải…" qua live region có sẵn, không nằm trong vùng aria-busy', () => {
    render(<PlaceDetailSkeleton />)
    const status = screen.getByRole('status')
    // Live region tồn tại trước, rỗng; chữ đổi sau (trình đọc màn hình chỉ đọc thay đổi, không đọc nội dung lúc mount)
    expect(status).toHaveTextContent('')
    act(() => vi.advanceTimersByTime(150))
    expect(status).toHaveTextContent('Đang tải…')
    expect(status.closest('[aria-busy="true"]')).toBeNull()
    expect(document.querySelector('[aria-busy="true"]')).not.toBeNull()
  })

  it('cùng trang, khung chờ thứ hai ngay sau (fallback → trang) không đọc lại; quá 3 s thì đọc', () => {
    mountAndWait().unmount()
    const second = mountAndWait()
    expect(screen.getByRole('status')).toHaveTextContent('')
    second.unmount()
    act(() => vi.advanceTimersByTime(5000))
    mountAndWait()
    expect(screen.getByRole('status')).toHaveTextContent('Đang tải…')
  })

  it('sang địa điểm khác trong vòng 3 s vẫn đọc', () => {
    mountAndWait().unmount()
    window.history.replaceState(null, '', '/places/b')
    mountAndWait()
    expect(screen.getByRole('status')).toHaveTextContent('Đang tải…')
  })
})
