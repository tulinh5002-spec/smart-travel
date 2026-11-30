<!-- Tách từ docs/plans/2026-11-09-smart-travel-danang.md · Cập nhật 2026-11-14 cho khớp thiết kế Figma -->

> **Thiết kế giao diện (nguồn sự thật về giao diện):** Figma "Danang AI – Travel Assistant (Desktop)" — https://www.figma.com/design/ObErT4XuI0sugSRKF8o6Ve
> Page `1 · Trang hiện có`, `2 · Trang mới`, `0 · Ghi chú bàn giao`. Thiết kế chỉ có bản desktop 1440px; mobile tự co giãn theo cùng phong cách (D22).
> Khi Figma và PRD khác nhau: **phạm vi chức năng theo PRD**, **bố cục/hình thức theo Figma**. Các điểm Figma có nhưng PRD loại trừ được ghi ở mục 1.3.

## 1. Phạm vi

### 1.1 Trong phạm vi (MVP)
| Epic | Nội dung |
|---|---|
| E1 Tài khoản | Đăng ký, đăng nhập, đăng xuất bằng email + mật khẩu (không xác thực email). Role USER/ADMIN. Trang Tài khoản (sửa tên, xem lượt dùng AI). |
| E2 Khám phá | Trang chủ theo Figma; tìm kiếm có dấu/không dấu kèm bộ lọc; trang chi tiết (giá, giờ mở cửa, review, bản đồ nhỏ, gần đây); yêu thích và "Điểm muốn đi" |
| E3 Review | Viết/sửa/xoá review của mình (1 review mỗi địa điểm), báo cáo review; rating trung bình |
| E4 Lộ trình | Hai cách lập: **Nhờ AI lập** (form 4 bước → thuật toán sinh) và **Tự lập** (kéo thả). Xem theo ngày + bản đồ tuyến → lưu, sửa (kéo thả hoặc ↑↓⇄✕, thêm, tính lại), AI Copilot chỉnh lịch, đổi tên/nhân bản/xoá, chia sẻ qua link, in/PDF bằng trình duyệt |
| E5 Chatbot | Trang `/chat` có lịch sử hội thoại, stream, RAG kết hợp FACTS từ DB, trích nguồn, cảnh báo giá |
| E6 Thời tiết | Trang `/weather`: thời tiết hiện tại, dự báo 7 ngày (Open-Meteo), gợi ý điểm đến theo thời tiết hôm nay. Không làm khí hậu theo tháng/"mùa đẹp nhất" và không gắn thời tiết vào lộ trình (bỏ 2026-11-19) |
| E7 Admin | CRUD địa điểm (kèm giá, giờ mở cửa, tag), ẩn/hiện review, khoá user, thống kê số lượng, reindex AI |
| E8 Gói AI (chỉ giao diện) | Trang `/pricing` Free/Plus/Premium + bảng so sánh; chọn gói chỉ mở hộp thoại "Thanh toán sẽ ra mắt sớm". **Không thanh toán, không giới hạn theo gói** |

### 1.2 Ngoài phạm vi (không làm trong đồ án)
Đa tỉnh; upload ảnh; **đa ngôn ngữ (chỉ tiếng Việt)**; đăng nhập Google thật (nút chỉ hiển thị, bị khoá); xác thực email; thanh toán/đặt chỗ thật; hạn mức theo gói; PDF render phía server; SSR/SEO; CI/CD tự động deploy; Prometheus/k6; audit log; import CSV qua UI; thông báo/email; trang `/map` riêng; chat widget nổi ở mọi trang.

### 1.3 Điểm Figma có nhưng không làm theo
- Nút VI/EN/KR ở header và chọn ngôn ngữ ở trang Tài khoản: **ẩn** (chỉ tiếng Việt).
- Tính năng Premium "Hướng dẫn viên AI giọng nói", "Đặt chỗ ưu tiên", "Hỗ trợ VI/EN/KR": chỉ là nội dung giới thiệu trên trang Gói AI, ghi chú "Sắp ra mắt".
- Chữ "tối đa 7 ngày" trong form: dùng giới hạn của thuật toán **1–5 ngày** (PARAMS).
- Bộ đếm "x/20 câu hôm nay" ở chat: hiển thị theo rate limit thật (khách 20/giờ, user 60/giờ), ghi "câu trong giờ này".
- Mọi số liệu thống kê trên trang chủ phải lấy từ dữ liệu thật (số địa điểm, quán ăn, chủ đề); không ghi số giả định.

