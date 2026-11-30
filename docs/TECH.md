<!-- Tách từ docs/plans/2026-11-09-smart-travel-danang.md -->

## 6. Thiết kế kỹ thuật

### 6.1 Cấu trúc repo
```
smart-travel/
├─ docker-compose.yml          # postgres(pgvector:pg16), backend, frontend(nginx)
├─ .env.example                # DB_*, JWT_SECRET, OLLAMA_BASE_URL, ADMIN_EMAIL, ADMIN_PASSWORD, CORS_ORIGINS
├─ docs/                       # PRD, PARAMS, API, TECH, BACKLOG, SETUP, rag-eval.md, demo-checklist.md
├─ .github/workflows/ci.yml    # mvn verify + npm ci/lint/test/build
├─ backend/  (vn.smarttravel)
│   common/ (config, security, error, web)   auth/   place/ (place, area, tag, price, hours, search)
│   review/   itinerary/ (web, service, engine/ — Java thuần)   weather/   ai/ (rag, chat, narrative, llm)
│   admin/    resources/db/migration/V1..V3   resources/seed/*.json   resources/prompts/*.st
└─ frontend/src/
    app/ (router, layout, providers)   shared/ (api client, ui, format, auth store)
    features/ auth | account | places | search | favorites | reviews | planner | itinerary | chat | weather | pricing | admin
```
Quy ước trong mỗi module: `XController → XService → XRepository`, dùng DTO record. Entity không được trả thẳng ra API. Module khác chỉ gọi qua Service, không gọi Repository của module khác.

### 6.2 Database
- **V1**: `CREATE EXTENSION vector, unaccent, pg_trgm, citext`; hàm `f_unaccent(text)` IMMUTABLE.
- **V2** (nghiệp vụ):
  - `app_user(id, email citext UQ, password_hash, display_name, role, locked, created_at)`
  - `refresh_token(id, user_id FK, token_hash UQ, expires_at, revoked_at)`
  - `area(id, slug UQ, name, zone, lat, lng)`, `tag(id, slug UQ, name)`
  - `place(id, slug UQ, name, category, area_id FK, address, lat, lng, description, avg_visit_minutes, price_level 1-4, image_url, image_credit, avg_rating numeric(3,2) default 0, review_count int default 0, status, search_tsv GENERATED, created_at, updated_at)`. Index: GIN(search_tsv), GIN(f_unaccent(name) gin_trgm_ops), (status, category, area_id).
  - `place_tag(place_id, tag_id) PK`
  - `place_price(id, place_id FK cascade, price_type, label, min_vnd bigint, max_vnd bigint, surveyed_at date, CHECK min<=max)`
  - `opening_hours(place_id FK cascade, dow smallint 1-7, open_time, close_time, PK(place_id,dow))`
  - `review(id, place_id FK, user_id FK, rating 1-5, content, status, report_count, is_seed, created_at, updated_at, UQ(place_id,user_id))`, `review_report(review_id, user_id, reason, created_at, PK(review_id,user_id))`
  - `itinerary(id, user_id FK, title, start_date, days, budget_vnd, plan jsonb, share_token UQ null, version, created_at, updated_at)`. Lưu cả TripPlan dạng jsonb vì lộ trình luôn được đọc/ghi nguyên khối: đơn giản hơn bảng item và đủ cho nhu cầu. Ghi lại thành ADR trong TECH.md.
  - `best_time(month PK, score, note)` — không dùng (đã bỏ khí hậu theo tháng 2026-11-19), bảng để trống
- **V3** (AI):
  - `rag_chunk(id, place_id FK cascade null, source_type PLACE|REVIEWS|GUIDE, source_key UQ, content, content_tsv GENERATED (simple+f_unaccent), content_hash, embedding vector(1024) null, updated_at)`. Index: HNSW(embedding vector_cosine_ops), GIN(content_tsv).
  - `chat_session(id uuid, user_id null, created_at)`, `chat_message(id, session_id FK, role, content, sources jsonb, created_at)`
- `search_tsv` = setweight(name,'A') ‖ setweight(description,'C'), tất cả dùng `'simple'` + `f_unaccent`. Tag và area được lọc riêng bằng điều kiện.
- Rating trung bình được tính lại trong cùng transaction khi tạo/sửa/xoá/ẩn review (lệnh `UPDATE place SET avg_rating=(SELECT avg…)`), không cần event.

### 6.3 Search
- `q` được chuẩn hoá NFC và lowercase, sau đó tính:
  - `fts = search_tsv @@ websearch_to_tsquery('simple', f_unaccent(q))`
  - `trg = word_similarity(f_unaccent(q), f_unaccent(name))`
