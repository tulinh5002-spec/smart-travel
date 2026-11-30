<!-- Tách từ docs/plans/2026-11-09-smart-travel-danang.md · Cập nhật 2026-11-14 theo PRD mới (khớp Figma). Mục đánh dấu 🆕 là bổ sung; ✏️ là sửa so với bản cũ. -->

## 5. API contract (`/api/v1`, JSON, OpenAPI tự sinh tại `/api/docs`)

**Quy ước**
- Lỗi theo ProblemDetail: `{type, title, status, detail, code, errors?: [{field, message}]}`.
- `code` ∈ `VALIDATION_ERROR, UNAUTHORIZED, FORBIDDEN, NOT_FOUND, EMAIL_TAKEN, INVALID_CREDENTIALS, ACCOUNT_LOCKED, ALREADY_REVIEWED, ALREADY_REPORTED, REVIEW_HIDDEN 🆕, WEATHER_UNAVAILABLE 🆕, VERSION_CONFLICT, BUDGET_TOO_LOW, RATE_LIMITED, AI_UNAVAILABLE, LIST_FULL, BAD_REQUEST 🆕, INTERNAL_ERROR 🆕`. Mọi lỗi 400 (body/tham số sai, URL sai định dạng) dùng `VALIDATION_ERROR`; `BAD_REQUEST` cho các 4xx còn lại không có mã riêng (405, 406, 415…); `INTERNAL_ERROR` cho 5xx. Lỗi bị chặn ở tầng Tomcat cũng trả ProblemDetail. 🆕 Body request (trừ multipart) tối đa 64 KB: vượt → 413 `BAD_REQUEST` (cả body chunked không có Content-Length).
- 🆕 Endpoint 🔓 có thể nhận Bearer (không bắt buộc): khi có thì trả thêm các trường riêng của user (vd `favorite`).
- Phân trang: `?page=0&size=12` → `{items, page, size, total}`.
- Tiền: số nguyên VND. Ngày: `YYYY-MM-DD`. Giờ: `HH:mm`. Timestamp: ISO-8601 UTC.
- Auth: header `Authorization: Bearer <access>`; refresh token nằm trong cookie `rt` (`HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth`).

**Kiểu dữ liệu chung (TS)**
```
PlaceCard  { id, slug, name, category, area:{slug,name}, imageUrl, avgRating, reviewCount, priceFrom|null, tags:string[],
   avgVisitMinutes ✏️ (thẻ hiện thời lượng tham quan theo Figma; trước đây chỉ có ở PlaceDetail),
   indoor:boolean 🆕, favorite:boolean|null 🆕 (null khi chưa đăng nhập), wishlisted:boolean|null 🆕, lat, lng 🆕 (D11: bản đồ tuyến) }
PlaceDetail extends PlaceCard { address, lat, lng, description,
   images:string[] 🆕 (gallery, ảnh đầu = imageUrl), highlights:string[] 🆕 (hoạt động nổi bật), tips:string[] 🆕 (mẹo du lịch),
   prices:[{type,label,minVnd,maxVnd,surveyedAt}], openingHours:[{dow:1-7,open,close}] (thiếu ngày = đóng cửa),
   openNow:boolean, nearby: (PlaceCard & {distanceKm})[], similar:PlaceCard[] 🆕 (đúng 3 nếu đủ dữ liệu: cùng loại hoặc cùng khu vực, không trùng nearby) }
Review     { id, rating, content, author:{id,displayName}, createdAt, updatedAt, mine:boolean }
TripRequest{ mode:AI|MANUAL 🆕, startDate, days:1-5, adults:1-10, children:0-10, origin?:string(<=80) 🆕 (chỉ hiển thị),
   budgetVnd>=500000 (MANUAL: không bắt buộc), spendLevel:SAVING|STANDARD|PREMIUM 🆕 (AI: chọn hạng khách sạn/quán ăn, xem PARAMS),
   interests:tag[1..5] (MANUAL: bỏ qua), pace:RELAXED|NORMAL|PACKED, transport:MOTORBIKE|CAR|WALK_GRAB,
   lodging:{mode:AUTO|PLACE|NONE, placeId?}, mustInclude:id[<=5], exclude:id[], notes?:string(<=500) 🆕 }
TripPlan   { request:TripRequest, hotel:PlaceCard|null,
   days:[{dayIndex, date, zone|null (MANUAL: null), title 🆕, items:[ItineraryItem]}],
   totals:{lodging, meals, tickets, transport, other 🆕 (hoạt động tự do), grand}, budgetVnd|null,
   warnings:[{code, params}], unscheduled:[{placeId, reason}] }
ItineraryItem { id?, type:HOTEL|VISIT|MEAL|FREE 🆕, slot:MORNING|AFTERNOON|EVENING 🆕, place:PlaceCard|null (FREE: null),
   title? 🆕 (FREE: bắt buộc, 1..80), address? 🆕, start, end, startLocked:boolean 🆕 (true = giờ do user đặt, recompute giữ nguyên),
   durationMinutes 🆕, travelMinutes, estCostVnd, userCostVnd? 🆕 (FREE: user nhập), costPerPerson? 🆕, note?(<=300) }
Itinerary  extends TripPlan { id, title, version, shareToken|null, createdAt, updatedAt, narrative|null }
UserDto  ✏️ { id, email, displayName, role, createdAt }
```
Mã cảnh báo: `OVER_BUDGET`, `MUST_INCLUDE_DROPPED`, `PLACE_CLOSED`, `OUTSIDE_OPENING_HOURS`, `DAY_UNDERFILLED`, `DAY_OVERFILLED`, `NO_HOTEL_IN_BUDGET`, `TIME_OVERLAP` 🆕 (giờ user đặt chồng nhau).