### 1.4 Thứ tự cắt bớt nếu bị trễ
(1) lời dẫn AI cho lộ trình → (2) thống kê admin → (3) panel "Nhờ AI gợi ý thêm" khi tự lập → (4) AI Copilot (giữ sửa thủ công) → (5) kéo thả (giữ nút ↑↓⇄✕) → (6) trang Gói AI.

### 1.5 Nguyên tắc không đổi
- Mọi con số (giá, giờ, thời gian di chuyển, tổng tiền) do **thuật toán Java** và DB tính. LLM không bao giờ là nguồn của con số; Copilot và gợi ý AI chỉ chọn **thao tác** (thêm/xoá/đổi/thay), sau đó luôn gọi `recompute`.
- Giờ và chi phí người dùng tự nhập (khi tự lập, hoạt động tự do) là dữ liệu của người dùng, vẫn đi qua `recompute` để kiểm tra giờ mở cửa và tính tổng.
- Web vẫn chạy khi Ollama tắt; chỉ chat, Copilot và gợi ý AI bị khoá kèm thông báo.

---

## 2. User stories & tiêu chí nghiệm thu (AC)

**E1 — Tài khoản**
- **US1.1 Đăng ký**: email hợp lệ, mật khẩu ≥ 8 ký tự gồm chữ và số, tên hiển thị 2–50 ký tự, tick đồng ý điều khoản. AC: email trùng thì báo "Email đã được sử dụng" (409 `EMAIL_TAKEN`); thành công thì tự đăng nhập và quay về trang trước đó. Có thanh độ mạnh mật khẩu. Nút "Tiếp tục với Google" bị khoá, nhãn "Sắp ra mắt".
- **US1.2 Đăng nhập/đăng xuất**: sai thông tin thì báo chung "Email hoặc mật khẩu không đúng" (không tiết lộ email có tồn tại không); quá 5 lần/phút thì 429. Reload trang vẫn giữ đăng nhập (refresh cookie 7 ngày). Đăng xuất thì thu hồi refresh token. Trang đăng nhập/đăng ký dạng chia đôi (ảnh + form) theo Figma.
- **US1.3 Phân quyền**: chưa đăng nhập mà vào trang cần đăng nhập thì chuyển tới `/login?next=...`. USER vào `/admin` thì thấy trang 403.
- **US1.4 Tài khoản** (`/account`, cần đăng nhập): xem avatar chữ cái, tên, email (không sửa được), ngày tham gia, gói "Free"; sửa tên hiển thị (2–50 ký tự); xem lượt dùng: số câu chat trong giờ hiện tại / hạn mức, số lộ trình đã lưu, số địa điểm yêu thích; nút "Xem các gói"; "Xoá lịch sử trò chuyện" có hộp thoại xác nhận. Header khi đã đăng nhập: avatar + menu (Tài khoản, Lộ trình của tôi, Admin nếu là ADMIN, Đăng xuất).

