# ADR 0003: Lộ trình lưu dạng jsonb

**Quyết định**: lưu cả `TripPlan` vào cột `itinerary.plan` (jsonb).

**Lý do**: lộ trình luôn được đọc/ghi nguyên khối; không cần truy vấn theo từng item; đơn giản hơn bảng item.
