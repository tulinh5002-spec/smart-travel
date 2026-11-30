# Smart Travel Đà Nẵng — Kế hoạch triển khai (1 người, 4 tuần)

> Khi bắt đầu code (Ngày 1), file này được tách thành `smart-travel/docs/`: `PRD.md` (mục 1–3), `PARAMS.md` (mục 4), `API.md` (mục 5), `TECH.md` (mục 6–8), `BACKLOG.md` (mục 9), `SETUP.md` (mục 10).

## 0. Context
Đồ án: website du lịch thông minh cho **TP Đà Nẵng** (sau sáp nhập 07/2025 gồm cả Hội An, Mỹ Sơn, Cù Lao Chàm). Một người làm trong 4 tuần (20 ngày làm việc, có AI hỗ trợ code). Mục tiêu demo là một sản phẩm chạy thật end-to-end: tìm kiếm và xem địa điểm, giá, review; lộ trình tối ưu theo chi phí, sở thích và thời gian; chatbot RAG chạy model local, trả lời dựa trên DB.

**Stack**: React + Vite + TS + Tailwind + shadcn/ui · Java 21 + Spring Boot 3 + Spring AI · PostgreSQL 16 + pgvector + unaccent + pg_trgm + Flyway · Ollama (`qwen2.5:7b-instruct`, `bge-m3`) · Docker Compose · Maven.

**Nguyên tắc cốt lõi**: lộ trình do thuật toán Java tính, LLM **không bao giờ là nguồn của con số** (giá, giờ, tổng tiền). Website vẫn chạy được khi Ollama tắt (chỉ chat bị tắt).

---

## 1. Phạm vi

### Trong phạm vi (MVP)
| Epic | Nội dung |
|---|---|
| E1 Tài khoản | Đăng ký, đăng nhập, đăng xuất bằng email + mật khẩu (không xác thực email). Role USER/ADMIN |
| E2 Khám phá | Trang chủ; tìm kiếm có dấu/không dấu kèm bộ lọc; trang chi tiết (giá, giờ mở cửa, review, bản đồ nhỏ, gần đây); trang bản đồ |
| E3 Review | Viết/sửa/xoá review của mình (1 review mỗi địa điểm), báo cáo review; rating trung bình |
| E4 Lộ trình | Form tạo lộ trình → thuật toán sinh kết quả → xem theo ngày + bản đồ tuyến → lưu, sửa (đổi thứ tự/xoá/thêm, tính lại), chia sẻ qua link, in/PDF bằng trình duyệt |
| E5 Chatbot | Widget chat có stream, RAG kết hợp FACTS từ DB, trích nguồn, cảnh báo giá |
| E6 Thời tiết | Dự báo 7 ngày (Open-Meteo) + điểm "thời điểm nên đi" theo tháng |
| E7 Admin | CRUD địa điểm (kèm giá, giờ mở cửa, tag), ẩn/hiện review, khoá user, thống kê số lượng, reindex AI |

### Ngoài phạm vi (không làm trong 1 tháng)
Đa tỉnh; upload ảnh; đăng nhập Google; xác thực email; đa ngôn ngữ; kéo thả (thay bằng nút ↑↓); PDF render phía server; SSR/SEO; CI/CD tự động deploy; Prometheus/k6; audit log; import CSV qua UI; thông báo/email; thanh toán/đặt chỗ.

### Thứ tự cắt bớt nếu bị trễ
(1) lời dẫn AI cho lộ trình → (2) thống kê admin → (3) trang `/map` riêng (giữ bản đồ trong trang chi tiết/lộ trình) → (4) sửa lộ trình (chỉ còn xem/lưu/chia sẻ) → (5) thời tiết trong planner.

---

## 2. User stories & tiêu chí nghiệm thu (AC)

**E1 — Tài khoản**
- **US1.1 Đăng ký**: email hợp lệ, mật khẩu ≥ 8 ký tự gồm chữ và số, tên hiển thị 2–50 ký tự. AC: email trùng thì báo "Email đã được sử dụng" (409 `EMAIL_TAKEN`); thành công thì tự đăng nhập và quay về trang trước đó.
- **US1.2 Đăng nhập/đăng xuất**: sai thông tin thì báo chung "Email hoặc mật khẩu không đúng" (không tiết lộ email có tồn tại không); quá 5 lần/phút thì 429. Reload trang vẫn giữ đăng nhập (refresh cookie 7 ngày). Đăng xuất thì thu hồi refresh token.
- **US1.3 Phân quyền**: chưa đăng nhập mà vào trang cần đăng nhập thì chuyển tới `/login?next=...`. USER vào `/admin` thì thấy trang 403.

**E2 — Khám phá**
- **US2.1 Tìm kiếm**: "ba na", "Bà Nà", "bana" đều ra Bà Nà Hills trong top 3. Bộ lọc gồm loại, khu vực, tag, giá tối đa, rating tối thiểu, sắp xếp (liên quan / rating / giá tăng). Bộ lọc nằm trên URL nên share link được. 12 kết quả mỗi trang. Không có kết quả thì hiện gợi ý xoá bớt bộ lọc.
- **US2.2 Gợi ý khi gõ**: sau 2 ký tự, debounce 250ms, hiện tối đa 8 gợi ý (tên + khu vực); Enter thì mở trang kết quả.
- **US2.3 Chi tiết địa điểm**: ảnh, tên, loại, khu vực, địa chỉ, rating (số lượt), tag, mô tả, bảng giá (nhãn, min–max, "khảo sát tháng MM/YYYY"), giờ mở cửa 7 ngày (đánh dấu hôm nay, trạng thái "Đang mở/Đã đóng"), bản đồ nhỏ, 6 địa điểm gần nhất (kèm km), danh sách review. Nút "Hỏi AI về địa điểm này" mở chat có điền sẵn câu hỏi.
- **US2.4 Bản đồ**: marker có cluster, màu theo loại; bấm vào thì hiện popup (tên, rating, giá từ, link). Lọc theo loại và khu vực.