**E2 — Khám phá**
- **US2.0 Trang chủ**: hero + ô tìm kiếm (điểm đến, loại hình, số ngày, ngân sách mỗi điểm) → `/search` với bộ lọc trên URL (số ngày `days` không lọc kết quả, chỉ được `/search` chuyển sang planner để điền sẵn; không chọn thì không đưa lên URL); nút phụ "Lên lịch trình với AI" mở `/planner` điền sẵn. Các khối: Điểm đến nổi bật, Khám phá theo sở thích (tab theo loại), Giới thiệu trợ lý AI, Xem trước lập lịch trình, Ẩm thực địa phương, Lịch trình mẫu (bấm "Tuỳ chỉnh" mở planner điền sẵn), Vì sao chọn chúng tôi (số liệu thật), Gói AI, Câu chuyện, FAQ, CTA. Dòng cam kết dưới ô tìm kiếm đặt trên nền sáng.
- **US2.1 Tìm kiếm** (`/search`, giao diện frame "Khám phá"): "ba na", "Bà Nà", "bana" đều ra Bà Nà Hills trong top 3. Bộ lọc gồm loại, khu vực, tag, giá tối đa, rating tối thiểu, chỉ yêu thích, sắp xếp (liên quan / rating / giá tăng / giá giảm). Bộ lọc nằm trên URL nên share link được. 12 kết quả mỗi trang. Không có kết quả thì hiện gợi ý xoá bớt bộ lọc.
- **US2.2 Gợi ý khi gõ**: sau 2 ký tự, debounce 250ms, hiện tối đa 8 gợi ý (tên + khu vực); Enter thì mở trang kết quả.
- **US2.3 Chi tiết địa điểm** (`/places/:slug`): ảnh (gallery), tên, loại, khu vực, địa chỉ, rating (số lượt), tag, mô tả, hoạt động nổi bật, mẹo du lịch, thẻ giá bên phải (giá từ, giờ mở cửa hôm nay, thời gian tham quan, "Thêm vào chuyến đi", "Hỏi AI về địa điểm này" → mở `/chat` có điền sẵn câu hỏi), bảng giá (nhãn, min–max, "khảo sát tháng MM/YYYY"), giờ mở cửa 7 ngày (đánh dấu hôm nay, "Đang mở/Đã đóng"), bản đồ nhỏ + thẻ địa chỉ có nút "Chỉ đường", "Địa điểm lân cận" (thẻ 16:9, kèm km), "Có thể bạn cũng thích" (tối đa 3 thẻ cùng loại hoặc cùng khu vực, không trùng "Địa điểm lân cận"; ít hơn 3 nếu không đủ dữ liệu, không có thì ẩn khối), danh sách review.
- **US2.5 Yêu thích & Điểm muốn đi** (cần đăng nhập): nút ♥ trên mọi thẻ và trang chi tiết; "Thêm vào chuyến đi" đưa địa điểm vào danh sách "Điểm muốn đi". Hai danh sách hiện ở `/trips`. Khi tạo lộ trình bằng AI, "Điểm muốn đi" được ưu tiên (đưa vào "bắt buộc đi", tối đa 5).

**E3 — Review**
- **US3.1 Viết review**: cần đăng nhập; chấm 1–5 sao, nội dung 10–1000 ký tự. Mỗi user một review cho mỗi địa điểm; nếu đã có review thì nút chuyển thành "Sửa review". Rating trung bình cập nhật ngay sau khi gửi.
- **US3.2 Báo cáo**: mỗi user báo cáo một review tối đa một lần; review đạt ≥ 3 báo cáo thì tự ẩn và chờ admin. Không được báo cáo review của chính mình.
- **US3.3 Hiển thị**: sắp xếp mới nhất / rating cao / rating thấp, 10 review mỗi trang; nội dung hiển thị dạng text thuần (không render HTML).

