# ADR 0001: Modular monolith, package-by-feature

**Quyết định**: một ứng dụng Spring Boot, chia module theo tính năng (auth, place, review, itinerary, ai, ...). Không tách microservice.

**Lý do**: một người làm trong 4 tuần; ranh giới module vẫn giữ rõ để sau này có thể tách.