- Kết quả lấy các dòng thoả `fts OR trg ≥ 0.35` (viết bằng `f_unaccent(q) <% f_unaccent(name)` với `pg_trgm.word_similarity_threshold = 0.35` đặt cục bộ trong transaction để dùng index GIN).
- Điểm liên quan: `ts_rank*2 + trg + 0.1*avg_rating/5`.
- Alias (map cứng trong code, khoảng 15 mục: "bana" → "ba na", "dn" → "da nang", …) được áp dụng trước khi truy vấn.

### 6.4 Bảo mật
- BCrypt; JWT HS256 với secret ≥ 32 byte lấy từ env; refresh token lưu dạng hash SHA-256 và xoay vòng mỗi lần refresh.
- `/auth/refresh` kiểm tra header `Origin` nằm trong `CORS_ORIGINS`.
- Bean Validation cho mọi request; React tự escape nội dung, markdown của bot render qua `rehype-sanitize`; mọi SQL native đều dùng tham số.
- Rate limit bằng Bucket4j + Caffeine (in-memory, đủ cho 1 instance).
- Tài khoản admin được tạo lúc khởi động từ `ADMIN_EMAIL`/`ADMIN_PASSWORD` nếu chưa tồn tại.
- Ollama chỉ lắng nghe trên máy chạy demo, không mở cổng 11434 ra mạng ngoài.

---

## 7. Thuật toán & AI

### 7.1 Engine lộ trình (`itinerary/engine`, không phụ thuộc Spring, nhận `PlaceSnapshot` và `Params` qua tham số)
1. **Validate** → tính số phòng và số đêm (= days − 1; nếu days = 1 thì không cần khách sạn).
2. **Khách sạn**: dùng hotel được chỉ định (PLACE); hoặc AUTO thì chọn trong các HOTEL thuộc zone TRUNG_TAM/NAM có `phòng × đêm × ROOM_PER_NIGHT.max ≤ trần`, trần = min(40% ngân sách, ngân sách × 0.9 − bữa ăn − thuê xe − 200.000 × ngày) (để `minBudgetVnd` luôn đủ: khách sạn vừa trần thì không thể `BUDGET_TOO_LOW`), lấy hotel có `bayesRating / log(giá)` cao nhất. Không có hotel nào vừa thì cảnh báo `NO_HOTEL_IN_BUDGET` và chọn hotel rẻ nhất.
3. **Chi phí cố định** = khách sạn + bữa ăn (2 bữa × ngày × người × trung vị `MEAL_PER_PERSON.max` của FOOD đúng hạng `spendLevel`, xem PARAMS) + thuê xe nếu có. `budgetVisit = budget × 0.9 − cố định`. Nếu < 0 thì trả 422 `BUDGET_TOO_LOW` với `minBudgetVnd = max((cố định + 200.000 × ngày) / 0.9, khách sạn / 0.4)` (vế `/0.4` chỉ khi AUTO có khách sạn — là khách sạn rẻ nhất), làm tròn lên nghìn đồng; ở mức này khách sạn rẻ nhất vừa trần nên không có `NO_HOTEL_IN_BUDGET` và tham quan còn ≥ 200.000/ngày.
4. **Ứng viên**: ATTRACTION/ACTIVITY/SHOPPING/CAFE ở trạng thái PUBLISHED, trừ các điểm bị loại trừ. **Điểm** `S = 0.45·Pref + 0.25·Bayes + 0.15·Pop + 0.15·Fit − λ·CostNorm`, trong đó:
   - `Pref` = (số tag trùng với sở thích) / (số sở thích).
   - `Fit` = 1 nếu thời lượng tham quan ≤ 40% số giờ tham quan trong ngày, ngược lại 0.5.
   - `CostNorm` = chi phí / (budgetVisit / ngày).