**E4 — Lộ trình**
- **US4.0 Chọn cách lập** (`/planner`): hai thẻ "Tự lập lịch trình" và "Nhờ AI lập"; nếu có bản nháp thì hiện thanh "Tiếp tục chỉnh sửa".
- **US4.1 Nhờ AI lập**: form 4 bước có thanh tiến trình, tự lưu nháp: (1) ngày đi/về (1–5 ngày), người lớn 1–10 / trẻ em 0–10, nơi xuất phát; (2) ngân sách tổng (VND, ≥ 500.000) + mức chi tiêu (Tiết kiệm/Tiêu chuẩn/Cao cấp); (3) sở thích (1–5 tag), nhịp độ (Thư thả/Vừa/Dày); (4) phương tiện (Đi bộ+Grab / Xe máy thuê / Ô tô Grab), khách sạn (tự chọn / chọn cụ thể / không cần), địa điểm bắt buộc (tối đa 5, mặc định lấy từ "Điểm muốn đi"), địa điểm loại trừ, ghi chú. Bấm "Tạo lịch trình" hiện màn "AI đang lên lịch trình…". AC: kết quả trả về dưới 1 giây; có tổng chi phí chia theo lưu trú/ăn/vé/di chuyển; mọi điểm nằm trong giờ mở cửa; tổng ≤ ngân sách, nếu vượt thì có cảnh báo rõ ràng (thanh ngân sách chuyển màu); ngân sách quá thấp thì báo "Ngân sách tối thiểu khoảng X đ".
- **US4.2 Xem lộ trình** (frame "Kết quả lịch trình"): khối đầu màu navy (tên, ngày, số người, tổng chi phí dự kiến, thanh so với ngân sách, các nút hành động); tab theo ngày; mỗi ngày có tiêu đề; timeline chia Buổi sáng/chiều/tối: ảnh, giờ, thời lượng, phương tiện, thời gian di chuyển từ điểm trước, tên, mô tả, chi phí; cột phải: biểu đồ cơ cấu chi phí và chi phí theo ngày; bản đồ có đường nối theo thứ tự; danh sách cảnh báo.
- **US4.3 Lưu**: cần đăng nhập (nếu chưa thì đăng nhập xong quay lại và giữ kết quả). Trang "Chuyến đi của tôi" (`/trips`) có 3 tab: Lộ trình đã lưu (thẻ ảnh, tên, ngày, số ngày, tổng tiền, menu đổi tên/nhân bản/xoá), Điểm muốn đi, Yêu thích; mỗi tab có trạng thái rỗng.
- **US4.4 Sửa**: kéo thả để đổi thứ tự trong buổi, chuyển sang buổi/ngày khác; vẫn có nút ↑↓⇄✕ (bàn phím, mobile); xoá mục; thêm địa điểm (ô tìm kiếm); "Tạo lại ngày". Sau mỗi lần sửa thì gọi `recompute` để tính lại giờ, tiền và cảnh báo. Lưu kèm `version`: nếu đã bị sửa ở tab khác thì báo 409 và yêu cầu tải lại.
- **US4.5 Chia sẻ**: bật/tắt link chia sẻ; người có link xem được (chỉ đọc) mà không cần đăng nhập; tắt chia sẻ thì link trả về 404.
- **US4.6 In/PDF**: nút "In / Lưu PDF" dùng CSS `@media print` (ẩn header và nút, mỗi ngày một trang); tiếng Việt hiển thị đúng.
- **US4.7 Chi tiết lộ trình đã lưu** (`/itineraries/:id`): như US4.2 + liên kết "← Chuyến đi của tôi", nhãn "Đã lưu · cập nhật lúc…", các nút Lưu thay đổi, Nhân bản, Đổi tên, Chia sẻ, In, AI Copilot, Xoá (hộp thoại xác nhận).
- **US4.8 Tự lập lịch trình**: (a) form ngắn: ngày đi/về (1–5 ngày), người lớn/trẻ em, nơi xuất phát, ngân sách (không bắt buộc, có chip mức nhanh); (b) bảng kéo thả 3 cột: thư viện (tab Điểm đến / Quán ăn / Tự do, tìm kiếm, lọc loại, đánh dấu "Đã thêm"), bảng ngày (tab ngày + thêm ngày, 3 buổi Sáng/Chiều/Tối, ô thả), cột tổng chi phí so với ngân sách + cơ cấu chi phí + khối AI gợi ý; mỗi hoạt động sửa được giờ bắt đầu, xoá, xem chi phí; (c) hộp thoại "Thêm hoạt động tự do": tên (bắt buộc), ngày, buổi, giờ bắt đầu, thời lượng, chi phí (cho cả nhóm hoặc mỗi người), địa chỉ, ghi chú. AC: thời gian di chuyển, tổng tiền và cảnh báo (ngoài giờ mở cửa, trùng giờ, vượt ngân sách) do `recompute` tính; tự lưu nháp; lưu thành lộ trình như US4.3.
- **US4.9 AI Copilot** (panel bên phải trong lộ trình): chip nhanh "Giảm chi phí", "Thêm điểm", "Đổi điểm khác", "Tối ưu di chuyển" và ô nhập tự do. AI chỉ chọn thao tác (thay điểm rẻ hơn, thêm/đổi điểm, sắp lại thứ tự); ứng viên lấy từ DB/thuật toán; sau thao tác gọi `recompute` và trả lời bằng câu ngắn nêu thay đổi. Hoàn tác được thao tác gần nhất.
- **US4.10 Nhờ AI gợi ý thêm** (khi tự lập): panel chọn ngày, chỉ ra buổi còn trống và ngân sách còn lại, đề xuất tối đa 3 hoạt động (thẻ ảnh, loại, buổi, giờ gợi ý, chi phí, lý do), nút "Thêm" từng mục hoặc "Thêm các gợi ý phù hợp"; cảnh báo nếu gợi ý làm vượt ngân sách.

