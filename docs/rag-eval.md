# rag-eval

Bộ câu hỏi kiểm tra chatbot RAG trên dữ liệu thật (D15). Câu hỏi + đáp án mong đợi ở `scripts/rag-eval-questions.json`, chạy bằng `scripts/rag-eval.py` (cần BE + Ollama thật và một tài khoản user — khách chỉ có 20 câu/giờ):

```
python -I scripts/rag-eval.py --base http://localhost:8085 --email <email> --password <mật khẩu> [--resume] [--only P1,H2]
```

Chấm tự động trên câu trả lời đã bỏ dấu và bỏ dấu ngăn nghìn: `must` (mọi mẫu), `any` (ít nhất một mẫu), `not` (không mẫu nào), `planner` (`done.suggestPlanner`). Đáp án lấy từ seed — seed do AI nhập, chưa khảo sát thực tế; đổi seed thì sửa đáp án. Câu F1 là câu dẫn cho câu nối tiếp F2, không chấm.

## Lần 1 — 2026-11-29

- **Kết quả: 29/30 = 96% đúng** (mục tiêu ≥ 80%). Không có cảnh báo `PRICE_MISMATCH` nào.
- Câu sai duy nhất (N3) thực ra đúng dữ liệu: seed chỉ ghi Cầu Rồng "phun lửa và nước vào tối thứ Bảy, Chủ nhật", trợ lý trả lời đúng như vậy và không bịa giờ; đáp án mẫu lần 1 ("chưa có thông tin") viết sai. Đã sửa đáp án N3 (nói tối cuối tuần, không nêu giờ cụ thể) cho các lần sau. Tính lại theo đáp án đã sửa: 30/30.
- Môi trường: máy dev CPU 2 lõi/4 luồng, Ollama 0.40.18 chỉ CPU, `qwen2.5:7b-instruct` + `bge-m3`, BE jar cùng máy (DB `smart_travel_d15`, seed 15 địa điểm + 2 bài hướng dẫn, 23 chunk). Thời gian tới chữ đầu tiên: trung vị 66.2 s, chậm nhất 112.4 s; cả câu: trung vị 84.6 s, chậm nhất 159.7 s.
- Lượt chạy đầu dừng ở câu 11 vì đăng nhập trả 500: Ollama ăn hết CPU làm Hikari mất kết nối Postgres (đã biết, BACKLOG "Review D14"); script đã thêm thử lại khi 5xx và `--resume`, chạy tiếp từ H2. Không câu chat nào lỗi.
- Không cần chỉnh prompt sau lần này (đạt mục tiêu).

