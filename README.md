# Smart Travel Đà Nẵng

Website du lịch thông minh cho TP Đà Nẵng: xem địa điểm, giá, đánh giá; lập lộ trình tối ưu; chatbot RAG chạy model local.

- Kế hoạch: [docs/plans/2026-11-09-smart-travel-danang.md](docs/plans/2026-11-09-smart-travel-danang.md)
- Tài liệu: [PRD](docs/PRD.md) · [PARAMS](docs/PARAMS.md) · [API](docs/API.md) · [TECH](docs/TECH.md) · [BACKLOG](docs/BACKLOG.md) · [SETUP](docs/SETUP.md)

## Chạy nhanh (dev)

Tạo file môi trường từ `.env.example` (đặt tên `.env`, không commit), sau đó:

```
docker compose up -d postgres
cd backend && ./mvnw spring-boot:run       # http://localhost:8080/actuator/health
cd frontend && npm install && npm run dev  # http://localhost:5173
```