**E5 — Chatbot**
- **US5.1 Hỏi đáp** (`/chat`): cột trái lịch sử hội thoại (tạo mới, chọn, đổi tên, xoá); màn trống có lời chào và câu hỏi gợi ý; trạng thái "đang trả lời" (3 chấm). Token đầu tiên xuất hiện trong vòng 3 giây (có GPU), câu trả lời hiện dần. Dưới câu trả lời: thẻ địa điểm (♥, "Thêm vào chuyến đi"), dòng nguồn, nút "Tạo lại", "Sao chép"; nếu câu hỏi về lịch trình thì có nút "Lập lịch trình chi tiết" mở `/planner`. Nhãn "Phiên bản demo".
- **US5.2 Đúng dữ liệu**: hỏi giá, giờ mở cửa hay rating thì con số phải khớp DB 100%. Nếu trong câu trả lời có số tiền không khớp FACTS thì hiện banner "Giá có thể chưa chính xác, xem chi tiết tại…".
- **US5.3 Ngoài phạm vi**: câu hỏi không liên quan du lịch Đà Nẵng, hoặc DB không có dữ liệu, thì bot nói rõ là không có thông tin, không bịa.
- **US5.4 Ngữ cảnh**: nhớ 6 lượt gần nhất trong phiên; hiểu câu nối tiếp như "còn giờ mở cửa thì sao?" (lấy địa điểm vừa nhắc).
- **US5.5 Khi AI tắt**: trang chat, Copilot và gợi ý AI hiện "Trợ lý AI đang bảo trì", ô nhập bị khoá; phần còn lại của website vẫn chạy bình thường.
- **US5.6 Giới hạn**: khách tối đa 20 tin/giờ, user 60 tin/giờ; bộ đếm hiển thị "x/N câu trong giờ này"; vượt thì 429, khoá ô nhập kèm thông báo và link "Xem các gói".

**E6 — Thời tiết**
- **US6.1** (`/weather`): thẻ thời tiết hiện tại (nhiệt độ, trạng thái, cảm giác như, khả năng mưa, độ ẩm, gió, thấp/cao); "Gợi ý cho hôm nay" (3 địa điểm phù hợp thời tiết hôm nay, lấy từ DB: mưa → trong nhà, không mưa → ngoài trời); dự báo 7 ngày (icon, min/max, xác suất mưa). Open-Meteo lỗi thì hiện thông báo + "Thử lại" thay cho các khối trên, không làm lỗi trang. Không có khí hậu theo tháng, "mùa đẹp nhất" hay nút lập lịch trình theo thời tiết/tháng (bỏ 2026-11-19).

**E7 — Admin**
- **US7.1 Địa điểm**: bảng có tìm kiếm, lọc theo trạng thái; form tạo/sửa gồm thông tin, toạ độ (chọn trên bản đồ), tag, giá (nhiều dòng), giờ mở cửa 7 ngày; chuyển trạng thái DRAFT/PUBLISHED. Lưu xong thì địa điểm được reindex AI tự động (bất đồng bộ).
- **US7.2 Review**: lọc "bị báo cáo"/"đã ẩn"; ẩn hoặc hiện lại review.
- **US7.3 User**: danh sách, khoá/mở khoá. User bị khoá không đăng nhập được.
- **US7.4 Dashboard**: số địa điểm, user, review, lộ trình, tin chat trong 7 ngày; trạng thái AI (online/offline, số chunk, số chunk chưa embed); nút "Reindex toàn bộ".