**Nguyên tắc**: mọi trường số trong TripPlan (giờ, tiền, travelMinutes, totals) do Java tính hoặc do user nhập (`startLocked`, `userCostVnd`); không trường nào lấy từ LLM.

**Endpoints** (🔓 public · 👤 USER · 🛡 ADMIN)
| Method & path | Quyền | Request → Response |
|---|---|---|
| POST /auth/register | 🔓 | `{email,password,displayName}` → 201 `{accessToken, user}` + set cookie |
| POST /auth/login | 🔓 | `{email,password}` → `{accessToken, user}` + set cookie |
| POST /auth/refresh | 🔓 cookie | → `{accessToken, user}` (xoay vòng refresh token) |
| POST /auth/logout | 🔓 cookie | → 204 |
| GET /me | 👤 | → UserDto ✏️ (thêm `createdAt`) |
| PATCH /me 🆕 | 👤 | `{displayName(2..50)}` → UserDto |
| GET /me/usage 🆕 | 👤 | → `{chat:{used,limit,resetAt}, itineraries, favorites, wishlist}` |
| GET /me/favorites 🆕 | 👤 | → PlaceCard[] (mới nhất trước) |
| PUT/DELETE /me/favorites/{placeId} 🆕 | 👤 | → 204 (idempotent) · 409 `LIST_FULL` (> 100) |
| GET /me/wishlist 🆕 | 👤 | → PlaceCard[] ("Điểm muốn đi", theo thứ tự thêm) |
| PUT/DELETE /me/wishlist/{placeId} 🆕 | 👤 | → 204 (idempotent) · 409 `LIST_FULL` (> 30) |
| GET /stats/public 🆕 | 🔓 | → `{places, foodPlaces, categories, tags}` (số liệu trang chủ, cache 10 phút) |
| GET /areas · GET /tags | 🔓 | → danh sách |
| GET /places | 🔓 | `q,category,area,tags(csv),priceMax,ratingMin,favoritesOnly 🆕(👤),indoor 🆕,sort(relevance\|rating\|price\|price_desc 🆕),page,size` → Page<PlaceCard> |
| GET /places/autocomplete?q= | 🔓 | → `[{id,slug,name,area}]` (≤ 8) |
| GET /places/{slug} | 🔓 | → PlaceDetail |
| GET /places/{id}/reviews?sort=new\|high\|low&page | 🔓 | → Page<Review> (10/trang; chỉ review VISIBLE + review của chính người gọi kể cả đã ẩn; có Bearer thì review của mình luôn đứng đầu trang 0) · place không PUBLISHED → 404 |
| POST /places/{id}/reviews | 👤 | `{rating,content}` (`rating` phải là số nguyên JSON 1–5: `4.7`, `"4"` → 400) → 201 Review · 409 `ALREADY_REVIEWED` · 429 `RATE_LIMITED` |
| PUT/DELETE /reviews/{id} | 👤 chủ | → Review / 204 · người khác → 403 `FORBIDDEN` (sửa review đã ẩn vẫn giữ ẩn; XOÁ review đang ẩn → 409 `REVIEW_HIDDEN`, chờ admin) |
| POST /reviews/{id}/report | 👤 | `{reason?}` (body tuỳ chọn, ≤ 300 ký tự) → 204 · 409 `ALREADY_REPORTED` · review của mình → 403 `FORBIDDEN` · review đã ẩn → 404 |
| GET /weather/forecast | 🔓 | → `{current 🆕:{temp,feelsLike,code,rainProb,humidity,windKmh,updatedAt}, days:[{date,code,tMin,tMax,rainProb}]}` (`days` 7 ngày, phần tử đầu là hôm nay; `rainProb` có thể null; `updatedAt` ISO +07:00; `Cache-Control: max-age=300, public`) · Open-Meteo lỗi → 503 `WEATHER_UNAVAILABLE` |
| GET /weather/suggestions | 🔓 | ✏️ → `{rainy:boolean, places: PlaceCard[≤3]}`: hợp thời tiết hôm nay, không gồm HOTEL, rating cao trước (mưa → chỉ `indoor=true`, không mưa → `indoor=false`) · Open-Meteo lỗi → 503 `WEATHER_UNAVAILABLE` |
| POST /itineraries/generate | 🔓 | TripRequest → TripPlan · 422 `BUDGET_TOO_LOW {minBudgetVnd}` · 🆕 `request.lodging` trong kết quả = `{PLACE, placeId}` của khách sạn đã chọn (AUTO mà không có khách sạn nào → `{NONE}`) · `startDate` từ hôm qua tới +730 ngày (recompute: từ 365 ngày trước), ngoài khoảng → 400 · `budgetVnd` ≤ 100 tỷ |
| POST /itineraries/recompute ✏️ | 🔓 | `{request, days:[{dayIndex, items:[{type, slot, placeId?, start?, startLocked?, durationMinutes?, title?, address?, userCostVnd?, costPerPerson?, note?}]}]}` → TripPlan (giữ nguyên thứ tự và giờ khoá; FREE không cần placeId). 🆕 Khách sạn của lộ trình gửi qua `request.lodging = {mode: PLACE, placeId}` — `generate` đã trả sẵn `request.lodging` dạng này khi có khách sạn, nên gửi lại nguyên `plan.request` là đúng; lộ trình > 1 ngày mà `lodging.mode = AUTO` → 400 `lodging.mode`; `PLACE` thiếu `placeId` → 400 `lodging.placeId`; NONE = không có khách sạn. Mỗi ngày có thể gửi `zone` (lấy từ TripPlan): mode AI giữ zone + tên ngày, MANUAL bỏ qua. `userCostVnd` ≤ 1 tỷ. `budgetVnd` không bắt buộc (không có thì không cảnh báo `OVER_BUDGET`); `address`/`note` được trả lại đúng mục; tối đa 30 mục/ngày |
| POST /itineraries ✏️ | 👤 | `{title(1..100, không ký tự điều khiển), plan:{request, days}}` — `plan` cùng dạng body `/recompute` → 201 Itinerary. Server tính lại bằng recompute rồi mới lưu (con số không lấy từ client; lỗi recompute giữ nguyên field, vd `plan` nhiều ngày AUTO → 400 `lodging.mode`). Cảnh báo chỉ có lúc generate (`MUST_INCLUDE_DROPPED`, `NO_HOTEL_IN_BUDGET`, `DAY_UNDERFILLED`) và `unscheduled` không được lưu. Tối đa 50 lộ trình/người → 409 `LIST_FULL` |
| GET /itineraries | 👤 | → `[{id,title,mode 🆕,startDate,days,grand,coverImageUrl 🆕,shared 🆕,updatedAt}]` (mới sửa trước; ảnh bìa = ảnh điểm tham quan đầu tiên có ảnh, không có thì ảnh khách sạn, không có thì null) |
| GET /itineraries/{id} | 👤 chủ | → Itinerary (không phải chủ hoặc không tồn tại → 404 `NOT_FOUND`; id không phải số → 400) |
| PUT /itineraries/{id} | 👤 chủ | `{title, plan, version}` (`plan` cùng dạng body `/recompute`; server tính lại rồi lưu như POST) → Itinerary (`version` + 1) · 409 `VERSION_CONFLICT` · không phải chủ → 404 |
| PATCH /itineraries/{id} 🆕 | 👤 chủ | `{title(1..100), version}` → Itinerary (`version` + 1) · 409 `VERSION_CONFLICT` (đổi tên) |
| POST /itineraries/{id}/duplicate 🆕 | 👤 chủ | → 201 Itinerary (title "… (bản sao)", cắt tên gốc để ≤ 100; không copy shareToken) · 409 `LIST_FULL` |
| DELETE /itineraries/{id} | 👤 chủ | → 204 · không phải chủ / không tồn tại → 404 |
| POST/DELETE /itineraries/{id}/share | 👤 chủ | → `{shareToken}` / 204 (bật khi đang bật trả token cũ; không đổi `version`) |
| GET /public/itineraries/{token} | 🔓 | → Itinerary bỏ `id, version, shareToken, createdAt` và `request.origin/notes` · tắt chia sẻ / token sai → 404 |
| POST /public/itineraries/{token}/copy 🆕 | 👤 | → 201 Itinerary ("Tạo bản sao cho tôi", giữ tên) · 409 `LIST_FULL` · 404 như trên |
| POST /itineraries/copilot 🆕 | 🔓 | `{plan:TripPlan, dayIndex, action?:REDUCE_COST\|ADD\|SWAP\|OPTIMIZE_ROUTE, message?(1..300)}` (đúng 1 trong `action`/`message`) → `{plan:TripPlan, operations:[{op:ADD\|REMOVE\|REPLACE\|MOVE\|REORDER, dayIndex, itemIndex?, placeId?, toSlot?}], reply}` · LLM chỉ dùng để hiểu `message` thành action; ứng viên + số liệu từ DB/engine; luôn recompute · 503 `AI_UNAVAILABLE` · tính vào rate limit generate |
| POST /itineraries/suggestions 🆕 | 🔓 | `{plan:TripPlan, dayIndex, slot?, filters?:[CHEAPER\|INDOOR\|NEAR_HOTEL\|KIDS], message?(1..300)}` → `{items:[{place:PlaceCard, slot, start, estCostVnd, reason, overBudget}] (≤3), remainingBudgetVnd}` · `reason` theo mẫu câu cố định · 503 `AI_UNAVAILABLE` khi có `message` |
| POST /itineraries/narrative | 🔓 | TripPlan → SSE `token*`, `done` |
| GET /ai/status | 🔓 | → `{online:boolean}` |
| POST /chat/messages ✏️ | 🔓 | `{sessionId?, message(1..500), regenerate? 🆕:boolean (tạo lại câu trả lời cuối, không lưu thêm tin user)}` → SSE (xem 7.3) · (D14) `message` đếm code point sau NFC + bỏ khoảng trắng hai đầu, cho `\n`/`\t`, chặn ký tự điều khiển khác, U+2028/2029, ký tự bidi và BOM; `regenerate:true` bỏ qua `message`, cần `sessionId` có câu hỏi (thiếu → 400 `errors[{field:sessionId\|regenerate}]`). Phiên của user khác / không tồn tại → 404; phiên khách (tạo khi chưa đăng nhập) ai có id cũng dùng được. Lỗi trước khi mở stream trả HTTP thường: 400, 401, 404, 429 `RATE_LIMITED`. Event: `meta {sessionId, sources:[{key:"P{placeId}"\|"G{chunkId}", placeId?, slug?, name, focus?:true (địa điểm câu hỏi nhắc tới)}]}` → `token {t}`* → `done {messageId, warnings:[{code:"PRICE_MISMATCH", text}], places:PlaceCard[] (≤3), suggestPlanner}` hoặc `error {code}` với `code` ∈ `AI_UNAVAILABLE` (AI tắt, gửi ngay, không tính lượt), `AI_BUSY` (đã có 2 câu đang trả lời, chờ 10 s không tới lượt), `AI_TIMEOUT` (quá hạn tổng), `AI_ERROR`. Có `error` thì câu trả lời không được lưu (câu hỏi vẫn lưu; dùng `regenerate` để trả lời lại). Giữa các event có comment SSE `:ping` mỗi 5 s (client bỏ qua). |
| GET /chat/quota 🆕 | 🔓 | → `{used, limit, resetAt}` (20/giờ khách theo IP, 60/giờ user; cùng bộ đếm với rate limit) · (D15) `resetAt` = lúc nạp lại đủ lượt, `null` khi chưa dùng lượt nào; AI tắt (`AI_UNAVAILABLE`) không tính |
| GET /chat/sessions 🆕 | 👤 | → `[{id,title,updatedAt}]` (khách: FE lưu id phiên trong localStorage) · (D15) chỉ phiên của chính user, mới cập nhật trước, tối đa 100; `title` = tên tự đặt, chưa đặt thì câu hỏi đầu (gộp khoảng trắng, ≤ 60 ký tự) |
| GET /chat/sessions/{id}/messages | 🔓 chủ phiên | → `[{id 🆕,role,content,sources,places 🆕:PlaceCard[],suggestPlanner 🆕:boolean,warnings 🆕:[{code,text}],createdAt}]` · (D15) mỗi câu hỏi (USER, theo thứ tự) kèm ngay sau là câu trả lời MỚI NHẤT của chính nó (ghép theo `reply_to`; câu hỏi lỗi chưa có trả lời thì đứng một mình); tối đa 200 câu hỏi gần nhất; `places` = đúng các thẻ đã gửi trong `done` (bỏ địa điểm không còn PUBLISHED; bản ghi trước D15 lấy ≤ 3 địa điểm đầu của `sources`); `warnings`/`suggestPlanner` như lúc trả lời. "Chủ phiên" (cả PATCH/DELETE): phiên của khách (`user_id` null) ai có id cũng dùng được; phiên của user chỉ user đó; còn lại → 404 `NOT_FOUND`; id sai dạng → 400 |
| PATCH /chat/sessions/{id} 🆕 | 🔓 chủ phiên | `{title(1..60)}` → 204 · (D15) 1–60 code point sau khi bỏ khoảng trắng hai đầu; chặn ký tự điều khiển (kể cả tab/xuống dòng), U+2028/2029, ký tự bidi/BOM (cho ZWJ/ZWNJ, tag emoji) như tên lộ trình → 400 `errors[{field:title}]` |
| DELETE /chat/sessions/{id} 🆕 · DELETE /chat/sessions 🆕 | 🔓 chủ phiên · 👤 | → 204 (xoá một phiên · xoá toàn bộ lịch sử của user) |
| GET /admin/stats | 🛡 | → `{places,users,reviews,itineraries,chats7d, ai:{online,chunks,pending}}` |
| GET /admin/places?q&status&page | 🛡 | → Page<PlaceCard & {status}> |
| GET/POST/PUT/DELETE /admin/places[/{id}] | 🛡 | AdminPlaceForm = PlaceDetail (bỏ field tính toán) + `status, tagSlugs, prices[], openingHours[]` |
| GET /admin/reviews?filter=reported\|hidden&page | 🛡 | → Page<Review & {status,reportCount,place}> |
| POST /admin/reviews/{id}/hide · /unhide | 🛡 | → 204 |
| GET /admin/users?q&page · PATCH /admin/users/{id} | 🛡 | `{locked}` → 204 |
| POST /admin/ai/reindex | 🛡 | → 202 |

---