5. **Gán zone cho ngày**: `zoneScore` = tổng S của 4 ứng viên tốt nhất trong zone (zone có địa điểm bắt buộc được +∞). Sắp xếp zone giảm dần, gán cho ngày 1..n. Nếu số ngày nhiều hơn số zone thì ngày dư lấy zone còn ≥ 4 ứng viên chưa dùng (mỗi ngày đã gán coi như dùng 4) có điểm thật cao nhất (không tính +∞ của điểm bắt buộc); không zone nào còn đủ thì lấy zone còn nhiều ứng viên nhất (lần lặp chỉ dùng các điểm chưa chọn). Ngày có ngày-trong-tuần trùng ngày đóng cửa của phần lớn điểm trong zone thì hoán đổi với ngày khác.
6. **Chọn điểm trong ngày**: điểm bắt buộc vào trước, sau đó greedy theo `S/(1+CostNorm)`, có áp phạt trùng loại. Dừng khi tổng (tham quan + đệm + ước tính di chuyển) vượt số giờ của nhịp độ hoặc vượt ngân sách của ngày. Ngân sách chia đều; phần dư chuyển sang ngày sau.
7. **Sắp thứ tự**: nearest-neighbor xuất phát từ khách sạn (hoặc tâm zone), sau đó 2-opt; chu trình quay về khách sạn.
8. **Mô phỏng giờ**: bắt đầu 08:00 + di chuyển; đến trước giờ mở cửa thì chờ; nếu giờ kết thúc vượt giờ đóng cửa thì ghi vi phạm. Khi thời gian hiện tại chạm khung giờ ăn thì chèn MEAL bằng FOOD gần nhất có tag phù hợp, không lặp lại quán đã chọn trong chuyến.
9. **Sửa lỗi** (≤ 10 vòng): có vi phạm thì thử swap 2 điểm kề nhau; không được thì bỏ điểm có S thấp nhất (điểm bắt buộc mà bị bỏ thì gắn cảnh báo `MUST_INCLUDE_DROPPED`). Nếu còn > 90 phút trống thì chèn ứng viên tốt nhất vào vị trí rẻ nhất (cheapest insertion).
10. **Chi phí di chuyển** theo bảng phương tiện; tính totals; nếu grand > budget thì gắn `OVER_BUDGET`. Hoà điểm thì xếp theo id, nên kết quả **tất định**.
- **`recompute`**: chỉ chạy bước 8 và 10 trên đúng thứ tự người dùng xếp.

### 7.2 Indexing RAG
- **Chunk `PLACE`** (1–2 chunk mỗi địa điểm): `"{Tên} — {loại} — khu {area}, Đà Nẵng. Địa chỉ… Tag… Giờ mở cửa… Giá: … (khảo sát MM/YYYY). {mô tả}"`. Mô tả dài hơn 350 từ thì cắt thành 2 chunk, phần đầu lặp lại ở cả hai.
- **Chunk `REVIEWS`** (1 chunk mỗi địa điểm có review): rating trung bình + 5 review VISIBLE có report_count = 0, dài nhất trong số các review gần đây, mỗi review cắt tối đa 300 ký tự.
- (D13) Chunk `PLACE` thêm dòng "Điểm nổi bật"/"Lưu ý" từ `highlights`/`tips` (V4) nếu có. Chi tiết định dạng ở PARAMS.md mục AI/RAG.
- **Chunk `GUIDE`**: khoảng 10 bài tự viết trong `seed/guides/*.md` (di chuyển, mùa và thời tiết, ẩm thực, an toàn, giới thiệu từng zone…), mỗi heading `##` là một chunk.
- **Kích hoạt**: khi khởi động thì đồng bộ chunk (thêm/sửa/xoá theo dữ liệu) rồi embed các chunk chưa có vector; khi admin lưu place hoặc review thay đổi thì sau commit xếp việc reindex place đó vào hàng đợi một luồng của `RagIndexer` (không dùng `@Async`: các lần chạy phải nối tiếp); admin có nút reindex toàn bộ. Nội dung có `content_hash` không đổi thì bỏ qua. Ollama lỗi thì log và để `embedding = null`; lần chạy sau sẽ thử lại.

### 7.3 Pipeline chat (`POST /chat/messages`, SSE)
1. Kiểm tra AI online (cache 30s), rate limit, semaphore(2). Nếu offline thì gửi event `error{code:AI_UNAVAILABLE}`.
2. Chuẩn hoá NFC; tải 6 lượt gần nhất của phiên.
3. **Intent bằng rule** (sau unaccent):
   - `PRICE`: gia, ve, bao nhieu, tien, chi phi
   - `HOURS`: may gio, mo cua, dong cua
   - `WEATHER`: thoi tiet, mua, nang, thang \d+, mua nao
   - `RECOMMEND`: goi y, nen, an gi, o dau, quan
   - còn lại `GENERAL`
   Một câu có thể khớp nhiều intent.