**E8 — Gói AI (chỉ giao diện)**
- **US8.1** (`/pricing`): công tắc Theo tháng/Theo năm (−20%); 3 thẻ Free (gói hiện tại) / Plus (nổi bật) / Premium; bảng so sánh tính năng; FAQ thanh toán. Bấm chọn gói mở hộp thoại "Thanh toán sẽ ra mắt sớm" (nút "Để sau"/"Đã hiểu"), không thu thập email, không có form thẻ.

**Chung**
- **404/403**: trang 404 theo Figma (ảnh, ô tìm kiếm, nút về trang chủ/khám phá, lối tắt); trang 403 cùng phong cách.
- Header: Logo · Trang chủ · Khám phá · AI Chat · Lập lịch trình · Chuyến đi của tôi · Thêm▾ (Thời tiết, Gói AI) · [Đăng nhập][Đăng ký] hoặc avatar▾. Footer navy theo Figma. Mobile: menu hamburger, bộ lọc dạng drawer.
- Mọi danh sách và thao tác AI có trạng thái đang tải (skeleton), rỗng, lỗi; thông báo toast cho lưu/xoá/thêm/sao chép.

---

## 3. Giao diện

Bố cục và hình thức các màn sau **theo Figma** (frame tương ứng):

| Route | Frame Figma |
|---|---|
| `/` | 01 · Trang chủ |
| `/search` | 02 · Khám phá |
| `/places/:slug` | 03 · Chi tiết điểm đến (+ khối review bên dưới, xem wireframe) |
| `/chat` | 04a/04b/04c · AI Chat |
| `/planner` | 07a · Chọn cách lập |
| `/planner/ai` | 05a–05e · Lập lịch AI (4 bước, đang tạo) |
| kết quả + Copilot | 05f · Kết quả, 05g · AI Copilot |
| `/planner/manual` | 07b · Thông tin chuyến đi, 07c · Bảng kéo thả, 07d · Hoạt động tự do, 07e · AI gợi ý thêm |
| `/trips` | 06a · Chuyến đi của tôi |
| `/itineraries/:id` | 06b · Chi tiết chuyến đi đã lưu |
| `/weather` | 08 · Thời tiết |
| `/pricing` | 09a/09b · Gói AI |
| `/login`, `/register` | 10a/10b |
| `/account` | 11 · Tài khoản |
| 404 | 12 · Trang 404 |

Các màn **chưa có trong Figma** (làm theo wireframe dưới đây, cùng design system):

```
Khối review trong /places/:slug (dưới "Có thể bạn cũng thích")
┌──────────────────────────────────────────────────────────┐
│ Đánh giá  ★4.5 (210)   [Viết review]   Sắp xếp [Mới nhất▾]│
│ ★★★★★ An · 2 ngày trước                                  │
│ nội dung...                                   [Báo cáo]  │
│ « 1 2 »                                                  │
└──────────────────────────────────────────────────────────┘

/share/:token   = ItineraryView chỉ đọc (ẩn nút sửa, Copilot), có nút "Tạo bản sao cho tôi" (cần đăng nhập)

/admin  (sidebar: Tổng quan | Địa điểm | Review | Người dùng)
 Tổng quan: 5 thẻ số liệu + AI: 🟢 online · 312 chunk · 0 chưa embed [Reindex]
 Địa điểm: [🔍][Trạng thái▾][+ Thêm]  bảng: Tên|Loại|Khu vực|★|Trạng thái|Sửa
 Form: Thông tin | Toạ độ (bản đồ click) | Tag | Giá (+dòng) | Giờ mở cửa 7 dòng | [Lưu]
 Review: [Bị báo cáo|Đã ẩn] bảng: Nội dung|Địa điểm|Số báo cáo|[Ẩn/Hiện]
 Người dùng: bảng Email|Tên|Role|Trạng thái|[Khoá/Mở]

/403  = cùng bố cục trang 404: "Bạn không có quyền truy cập trang này" + [Về trang chủ]
```