**E3 — Review**
- **US3.1 Viết review**: cần đăng nhập; chấm 1–5 sao, nội dung 10–1000 ký tự. Mỗi user một review cho mỗi địa điểm; nếu đã có review thì nút chuyển thành "Sửa review". Rating trung bình cập nhật ngay sau khi gửi.
- **US3.2 Báo cáo**: mỗi user báo cáo một review tối đa một lần; review đạt ≥ 3 báo cáo thì tự ẩn và chờ admin. Không được báo cáo review của chính mình.
- **US3.3 Hiển thị**: sắp xếp mới nhất / rating cao / rating thấp, 10 review mỗi trang; nội dung hiển thị dạng text thuần (không render HTML).

**E4 — Lộ trình**
- **US4.1 Tạo lộ trình**: form một trang gồm: ngày bắt đầu, số ngày (1–5), số người lớn (1–10) / trẻ em (0–10), ngân sách tổng (VND, ≥ 500.000), sở thích (chọn 1–5 tag), nhịp độ (Thư thả/Vừa/Dày), phương tiện (Đi bộ+Grab / Xe máy thuê / Ô tô Grab), khách sạn (tự chọn / chọn cụ thể / không cần), địa điểm bắt buộc (tối đa 5), địa điểm loại trừ. AC: kết quả trả về dưới 1 giây; có tổng chi phí chia theo lưu trú/ăn/vé/di chuyển; mọi điểm nằm trong giờ mở cửa; tổng ≤ ngân sách, nếu vượt thì có cảnh báo rõ ràng; ngân sách quá thấp thì báo "Ngân sách tối thiểu khoảng X đ".
- **US4.2 Xem lộ trình**: tab theo ngày; timeline gồm giờ, tên, loại (tham quan/ăn/khách sạn), thời gian di chuyển từ điểm trước, chi phí; bản đồ có đường nối theo thứ tự; thời tiết dự báo của ngày đó (nếu trong vòng 7 ngày tới) hoặc đánh giá theo tháng; danh sách cảnh báo.
- **US4.3 Lưu**: cần đăng nhập (nếu chưa thì đăng nhập xong quay lại và giữ kết quả). Có trang "Lộ trình của tôi" (tên, ngày, số ngày, tổng tiền).
- **US4.4 Sửa**: nút ↑↓ để đổi thứ tự trong ngày, chuyển một mục sang ngày khác, xoá mục, thêm địa điểm (ô tìm kiếm). Sau mỗi lần sửa thì gọi `recompute` để tính lại giờ, tiền và cảnh báo. Lưu kèm `version`: nếu đã bị sửa ở tab khác thì báo 409 và yêu cầu tải lại.
- **US4.5 Chia sẻ**: bật/tắt link chia sẻ; người có link xem được (chỉ đọc) mà không cần đăng nhập; tắt chia sẻ thì link trả về 404.
- **US4.6 In/PDF**: nút "In / Lưu PDF" dùng CSS `@media print` (ẩn header và nút, mỗi ngày một trang); tiếng Việt hiển thị đúng.

**E5 — Chatbot**
- **US5.1 Hỏi đáp**: widget ở mọi trang và trang `/chat`. Token đầu tiên xuất hiện trong vòng 3 giây (có GPU), câu trả lời hiện dần. Câu trả lời có thẻ nguồn bấm được (mở trang địa điểm).
- **US5.2 Đúng dữ liệu**: hỏi giá, giờ mở cửa hay rating thì con số phải khớp DB 100%. Nếu trong câu trả lời có số tiền không khớp FACTS thì hiện banner "Giá có thể chưa chính xác, xem chi tiết tại…".
- **US5.3 Ngoài phạm vi**: câu hỏi không liên quan du lịch Đà Nẵng, hoặc DB không có dữ liệu, thì bot nói rõ là không có thông tin, không bịa.
- **US5.4 Ngữ cảnh**: nhớ 6 lượt gần nhất trong phiên; hiểu câu nối tiếp như "còn giờ mở cửa thì sao?" (lấy địa điểm vừa nhắc).
- **US5.5 Khi AI tắt**: widget hiện "Trợ lý AI đang bảo trì", ô nhập bị khoá; phần còn lại của website vẫn chạy bình thường.
- **US5.6 Giới hạn**: khách tối đa 20 tin/giờ, user 60 tin/giờ; vượt thì 429 kèm thông báo.

**E6 — Thời tiết**
- **US6.1**: trang chủ có dự báo 7 ngày (icon, nhiệt độ min/max, xác suất mưa) và đánh giá tháng hiện tại (1–5 sao + ghi chú). Open-Meteo lỗi thì ẩn khối thời tiết, không làm lỗi cả trang.

**E7 — Admin**
- **US7.1 Địa điểm**: bảng có tìm kiếm, lọc theo trạng thái; form tạo/sửa gồm thông tin, toạ độ (chọn trên bản đồ), tag, giá (nhiều dòng), giờ mở cửa 7 ngày; chuyển trạng thái DRAFT/PUBLISHED. Lưu xong thì địa điểm được reindex AI tự động (bất đồng bộ).
- **US7.2 Review**: lọc "bị báo cáo"/"đã ẩn"; ẩn hoặc hiện lại review.
- **US7.3 User**: danh sách, khoá/mở khoá. User bị khoá không đăng nhập được.
- **US7.4 Dashboard**: số địa điểm, user, review, lộ trình, tin chat trong 7 ngày; trạng thái AI (online/offline, số chunk, số chunk chưa embed); nút "Reindex toàn bộ".