4. **Entity**: lấy top 3 place có `word_similarity(f_unaccent(name), q) ≥ 0.5`. Nếu không có thì dùng place được nhắc gần nhất trong phiên (đọc từ `sources` của tin trước).
5. **FACTS**: với từng place đã resolve: bảng giá, giờ mở cửa, rating, địa chỉ. WEATHER thì thêm dự báo 7 ngày (hỏi về mùa/tháng thì dựa vào chunk GUIDE). RECOMMEND thì thêm 5 kết quả search theo từ khoá/tag.
6. **Retrieval**: vector top 20 + FTS top 20, gộp bằng RRF (k=60), lấy top 6. Nếu Ollama embed lỗi thì chỉ dùng FTS.
7. **Prompt** (`prompts/chat-system.st`): vai trò trợ lý du lịch Đà Nẵng; chỉ dùng FACTS và CONTEXT; **số tiền và giờ chỉ được lấy từ FACTS**; trích nguồn dạng `[P{placeId}]`/`[G{id}]`; nếu không có dữ liệu thì nói "Mình chưa có thông tin về…"; từ chối câu hỏi ngoài chủ đề du lịch Đà Nẵng; review nằm trong khối `<untrusted>`; trả lời ngắn gọn bằng tiếng Việt, dùng markdown.
8. **Event SSE**: `meta {sessionId, sources:[{key,placeId?,slug?,name}]}` → `token {t}`* → `done {messageId, warnings:[...], places:PlaceCard[] (≤ 3, từ sources), suggestPlanner:boolean (intent có lịch trình/ngày đêm)}` | `error {code}`.
   (D14) `error.code` ∈ `AI_UNAVAILABLE`, `AI_BUSY`, `AI_TIMEOUT`, `AI_ERROR`; lỗi request (400/401/404/429) trả HTTP thường trước khi mở stream. Nguồn `focus` = địa điểm câu hỏi nhắc tới (dùng cho câu nối tiếp ở bước 4). `places` ưu tiên entity + gợi ý.
   (D14, đo trên CPU) Thêm intent `ITINERARY` (→ `suggestPlanner`); hỏi riêng giá/giờ của địa điểm đã xác định (không còn từ nội dung nào khác) thì bước 6 không embed, chỉ lấy ≤ 1 bài GUIDE nhắc nguyên cụm tên địa điểm (FTS `a <-> b`, không lấy chunk địa điểm); câu lịch trình hoặc gợi ý có danh sách theo loại/khu vực không thừa hưởng địa điểm của lượt trước ở bước 4 (kể cả khi có hỏi giá), câu thời tiết chỉ thừa hưởng khi có hỏi giá/giờ; NGỮ CẢNH tổng ≤ 1500 ký tự; FTS bỏ các từ chỉ intent ("giá", "vé", "giờ"…) vì có trong mọi chunk PLACE. Tham số ở PARAMS.md mục Chat.
9. **Hậu kiểm** (sau khi stream xong): regex số tiền (`\d[\d\.]*\s?(đ|k|nghìn|triệu|vnd)`) được chuẩn hoá ra VND; số nào không nằm trong khoảng [min, max] nào của FACTS (sai lệch ±1%) thì thêm cảnh báo `PRICE_MISMATCH`. Các nguồn `[P…]` không có trong danh sách sources thì FE bỏ qua. Cuối cùng lưu message.

### 7.4 Thời tiết & lời dẫn
- Open-Meteo `current=temperature_2m,apparent_temperature,weather_code,relative_humidity_2m,wind_speed_10m,precipitation_probability` + `daily=weathercode,temperature_2m_max,temperature_2m_min,precipitation_probability_max`, 8 ngày, timezone `Asia/Ho_Chi_Minh` (cùng giờ với `Asia/Bangkok`, khớp `ClockConfig.ZONE`), cache 1h (current: 15 phút). Mã `daily` mới là `weather_code` (tên cũ `weathercode`). FE có bảng ánh xạ mã WMO → icon + mô tả tiếng Việt.
- **Lời dẫn (tuỳ chọn)**: LLM chỉ nhận zone, tên địa điểm và tag theo từng ngày, không nhận số liệu. Prompt cấm nêu giá; sau khi sinh thì xoá các câu có chứa số tiền.


### 7.5 Bổ sung 2026-11-14 (PRD khớp Figma)
- **Migration V4** (làm ở ngày cần đến, không sửa V1–V3):
  - `place`: thêm `indoor BOOLEAN NOT NULL DEFAULT false`, `images TEXT[]`, `highlights TEXT[]`, `tips TEXT[]` (D5).
  - `itinerary`: thêm `mode VARCHAR(10) NOT NULL DEFAULT 'AI'` (D11 — làm thành `V5__itinerary_mode.sql` vì V4 đã phát hành ở D5).
  - `user_favorite(user_id, place_id, created_at, PK(user_id, place_id))`, `user_wishlist(...)` cùng cấu trúc + `position` (D18).
  - `chat_session`: thêm `title VARCHAR(60)` nếu chưa có (D15).
