import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { Gallery } from '@/features/places/components/Gallery'

const NAME = 'Bà Nà Hills'
const imgs = (n: number) => Array.from({ length: n }, (_, i) => `/images/places/p${i + 1}.jpg`)
const main = () => screen.getByRole('img', { name: NAME })

describe('Gallery', () => {
  it('không có ảnh: hiện ô thay thế, không có nút', () => {
    render(<Gallery images={[]} name={NAME} category="ATTRACTION" />)
    expect(main().tagName).toBe('DIV')
    expect(screen.queryByRole('button')).toBeNull()
  })

  it('bấm ảnh nhỏ đổi ảnh lớn và đánh dấu ảnh đang xem', () => {
    render(<Gallery images={imgs(3)} name={NAME} category="ATTRACTION" />)
    expect(main()).toHaveAttribute('src', '/images/places/p1.jpg')
    fireEvent.click(screen.getByRole('button', { name: 'Xem ảnh 3' }))
    expect(main()).toHaveAttribute('src', '/images/places/p3.jpg')
    expect(screen.getByRole('button', { name: 'Xem ảnh 3' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByRole('button', { name: 'Xem ảnh 1' })).toHaveAttribute('aria-pressed', 'false')
  })

  it('ảnh lỗi chỉ thay ảnh đó; chuyển sang ảnh khác thì hiện lại ảnh thật', () => {
    render(<Gallery images={imgs(3)} name={NAME} category="ATTRACTION" />)
    fireEvent.error(main())
    expect(main().tagName).toBe('DIV')
    fireEvent.click(screen.getByRole('button', { name: 'Xem ảnh 2' }))
    expect(main().tagName).toBe('IMG')
    expect(main()).toHaveAttribute('src', '/images/places/p2.jpg')
  })

  it('ảnh nhỏ lỗi thì thay bằng ô màu, không hiện biểu tượng ảnh vỡ', () => {
    const { container } = render(<Gallery images={imgs(3)} name={NAME} category="ATTRACTION" />)
    const thumbImg = () => container.querySelector('[role="group"] button:nth-child(2) img')
    expect(thumbImg()).not.toBeNull()
    fireEvent.error(thumbImg()!)
    expect(thumbImg()).toBeNull()
    expect(screen.getByRole('button', { name: 'Xem ảnh 2' })).toBeInTheDocument()
  })

  it('hơn 4 ảnh: ô cuối hiện "+N", nút ‹ › duyệt hết và quay vòng', () => {
    render(<Gallery images={imgs(6)} name={NAME} category="ATTRACTION" />)
    expect(screen.getAllByRole('button', { name: /^Xem ảnh/ })).toHaveLength(4)
    expect(screen.getByText('+2')).toBeInTheDocument()
    const next = screen.getByRole('button', { name: 'Ảnh sau' })
    for (let i = 0; i < 5; i++) fireEvent.click(next)
    expect(main()).toHaveAttribute('src', '/images/places/p6.jpg')
    expect(screen.getByText('6/6')).toBeInTheDocument()
    fireEvent.click(next)
    expect(main()).toHaveAttribute('src', '/images/places/p1.jpg')
    fireEvent.click(screen.getByRole('button', { name: 'Ảnh trước' }))
    expect(main()).toHaveAttribute('src', '/images/places/p6.jpg')
  })
})