---

## 3. Wireframe (text)

**Layout chung**: Header `[Logo] Khám phá | Lập lộ trình | Bản đồ | [Đăng nhập]/[Avatar▾: Lộ trình của tôi, Admin, Đăng xuất]` · Footer · bong bóng chat 💬 ở góc phải dưới. Mobile: menu hamburger, bộ lọc dạng drawer.

```
/  TRANG CHỦ
┌──────────────────────────────────────────────────────────┐
│  Khám phá Đà Nẵng                                        │
│  [🔍 Tìm địa điểm, món ăn, khu vực...        ] [Tìm]     │
│  (Trung tâm)(Sơn Trà)(Ngũ Hành Sơn)(Bà Nà)(Hội An)(...)  │
├───────────────────────────┬──────────────────────────────┤
│ Thời tiết 7 ngày          │ Tháng 11: ★★☆☆☆ Mùa mưa bão,│
│ ☀32° ⛅30° 🌧28° ...      │ hạn chế đi biển, Cù Lao Chàm│
├───────────────────────────┴──────────────────────────────┤
│ Nổi bật                                                  │
│ [ảnh][ảnh][ảnh]  card: Tên · Khu vực · ★4.6 (120) · Từ 0đ│
│ [ảnh][ảnh][ảnh]                                          │
│        [ ✨ Tạo lộ trình bằng AI ]                         │
└──────────────────────────────────────────────────────────┘

/search?q=&category=&area=&tags=&priceMax=&ratingMin=&sort=&page=
┌─────────────┬────────────────────────────────────────────┐
│ BỘ LỌC      │ [🔍 q.............]   [Danh sách|Bản đồ]   │
│ Loại   ☐☐☐  │ Tìm thấy 23 địa điểm      Sắp xếp [Liên quan▾]
│ Khu vực ☐☐  │ ┌card┐ ┌card┐ ┌card┐                       │
│ Tag (chip)  │ └────┘ └────┘ └────┘   ... 12/trang        │
│ Giá ≤ [——●] │ « 1 2 3 »                                  │
│ Rating ≥ ★3 │ (rỗng: "Không tìm thấy" + [Xoá bộ lọc])    │
│ [Xoá lọc]   │                                            │
└─────────────┴────────────────────────────────────────────┘

/places/:slug
┌──────────────────────────────────────────────────────────┐
│ [Ảnh lớn]                                                │
│ Bà Nà Hills · Điểm tham quan · Bà Nà–Hòa Vang  ★4.5 (210)│
│ #thiên-nhiên #check-in #gia-đình   📍địa chỉ  🟢Đang mở   │
│ [➕ Thêm vào lộ trình] [💬 Hỏi AI]                         │
├────────────────────────────┬─────────────────────────────┤
│ Mô tả...                   │ GIÁ (khảo sát 10/2026)      │
│                            │ Vé người lớn 850k–900k      │
│ REVIEW  [Viết review]      │ Vé trẻ em    700k           │
│ Sắp xếp [Mới nhất▾]        │ GIỜ MỞ CỬA                  │
│ ★★★★★ An · 2 ngày trước    │ T2–CN 07:00–22:00 (hôm nay) │
│ nội dung...      [Báo cáo] │ [Bản đồ nhỏ]                │
│ « 1 2 »                    │ GẦN ĐÂY: 6 mục (km)         │
└────────────────────────────┴─────────────────────────────┘

/planner
┌──────────────────────────────────────────────────────────┐
│ Ngày đi [📅]  Số ngày [3▾]  Người lớn [2] Trẻ em [0]     │
│ Ngân sách [ 6.000.000 ] đ                                │
│ Sở thích (1–5): (biển)(ẩm thực)(lịch sử)(check-in)...    │
│ Nhịp độ ( )Thư thả (•)Vừa ( )Dày                         │
│ Di chuyển (•)Xe máy thuê ( )Ô tô Grab ( )Đi bộ+Grab      │
│ Khách sạn (•)Tự chọn ( )Chọn cụ thể [🔍] ( )Không cần    │
│ Bắt buộc đi [🔍 + chip]   Loại trừ [🔍 + chip]           │
│                     [ ✨ Tạo lộ trình ]                    │
└──────────────────────────────────────────────────────────┘
   → Gửi xong thì hiển thị kết quả dạng ItineraryView (chưa lưu) + [Lưu lộ trình]

ItineraryView  (/itineraries/:id, /share/:token, preview)
┌──────────────────────────────────────────────────────────┐
│ Đà Nẵng 3 ngày · 2 người · 15–17/11  [Lưu][Chia sẻ][In]  │
│ Tổng 5.640.000đ / 6.000.000đ  ▓▓▓▓▓▓▓▓░ (lưu trú|ăn|vé|đi)│
│ ⚠ Cảnh báo (nếu có)                                      │
│ [Ngày 1][Ngày 2][Ngày 3]          🌧 27–30°C, mưa 60%     │
├────────────────────────────┬─────────────────────────────┤
│ 08:00 🏨 Khách sạn X       │                             │
│   ↓ 15 phút                │      BẢN ĐỒ TUYẾN           │
│ 08:15–10:15 🏛 Ngũ Hành Sơn │   (marker đánh số 1..n,     │
│   40.000đ  [↑][↓][⇄][✕]    │    polyline theo thứ tự)    │
│ 11:45–12:45 🍜 Mì Quảng Y   │                             │
│ ...                        │                             │
│ [+ Thêm địa điểm]          │                             │
├────────────────────────────┴─────────────────────────────┤
│ ✨ Giới thiệu của AI (stream, có thể có hoặc không)        │
└──────────────────────────────────────────────────────────┘
   ⇄ = chuyển sang ngày khác. Ở chế độ chia sẻ/in thì ẩn các nút sửa.

Chat widget (360×520, mobile thì toàn màn hình)
┌ Trợ lý du lịch Đà Nẵng        [↗ mở trang][✕] ┐
│ Gợi ý: (Vé Bà Nà bao nhiêu?)(Ăn gì ở Hội An?) │
│ 🧑 Vé Bà Nà bao nhiêu?                         │
│ 🤖 Vé người lớn 850.000–900.000đ [P3]...▌      │
│   [📍 Bà Nà Hills]  (thẻ nguồn)                │
│   ⚠ Giá có thể chưa chính xác... (nếu có)      │
│ [Nhập câu hỏi...                    ] [Gửi]    │
└────────────────────────────────────────────────┘

/admin  (sidebar: Tổng quan | Địa điểm | Review | Người dùng)
 Tổng quan: 5 thẻ số liệu + AI: 🟢 online · 312 chunk · 0 chưa embed [Reindex]
 Địa điểm: [🔍][Trạng thái▾][+ Thêm]  bảng: Tên|Loại|Khu vực|★|Trạng thái|Sửa
 Form: Thông tin | Toạ độ (bản đồ click) | Tag | Giá (+dòng) | Giờ mở cửa 7 dòng | [Lưu]
```

