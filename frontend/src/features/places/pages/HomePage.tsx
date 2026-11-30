import { HeroSearch } from '@/features/places/pages/home/HeroSearch'
import {
  FeaturedSection,
  FoodSection,
  StoriesSection,
  ThemesSection,
  TripsSection,
} from '@/features/places/pages/home/DataSections'
import {
  AiIntroSection,
  FaqCtaSection,
  PlannerPreviewSection,
  PricingSection,
  WhySection,
} from '@/features/places/pages/home/Sections'

/**
 * Trang chủ theo Figma frame "01 · Trang chủ" (PRD US2.0). Khối có dữ liệu lấy từ Place API và /stats/public;
 * không hiển thị số giả định (PRD 1.3).
 */
export function HomePage() {
  return (
    <>
      <HeroSearch />
      <FeaturedSection />
      <ThemesSection />
      <AiIntroSection />
      <PlannerPreviewSection />
      <FoodSection />
      <TripsSection />
      <WhySection />
      <PricingSection />
      <StoriesSection />
      <FaqCtaSection />
    </>
  )
}
