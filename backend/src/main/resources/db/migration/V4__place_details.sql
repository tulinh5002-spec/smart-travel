-- D5: dữ liệu cho trang chi tiết địa điểm và bộ lọc trong nhà/ngoài trời (docs/TECH.md "Migration V4").
-- images: ảnh phụ của gallery (ảnh đại diện vẫn ở image_url; API trả image_url + images).
ALTER TABLE place
    ADD COLUMN indoor     BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN images     TEXT[]  NOT NULL DEFAULT '{}',
    ADD COLUMN highlights TEXT[]  NOT NULL DEFAULT '{}',
    ADD COLUMN tips       TEXT[]  NOT NULL DEFAULT '{}';