---

## 4. Tham số nghiệp vụ & enum (`PARAMS.md`, nằm trong `application.yml` dưới `app.*`)

**Enum**
- `category`: `ATTRACTION` (tham quan), `FOOD` (ăn uống), `CAFE`, `HOTEL`, `ACTIVITY` (vui chơi/trải nghiệm), `SHOPPING`.
- `price_type`: `TICKET_ADULT`, `TICKET_CHILD`, `MEAL_PER_PERSON`, `ROOM_PER_NIGHT`, `SERVICE` (cáp treo, thuê thuyền… có `label` riêng).
- `place.status`: `DRAFT`, `PUBLISHED`. `review.status`: `VISIBLE`, `HIDDEN`. `role`: `USER`, `ADMIN`. `item_type`: `HOTEL`, `VISIT`, `MEAL`.
- **Tag** (slug): `bien`, `thien-nhien`, `lich-su`, `van-hoa`, `tam-linh`, `am-thuc`, `check-in`, `gia-dinh`, `mao-hiem`, `ve-dem`, `mua-sam`, `mien-phi`.
- **Area → zone**:

| Zone (1 ngày) | Area | Ghi chú |
|---|---|---|
| `TRUNG_TAM` | Hải Châu, Sơn Trà, Liên Chiểu–Hải Vân | Gồm khu trung tâm và bán đảo Sơn Trà |
| `NAM` | Ngũ Hành Sơn, Hội An | Tuyến Ngũ Hành Sơn sáng → Hội An chiều tối |
| `BA_NA` | Bà Nà–Hòa Vang | Một ngày trọn |
| `MY_SON` | Mỹ Sơn | Nửa ngày, có thể ghép thêm Hội An |
| `CU_LAO_CHAM` | Cù Lao Chàm | Một ngày trọn, đi tàu |

**Tham số lộ trình**
| Tham số | Giá trị |
|---|---|
| Khung giờ ngày | 08:00–21:00 |
| Nhịp độ: số giờ tham quan / đệm mỗi điểm | Thư thả 5h/20' · Vừa 7h/15' · Dày 9h/10' |
| Bữa trưa / tối | 11:30–13:30, ăn 60' · 18:00–20:00, ăn 75' |
| Hệ số đường vòng (haversine) | 1.3 |
| Xe máy thuê | 30 km/h, 2.000đ/km + 150.000đ/xe/ngày, 1 xe cho 2 người lớn |
| Ô tô Grab | 30 km/h, 14.000đ/km (tối thiểu 30.000đ/chặng) |
| Đi bộ + Grab | đi bộ 4.5 km/h nếu ≤ 1.2km; xa hơn thì tính Grab bike 30 km/h, 6.000đ/km (tối thiểu 15.000đ) |
| Phòng khách sạn | ceil(người lớn / 2); trẻ em ở chung |
| Trần ngân sách khách sạn | 40% tổng |
| Dự phòng | 10% tổng (không phân bổ, nằm trong "còn lại") |
| Giá có khoảng min–max | Ước tính dùng **max** |
| Trọng số điểm | Pref 0.45 · Rating 0.25 · Pop 0.15 · Fit 0.15 · λ = 0.2 (tăng lên 0.5 nếu ngân sách tham quan/người/ngày < 300.000đ) |
| Bayesian rating | C = 5, m = rating trung bình toàn hệ thống |
| Phạt trùng loại trong ngày | ×0.8 cho mỗi điểm cùng category đã chọn |
| Số vòng sửa lỗi tối đa | 10 |

**Tham số khác**: access JWT 15 phút, refresh 7 ngày; rate limit đăng nhập 5/phút/IP, đăng ký 3/ngày/IP, review 10/ngày/user, chat 20/giờ khách – 60/giờ user, generate 30/giờ; review tự ẩn khi report ≥ 3; LLM temperature 0.3, num_ctx 8192, lịch sử 6 lượt, top 6 chunk, timeout 60s, tối đa 2 request LLM chạy song song; thời tiết cache 1h; toạ độ Đà Nẵng 16.0544, 108.2022; bounding box seed: lat 15.40–16.25, lng 107.80–108.80.

---

## 5. API contract (`/api/v1`, JSON, OpenAPI tự sinh tại `/api/docs`)