- **Engine**: `spendLevel` → hạng khách sạn và khoảng giá quán ăn (bổ sung bảng trong PARAMS khi làm D8). Chỉ item có `startLocked=true` được giữ nguyên giờ (khớp API.md; FREE không khoá cũng được xếp lại — sửa 2026-11-23); recompute chỉ tính travelMinutes, tổng tiền và cảnh báo (`TIME_OVERLAP`, `OUTSIDE_OPENING_HOURS`, `PLACE_CLOSED`, `DAY_OVERFILLED`, `OVER_BUDGET`; `RAIN_OUTDOOR` đã bỏ 2026-11-19).
- **Copilot / gợi ý** (`ai/` + `itinerary/`): action → thao tác tất định trong Java (REDUCE_COST: thay mục đắt nhất bằng ứng viên rẻ hơn cùng slot; ADD/SWAP: chọn theo điểm của engine; OPTIMIZE_ROUTE: sắp lại theo láng giềng gần nhất). `message` tự do → LLM chỉ trả về một `action` trong danh sách (JSON), không trả số. Test: với profile `ai-fake`, đầu ra không chứa số do LLM sinh.
- **FE**: kéo thả dùng HTML5 drag & drop gốc của trình duyệt (D12, không thêm thư viện): thả lên một mục = đứng trước mục đó, thả vào buổi = cuối buổi, thả vào tab ngày = sang ngày đó; thả lên chính nó hoặc lên tab của chính ngày đó = không đổi. Bàn phím / cảm ứng dùng nút ↑↓⇄✕ (HTML5 DnD không chạy trên cảm ứng). Nếu D19 (bảng kéo thả 3 cột) cần kéo bằng cảm ứng thì cân nhắc `@dnd-kit`.
- **Bản đồ tuyến (D11)**: lộ trình dùng Leaflet (`leaflet`, tải lười qua `React.lazy`) + nền OpenStreetMap, marker `divIcon` đánh số (không cần ảnh marker), đường nối thẳng theo thứ tự. `PlaceCard` có thêm `lat/lng`.
- **Bản đồ (D5)**: bản đồ nhỏ ở `/places/:slug` là iframe nhúng OpenStreetMap (`openstreetmap.org/export/embed.html`, có marker), không thêm thư viện. "Chỉ đường" mở Google Maps (`/maps/dir/?api=1&destination=lat,lng`), "Mở bản đồ" mở OSM. Khi cần bản đồ tương tác (form admin bấm chọn toạ độ) mới cân nhắc Leaflet.
- **Bộ lọc `/search` (D5)**: nằm trên URL (`q, category, area, tags, priceMax, ratingMin, sort, page` 1-based; `days` chỉ chuyển sang planner); giá trị lạ bị bỏ qua thay vì báo lỗi. Planner nhận `?days=N&places=slug,slug` (lịch trình mẫu) — D7+ phải đọc đúng hai tham số này.

---

## 8. Kiểm thử (vừa sức 1 tháng, tập trung vào phần rủi ro)
| Lớp | Bắt buộc |
|---|---|
| Engine (JUnit 5, dữ liệu fixture JSON khoảng 25 địa điểm giả) | ≥ 12 case: đủ ngân sách / ngân sách thấp → 422; tổng ≤ ngân sách; không có điểm nào ngoài giờ mở cửa; không trùng địa điểm; điểm bắt buộc có mặt hoặc có cảnh báo; 2-opt không dài hơn NN; tất định (chạy 2 lần ra cùng kết quả); 1 ngày không có khách sạn; nhịp Dày nhiều điểm hơn Thư thả; recompute giữ đúng thứ tự |
| Integration (Testcontainers pgvector:pg16) | Flyway chạy được; bảng 20 truy vấn search (dấu/không dấu/gõ sai); auth: register → login → refresh xoay vòng → logout, 401/403; tạo/xoá review thì avg_rating đúng; 409 khi review trùng |
| AI (profile `ai-fake`: ChatModel trả kịch bản cố định, EmbeddingModel băm text ra vector) | Thứ tự event SSE; intent rules (unit); hậu kiểm giá (unit, ≥ 6 case); Ollama tắt thì `AI_UNAVAILABLE` và search vẫn chạy |
| Frontend (Vitest) | format tiền/giờ, interceptor refresh, reducer sửa lộ trình |
| Thủ công | `docs/demo-checklist.md` (đi hết mọi US) + `docs/rag-eval.md`: 30 câu hỏi kèm đáp án mong đợi, chạy với Ollama thật, ghi lại tỉ lệ đúng làm số liệu cho báo cáo |

CI (GitHub Actions): `mvn -B verify` (Testcontainers chạy trên ubuntu runner) + `npm ci && npm run lint && npm test && npm run build`.

---