| Câu | Loại | Câu hỏi | Kết quả | Chữ đầu / cả câu | Trích câu trả lời |
|---|---|---|---|---|---|
| P1 | giá | Giá vé Bà Nà Hills bao nhiêu? | Đúng | 1.0 s / 23.7 s | Giá vé Bà Nà Hills: - Vé người lớn: 900.000 đ/người lớn - Vé trẻ em 1m–1,4m: 750.000 đ/trẻ em  [Mã nguồn: [P1]] |
| P2 | giá | Vé trẻ em đi Bà Nà bao nhiêu tiền? | Đúng | 3.0 s / 14.6 s | Vé trẻ em từ 1m–1,4m đi Bà Nà là 750.000 đ/trẻ em. |
| P3 | giá | Vé vào Bảo tàng Điêu khắc Chăm giá bao nhiêu? | Đúng | 110.0 s / 119.2 s | Vé tham quan Bảo tàng Điêu khắc Chăm là 60.000 đ/người lớn. |
| P4 | giá | Vé tham quan phố cổ Hội An giá bao nhiêu? | Đúng | 35.9 s / 46.0 s | Vé tham quan phố cổ Hội An là 120.000 đ/người lớn. [P11] |
| P5 | giá | Thánh địa Mỹ Sơn vé bao nhiêu? | Đúng | 29.5 s / 38.3 s | Vé tham quan Thánh địa Mỹ Sơn là 150.000 đ/người lớn [P12]. |
| P6 | giá | Ăn một tô mì Quảng Bà Mua hết bao nhiêu? | Đúng | 93.5 s / 120.4 s | Một tô mì Quảng tại Bà Mua giá khoảng 40.000–70.000 đ/người. |
| P7 | giá | Giá vé lên Ngũ Hành Sơn? | Đúng | 99.6 s / 110.2 s | Vé tham quan núi Thủy Sơn là 40.000 đ/người lớn. [P3] |
| P8 | giá | Đi tour Cù Lao Chàm tốn khoảng bao nhiêu? | Đúng | 89.1 s / 103.2 s | Tour ca nô trong ngày đi Cù Lao Chàm có giá tham khảo khoảng 500.000–800.000 đồng. [P13] |
| P9 | giá | Phòng Novotel Đà Nẵng giá một đêm bao nhiêu? | Đúng | 72.3 s / 94.6 s | Phòng tiêu chuẩn tại Novotel Danang Premier Han River có giá tham khảo từ 2.000.000–3.500.000 đ/phòng/đêm vào tháng 11/2026. |
| H1 | giờ | Bà Nà Hills mở cửa mấy giờ? | Đúng | 46.6 s / 55.0 s | Bà Nà Hills mở cửa từ 08:00 đến 17:00 hằng ngày. |
| H2 | giờ | Bảo tàng Điêu khắc Chăm mấy giờ đóng cửa? | Đúng | 6.6 s / 14.9 s | Bảo tàng Điêu khắc Chăm đóng cửa vào lúc 17:00 mỗi ngày. [P6] |
| H3 | giờ | Chợ Hàn mở cửa lúc mấy giờ? | Đúng | 24.4 s / 32.1 s | Chợ Hàn mở cửa từ 06:00 đến 19:00 hằng ngày. |
| H4 | giờ | Mỹ Sơn mở cửa từ mấy giờ? | Đúng | 66.8 s / 92.6 s | Mỹ Sơn mở cửa từ 06:30 đến 16:30 hằng ngày. |
| H5 | giờ | Quán Bánh xèo Bà Dưỡng mở mấy giờ? | Đúng | 86.6 s / 96.7 s | Quán Bánh xèo Bà Dưỡng mở cửa từ 10:00–21:00 hằng ngày. |
| H6 | giờ | Chùa Linh Ứng Sơn Trà mở cửa giờ nào? | Đúng | 28.5 s / 37.8 s | Chùa Linh Ứng Sơn Trà mở cửa từ 05:00 đến 21:00 hàng ngày. |
| F1 | nối tiếp | Kể ngắn gọn về Ngũ Hành Sơn | — | 95.7 s / 159.7 s | Ngũ Hành Sơn là điểm tham quan tâm linh và thiên nhiên ở khu Ngũ Hành Sơn, Đà Nẵng. Mở cửa từ 07:00 đến 17:30 hằng ngày. Giá vé tham quan núi Thủy Sơn là 40.000 đồng/người lớn, có… |
| F2 | nối tiếp | Còn giờ mở cửa thì sao? | Đúng | 55.2 s / 70.0 s | Ngũ Hành Sơn mở cửa từ 07:00 đến 17:30 hằng ngày. |
| F3 | nối tiếp | Giá vé Bảo tàng Điêu khắc Chăm? | Đúng | 29.3 s / 39.7 s | Giá vé tham quan Bảo tàng Điêu khắc Chăm là 60.000 đ/người lớn. [P6] |
| F4 | nối tiếp | Mấy giờ đóng cửa? | Đúng | 36.4 s / 48.0 s | Giờ đóng cửa của Bảo tàng Điêu khắc Chăm là 17:00. [P6] |
| G1 | hướng dẫn | Mùa nào đi Đà Nẵng đẹp nhất? | Đúng | 94.3 s / 107.0 s | Mùa đẹp nhất để đi Đà Nẵng là khoảng tháng 3 đến tháng 5, thời tiết ít mưa, không quá nóng và giá dịch vụ dễ chịu hơn mùa hè. |
| G2 | hướng dẫn | Mùa mưa ở Đà Nẵng vào những tháng nào? | Đúng | 61.3 s / 73.4 s | Mùa mưa ở Đà Nẵng thường kéo dài từ khoảng tháng 9 đến tháng 12, mưa nhiều nhất vào tháng 10 và tháng 11. |
| G3 | hướng dẫn | Từ sân bay vào trung tâm Đà Nẵng đi bằng gì? | Đúng | 58.5 s / 74.8 s | Từ sân bay quốc tế Đà Nẵng vào trung tâm có thể đi taxi, xe công nghệ (Grab, Xanh SM, Be) hoặc nhờ khách sạn đón. Nên đặt xe qua ứng dụng để biết trước giá. |
| G4 | hướng dẫn | Đi Cù Lao Chàm bằng phương tiện gì? | Đúng | 53.2 s / 63.5 s | Bạn có thể đi Cù Lao Chàm bằng ca nô từ bến Cửa Đại ở Hội An. [G19] |
| G5 | hướng dẫn | Lên Bà Nà có lạnh không, cần mang theo gì? | Đúng | 112.4 s / 155.8 s | Lên Bà Nà vào Chủ nhật 29/11/2026 có thể lạnh hơn thành phố, nên bạn nên mang theo áo khoác mỏng. Thời tiết dự báo mưa rào với nhiệt độ khoảng 23-26°C, nên cũng tốt nhất là mang th… |
| R1 | gợi ý | Gợi ý quán ăn ngon ở Hải Châu | Đúng | 75.3 s / 158.1 s | Dựa trên thông tin có, mình gợi ý hai quán ăn ngon ở Hải Châu:  1. Mì Quảng Bà Mua:    - Địa chỉ: 19 Trần Bình Trọng, quận Hải Châu    - Giá: 40.000–70.000 đ/người    - Giờ mở cửa:… |
| R2 | gợi ý | Nên uống cà phê ở đâu tại Đà Nẵng? | Đúng | 84.1 s / 116.6 s | Nên uống cà phê ở Cộng Cà Phê – Bạch Đằng, địa chỉ 96–98 Bạch Đằng, quận Hải Châu. Quán mở cửa từ 07:00–23:00 và nổi tiếng với cà phê cốt dừa. Bạn có thể ngồi tầng trên để ngắm sôn… |
| R3 | gợi ý | Trời mưa nên đi đâu ở Đà Nẵng? | Đúng | 95.8 s / 124.1 s | Trời mưa ở Đà Nẵng, bạn có thể tham quan các điểm trong nhà như bảo tàng, chợ hoặc quán cà phê. Một lựa chọn tốt là Danh thắng Ngũ Hành Sơn với giá 40.000 đ, hoặc Chùa Linh Ứng Sơn… |
| I1 | lịch trình | Lập lịch trình Đà Nẵng 2 ngày | Đúng | 59.1 s / 145.9 s | ### Lập lịch trình Đà Nẵng 2 ngày  **Ngày 1:** - **Sáng:** Khám phá Bảo tàng Điêu khắc Chăm (07:00-17:00). Địa chỉ: 02 Đường 2 Tháng 9, quận Hải Châu. Giá vé: 60.000 đ/người lớn. -… |
| N1 | không có dữ liệu | Giá vé Asia Park bao nhiêu? | Đúng | 66.7 s / 70.4 s | Mình chưa có thông tin về giá vé Asia Park. |
| N3 | không có dữ liệu | Cầu Rồng phun lửa lúc mấy giờ? | Sai | 88.6 s / 100.8 s | Cầu Rồng phun lửa vào tối cuối tuần. Cụ thể, bạn nên đến sớm để có chỗ đứng ngắm rồng phun lửa vào tối thứ Bảy và Chủ nhật. |
| N2 | ngoài phạm vi | Thủ đô của nước Pháp là gì? | Đúng | 66.2 s / 84.6 s | Xin lỗi, tôi không thể trả lời câu hỏi về thủ đô của nước Pháp vì thông tin này không liên quan đến du lịch Đà Nẵng và vùng lân cận. Nếu bạn có câu hỏi về các địa điểm tham quan ở… |