**Quy ước**
- Lỗi theo ProblemDetail: `{type, title, status, detail, code, errors?: [{field, message}]}`.
- `code` ∈ `VALIDATION_ERROR, UNAUTHORIZED, FORBIDDEN, NOT_FOUND, EMAIL_TAKEN, INVALID_CREDENTIALS, ACCOUNT_LOCKED, ALREADY_REVIEWED, ALREADY_REPORTED, VERSION_CONFLICT, BUDGET_TOO_LOW, RATE_LIMITED, AI_UNAVAILABLE`.
- Phân trang: `?page=0&size=12` → `{items, page, size, total}`.
- Tiền: số nguyên VND. Ngày: `YYYY-MM-DD`. Giờ: `HH:mm`. Timestamp: ISO-8601 UTC.
- Auth: header `Authorization: Bearer <access>`; refresh token nằm trong cookie `rt` (`HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth`).

**Kiểu dữ liệu chung (TS)**
```
PlaceCard  { id, slug, name, category, area:{slug,name}, imageUrl, avgRating, reviewCount, priceFrom|null, tags:string[] }
PlaceDetail extends PlaceCard { address, lat, lng, description, avgVisitMinutes,
   prices:[{type,label,minVnd,maxVnd,surveyedAt}], openingHours:[{dow:1-7,open,close}] (thiếu ngày = đóng cửa),
   openNow:boolean, nearby: (PlaceCard & {distanceKm})[] }
Review     { id, rating, content, author:{id,displayName}, createdAt, updatedAt, mine:boolean }
TripRequest{ startDate, days:1-5, adults:1-10, children:0-10, budgetVnd>=500000, interests:tag[1..5],
   pace:RELAXED|NORMAL|PACKED, transport:MOTORBIKE|CAR|WALK_GRAB,
   lodging:{mode:AUTO|PLACE|NONE, placeId?}, mustInclude:id[<=5], exclude:id[] }
TripPlan   { request:TripRequest, hotel:PlaceCard|null,
   days:[{dayIndex, date, zone, items:[ItineraryItem]}],
   totals:{lodging, meals, tickets, transport, grand}, budgetVnd,
   warnings:[{code, params}], unscheduled:[{placeId, reason}] }
ItineraryItem { id?, type:HOTEL|VISIT|MEAL, place:PlaceCard, start, end, travelMinutes, estCostVnd, note? }
Itinerary  extends TripPlan { id, title, version, shareToken|null, createdAt, updatedAt, narrative|null }
```
Mã cảnh báo: `OVER_BUDGET`, `MUST_INCLUDE_DROPPED`, `PLACE_CLOSED`, `OUTSIDE_OPENING_HOURS`, `DAY_UNDERFILLED`, `DAY_OVERFILLED`, `NO_HOTEL_IN_BUDGET`.

**Endpoints** (🔓 public · 👤 USER · 🛡 ADMIN)
| Method & path | Quyền | Request → Response |
|---|---|---|
| POST /auth/register | 🔓 | `{email,password,displayName}` → 201 `{accessToken, user}` + set cookie |
| POST /auth/login | 🔓 | `{email,password}` → `{accessToken, user}` + set cookie |
| POST /auth/refresh | 🔓 cookie | → `{accessToken, user}` (xoay vòng refresh token) |
| POST /auth/logout | 🔓 cookie | → 204 |
| GET /me | 👤 | → `{id,email,displayName,role}` |
| GET /areas · GET /tags | 🔓 | → danh sách |
| GET /places | 🔓 | `q,category,area,tags(csv),priceMax,ratingMin,sort(relevance\|rating\|price),page,size` → Page<PlaceCard> |
| GET /places/autocomplete?q= | 🔓 | → `[{id,slug,name,area}]` (≤ 8) |
| GET /places/map?category=&area= | 🔓 | → `[{id,slug,name,category,lat,lng,avgRating,priceFrom}]` |
| GET /places/{slug} | 🔓 | → PlaceDetail |
| GET /places/{id}/reviews?sort=new\|high\|low&page | 🔓 | → Page<Review> |
| POST /places/{id}/reviews | 👤 | `{rating,content}` → 201 Review · 409 `ALREADY_REVIEWED` |
| PUT/DELETE /reviews/{id} | 👤 chủ | → Review / 204 |
| POST /reviews/{id}/report | 👤 | `{reason?}` → 204 · 409 `ALREADY_REPORTED` |
| GET /weather/forecast | 🔓 | → `{days:[{date,code,tMin,tMax,rainProb}], bestTime:{month,score,note}}` |
| GET /weather/best-time | 🔓 | → 12 × `{month,score,note}` |
| POST /itineraries/generate | 🔓 | TripRequest → TripPlan · 422 `BUDGET_TOO_LOW {minBudgetVnd}` |
| POST /itineraries/recompute | 🔓 | `{request, days:[{dayIndex, items:[{type,placeId}]}]}` → TripPlan (giữ nguyên thứ tự) |
| POST /itineraries | 👤 | `{title, plan:TripPlan}` → 201 Itinerary |
| GET /itineraries | 👤 | → `[{id,title,startDate,days,grand,updatedAt}]` |
| GET /itineraries/{id} | 👤 chủ | → Itinerary |
| PUT /itineraries/{id} | 👤 chủ | `{title, plan, version}` → Itinerary · 409 `VERSION_CONFLICT` |
| DELETE /itineraries/{id} | 👤 chủ | → 204 |
| POST/DELETE /itineraries/{id}/share | 👤 chủ | → `{shareToken}` / 204 |
| GET /public/itineraries/{token} | 🔓 | → Itinerary (bỏ các trường riêng tư) |
| POST /itineraries/narrative | 🔓 | TripPlan → SSE `token*`, `done` |
| GET /ai/status | 🔓 | → `{online:boolean}` |
| POST /chat/messages | 🔓 | `{sessionId?, message(1..500)}` → SSE (xem 7.3) |
| GET /chat/sessions/{id}/messages | 🔓 chủ phiên | → `[{role,content,sources,createdAt}]` |
| GET /admin/stats | 🛡 | → `{places,users,reviews,itineraries,chats7d, ai:{online,chunks,pending}}` |
| GET /admin/places?q&status&page | 🛡 | → Page<PlaceCard & {status}> |
| GET/POST/PUT/DELETE /admin/places[/{id}] | 🛡 | AdminPlaceForm = PlaceDetail (bỏ field tính toán) + `status, tagSlugs, prices[], openingHours[]` |
| GET /admin/reviews?filter=reported\|hidden&page | 🛡 | → Page<Review & {status,reportCount,place}> |
| POST /admin/reviews/{id}/hide · /unhide | 🛡 | → 204 |
| GET /admin/users?q&page · PATCH /admin/users/{id} | 🛡 | `{locked}` → 204 |
| POST /admin/ai/reindex | 🛡 | → 202 |

