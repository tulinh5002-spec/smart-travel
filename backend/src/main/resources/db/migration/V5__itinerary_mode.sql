-- D11: lộ trình đã lưu ghi cách lập (AI / tự lập), dùng cho danh sách /trips (docs/TECH.md 7.5)
ALTER TABLE itinerary ADD COLUMN mode VARCHAR(10) NOT NULL DEFAULT 'AI';
ALTER TABLE itinerary ADD CONSTRAINT itinerary_mode_check CHECK (mode IN ('AI', 'MANUAL'));