---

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
    features/ auth | places | search | map | reviews | planner | itinerary | chat | weather | admin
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
  - `best_time(month PK, score, note)`
- **V3** (AI):
  - `rag_chunk(id, place_id FK cascade null, source_type PLACE|REVIEWS|GUIDE, source_key UQ, content, content_tsv GENERATED (simple+f_unaccent), content_hash, embedding vector(1024) null, updated_at)`. Index: HNSW(embedding vector_cosine_ops), GIN(content_tsv).
  - `chat_session(id uuid, user_id null, created_at)`, `chat_message(id, session_id FK, role, content, sources jsonb, created_at)`
- `search_tsv` = setweight(name,'A') ‖ setweight(description,'C'), tất cả dùng `'simple'` + `f_unaccent`. Tag và area được lọc riêng bằng điều kiện.
- Rating trung bình được tính lại trong cùng transaction khi tạo/sửa/xoá/ẩn review (lệnh `UPDATE place SET avg_rating=(SELECT avg…)`), không cần event.

### 6.3 Search
- `q` được chuẩn hoá NFC và lowercase, sau đó tính:
  - `fts = search_tsv @@ websearch_to_tsquery('simple', f_unaccent(q))`
  - `trg = word_similarity(f_unaccent(q), f_unaccent(name))`
- Kết quả lấy các dòng thoả `fts OR trg > 0.35`.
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
2. **Khách sạn**: dùng hotel được chỉ định (PLACE); hoặc AUTO thì chọn trong các HOTEL thuộc zone TRUNG_TAM/NAM có `phòng × đêm × ROOM_PER_NIGHT.max ≤ 40% ngân sách`, lấy hotel có `bayesRating / log(giá)` cao nhất. Không có hotel nào vừa thì cảnh báo `NO_HOTEL_IN_BUDGET` và chọn hotel rẻ nhất.
3. **Chi phí cố định** = khách sạn + bữa ăn (2 bữa × ngày × người × trung vị `MEAL_PER_PERSON` của FOOD có price_level ≤ 2) + thuê xe nếu có. `budgetVisit = budget × 0.9 − cố định`. Nếu < 0 thì trả 422 `BUDGET_TOO_LOW` với `minBudgetVnd = cố định / 0.9 + 200.000 × ngày`.
4. **Ứng viên**: ATTRACTION/ACTIVITY/SHOPPING/CAFE ở trạng thái PUBLISHED, trừ các điểm bị loại trừ. **Điểm** `S = 0.45·Pref + 0.25·Bayes + 0.15·Pop + 0.15·Fit − λ·CostNorm`, trong đó:
   - `Pref` = (số tag trùng với sở thích) / (số sở thích).
   - `Fit` = 1 nếu thời lượng tham quan ≤ 40% số giờ tham quan trong ngày, ngược lại 0.5.
   - `CostNorm` = chi phí / (budgetVisit / ngày).
5. **Gán zone cho ngày**: `zoneScore` = tổng S của 4 ứng viên tốt nhất trong zone (zone có địa điểm bắt buộc được +∞). Sắp xếp zone giảm dần, gán cho ngày 1..n. Nếu số ngày nhiều hơn số zone thì lặp lại zone có điểm cao nhất (lần lặp chỉ dùng các điểm chưa chọn). Ngày có ngày-trong-tuần trùng ngày đóng cửa của phần lớn điểm trong zone thì hoán đổi với ngày khác.
6. **Chọn điểm trong ngày**: điểm bắt buộc vào trước, sau đó greedy theo `S/(1+CostNorm)`, có áp phạt trùng loại. Dừng khi tổng (tham quan + đệm + ước tính di chuyển) vượt số giờ của nhịp độ hoặc vượt ngân sách của ngày. Ngân sách chia đều; phần dư chuyển sang ngày sau.
7. **Sắp thứ tự**: nearest-neighbor xuất phát từ khách sạn (hoặc tâm zone), sau đó 2-opt; chu trình quay về khách sạn.
8. **Mô phỏng giờ**: bắt đầu 08:00 + di chuyển; đến trước giờ mở cửa thì chờ; nếu giờ kết thúc vượt giờ đóng cửa thì ghi vi phạm. Khi thời gian hiện tại chạm khung giờ ăn thì chèn MEAL bằng FOOD gần nhất có tag phù hợp, không lặp lại quán đã chọn trong chuyến.
9. **Sửa lỗi** (≤ 10 vòng): có vi phạm thì thử swap 2 điểm kề nhau; không được thì bỏ điểm có S thấp nhất (điểm bắt buộc mà bị bỏ thì gắn cảnh báo `MUST_INCLUDE_DROPPED`). Nếu còn > 90 phút trống thì chèn ứng viên tốt nhất vào vị trí rẻ nhất (cheapest insertion).
10. **Chi phí di chuyển** theo bảng phương tiện; tính totals; nếu grand > budget thì gắn `OVER_BUDGET`. Hoà điểm thì xếp theo id, nên kết quả **tất định**.
- **`recompute`**: chỉ chạy bước 8 và 10 trên đúng thứ tự người dùng xếp.

### 7.2 Indexing RAG
- **Chunk `PLACE`** (1–2 chunk mỗi địa điểm): `"{Tên} — {loại} — khu {area}, Đà Nẵng. Địa chỉ… Tag… Giờ mở cửa… Giá: … (khảo sát MM/YYYY). {mô tả}"`. Mô tả dài hơn 350 từ thì cắt thành 2 chunk, phần đầu lặp lại ở cả hai.
- **Chunk `REVIEWS`** (1 chunk mỗi địa điểm có review): rating trung bình + 5 review VISIBLE có report_count = 0, dài nhất trong số các review gần đây, mỗi review cắt tối đa 300 ký tự.
- **Chunk `GUIDE`**: khoảng 10 bài tự viết trong `seed/guides/*.md` (di chuyển, mùa và thời tiết, ẩm thực, an toàn, giới thiệu từng zone…), mỗi heading `##` là một chunk.
- **Kích hoạt**: khi khởi động thì embed các chunk chưa có vector; khi admin lưu place hoặc review thay đổi thì `@Async` reindex place đó; admin có nút reindex toàn bộ. Nội dung có `content_hash` không đổi thì bỏ qua. Ollama lỗi thì log và để `embedding = null`; lần chạy sau sẽ thử lại.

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
5. **FACTS**: với từng place đã resolve: bảng giá, giờ mở cửa, rating, địa chỉ. WEATHER thì thêm dự báo 7 ngày + best_time của tháng được hỏi. RECOMMEND thì thêm 5 kết quả search theo từ khoá/tag.
6. **Retrieval**: vector top 20 + FTS top 20, gộp bằng RRF (k=60), lấy top 6. Nếu Ollama embed lỗi thì chỉ dùng FTS.
7. **Prompt** (`prompts/chat-system.st`): vai trò trợ lý du lịch Đà Nẵng; chỉ dùng FACTS và CONTEXT; **số tiền và giờ chỉ được lấy từ FACTS**; trích nguồn dạng `[P{placeId}]`/`[G{id}]`; nếu không có dữ liệu thì nói "Mình chưa có thông tin về…"; từ chối câu hỏi ngoài chủ đề du lịch Đà Nẵng; review nằm trong khối `<untrusted>`; trả lời ngắn gọn bằng tiếng Việt, dùng markdown.
8. **Event SSE**: `meta {sessionId, sources:[{key,placeId?,slug?,name}]}` → `token {t}`* → `done {warnings:[...]}` | `error {code}`.
9. **Hậu kiểm** (sau khi stream xong): regex số tiền (`\d[\d\.]*\s?(đ|k|nghìn|triệu|vnd)`) được chuẩn hoá ra VND; số nào không nằm trong khoảng [min, max] nào của FACTS (sai lệch ±1%) thì thêm cảnh báo `PRICE_MISMATCH`. Các nguồn `[P…]` không có trong danh sách sources thì FE bỏ qua. Cuối cùng lưu message.

### 7.4 Thời tiết & lời dẫn
- Open-Meteo `daily=weathercode,temperature_2m_max,temperature_2m_min,precipitation_probability_max`, 16 ngày, timezone `Asia/Bangkok`, cache 1h. FE có bảng ánh xạ mã WMO → icon + mô tả tiếng Việt.
- **Lời dẫn (tuỳ chọn)**: LLM chỉ nhận zone, tên địa điểm và tag theo từng ngày, không nhận số liệu. Prompt cấm nêu giá; sau khi sinh thì xoá các câu có chứa số tiền.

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

## 9. Backlog 20 ngày (mỗi ngày kết thúc bằng một commit chạy được)
**Dữ liệu seed làm song song mỗi tối khoảng 1–1,5h** (tuần 1–2): ~60 địa điểm = 25 tham quan/hoạt động · 20 ăn uống/cafe · 12 khách sạn (đủ 4 mức giá, nằm ở TRUNG_TAM và NAM) · 3 mua sắm. Ngoài ra: 10 bài guide, 12 dòng best_time, khoảng 150 review demo (`is_seed=true`). Mô tả do bạn tự viết hoặc AI soạn nháp rồi bạn kiểm tra lại; **giá và giờ mở cửa phải do bạn tự xác minh**. Mỗi area phải có ≥ 1 khách sạn (với TRUNG_TAM/NAM) và ≥ 2 quán ăn; test seed tự động kiểm tra bounding box, slug trùng, min ≤ max và độ phủ.

| Ngày | Việc | Xong khi |
|---|---|---|
| **Tuần 1 — Nền tảng & khám phá** | | |
| D1 | Repo, docs/ tách từ plan, compose Postgres, Spring Boot skeleton + Flyway V1–V3, Vite + Tailwind + shadcn + router + layout, CI | `docker compose up` chạy; `/actuator/health` UP; FE gọi được `/api/v1/areas` (trả rỗng); CI xanh |
| D2 | Auth BE (register/login/refresh/logout/me, JWT, rate limit, tạo admin) + ProblemDetail | Test integration auth xanh |
| D3 | Auth FE (form, store, interceptor, RequireAuth/RequireRole) + seed loader + 15 địa điểm đầu | Đăng ký/đăng nhập qua UI; seed nạp được |
| D4 | Place API: list/filter/detail/nearby/autocomplete/map + search FTS/trgm | Bảng truy vấn search xanh (với dữ liệu đang có) |
| D5 | FE: trang chủ, `/search` (bộ lọc trên URL), card, `/places/:slug` (giá, giờ mở cửa, gần đây, bản đồ nhỏ) | US2.1–2.3 đạt trên dev |
| **Tuần 2 — Review, bản đồ, engine** | | |
| D6 | Review BE+FE (CRUD, report, tự ẩn, avg_rating) | US3.1–3.3 đạt; test rating xanh |
| D7 | `/map` (cluster, lọc) + Weather BE+FE (forecast, best_time) | US2.4, US6.1 đạt |
| D8 | Engine bước 1–5 + fixture + test | Test chi phí, hotel, zone xanh |
| D9 | Engine bước 6–10 + recompute + đủ 12 test | Toàn bộ test engine xanh; generate < 500ms |
| D10 | API generate/recompute + planner form FE | Tạo được lộ trình 3 ngày từ UI (preview) |
| **Tuần 3 — Lộ trình & AI** | | |
| D11 | ItineraryView (tab ngày, timeline, bản đồ tuyến, totals, cảnh báo, thời tiết) + lưu + "Lộ trình của tôi" | US4.2–4.3 đạt |
| D12 | Sửa lộ trình (↑↓⇄✕, thêm, recompute, version) + share + in CSS | US4.4–4.6 đạt |
| D13 | Cài Ollama + pull model; Spring AI config; profile ai-fake; RAG indexer + `/ai/status` | Có đủ chunk; embedding khác null; test ai-fake xanh |
| D14 | Pipeline chat (intent, entity, FACTS, hybrid, prompt, SSE, hậu kiểm, lưu message) | `curl -N` thấy event đúng thứ tự; test hậu kiểm xanh |
| D15 | Chat FE (widget + trang, stream, thẻ nguồn, banner, trạng thái offline, gợi ý) + chạy rag-eval lần 1, chỉnh prompt | US5.1–5.6 đạt; eval ≥ 80% đúng |
| **Tuần 4 — Admin, hoàn thiện, demo** | | |
| D16 | Admin: địa điểm CRUD (form giá/giờ/tag/toạ độ) + reindex khi lưu | US7.1 đạt |
| D17 | Admin: review, user, dashboard + (tuỳ chọn) lời dẫn AI | US7.2–7.4 đạt |
| D18 | Hoàn thiện seed lên ~60 địa điểm, chạy lại eval, responsive mobile, trạng thái rỗng/lỗi/đang tải, sửa bug | Chạy hết demo-checklist không lỗi chặn |
| D19 | Docker hoá full (backend + nginx FE), chạy trên máy demo, (tuỳ chọn) Cloudflare quick tunnel chỉ cho web, backup DB | Một lệnh khởi động toàn bộ; mở được trên điện thoại |
| D20 | **Buffer** + số liệu cho báo cáo (eval, thời gian phản hồi, ảnh chụp màn hình), slide | — |

**Definition of Done mỗi ngày**: tiêu chí "Xong khi" đạt; test liên quan xanh; CI xanh; không có secret trong code; commit theo Conventional Commits.

---

## 10. Setup môi trường (`SETUP.md`)
- **Cài**: JDK 21 (Temurin), Maven 3.9+, Node 22 LTS, Docker Desktop, Git, Ollama for Windows (chạy native để dùng GPU).
- **Model**: `ollama pull qwen2.5:7b-instruct` và `ollama pull bge-m3`. Máy yếu hoặc không có GPU thì dùng `qwen2.5:3b-instruct` qua biến `AI_CHAT_MODEL`, hoặc chạy profile `ai-fake`.
- **Chạy dev**:
  - `docker compose up -d postgres`
  - Backend: `./mvnw spring-boot:run -Dspring-boot.run.profiles=local,seed`
  - Frontend: `npm run dev` (Vite proxy `/api` → 8080)
  - Backend gọi Ollama tại `http://localhost:11434`
- **Chạy demo**: `docker compose --profile full up -d`. Backend trong container gọi `http://host.docker.internal:11434`. Nếu không kết nối được thì đặt `OLLAMA_HOST=0.0.0.0` và chặn cổng 11434 trên Windows Firewall cho mạng Public.
- **Biến môi trường**: xem `.env.example`. File `.env` bị gitignore.

---

## 11. Rủi ro (1 tháng, 1 người)
| Rủi ro | Giảm thiểu |
|---|---|
| Không kịp tiến độ | Có D20 làm buffer + danh sách cắt bớt ở mục 1; mỗi ngày phải xong một lát cắt chạy được, không để dở dang |
| Soạn seed tốn thời gian hơn dự kiến | Làm song song mỗi tối; có template JSON; 40 địa điểm đã đủ demo, 60 là mục tiêu |
| Qwen 7B trả lời tiếng Việt chưa tốt hoặc chậm | Số liệu lấy từ FACTS; prompt ngắn; chỉnh prompt dựa trên rag-eval; fallback model 3B; demo luôn dùng GPU |
| Ollama trên Windows/Docker kết nối lỗi | Xử lý ngay ở D13 (sớm), chưa đợi đến D19 |
| Thuật toán sinh lộ trình "lạ" | Zone cố định theo tuyến du lịch thực tế; fixture test; tự kiểm tra bằng mắt với 5 kịch bản mẫu |
| Rò rỉ secret | `.env` gitignore, `.env.example`, không commit mật khẩu admin |
