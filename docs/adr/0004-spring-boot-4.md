# ADR 0004: Dùng Spring Boot 4.1.x thay vì 3.x

**Bối cảnh**: plan ban đầu ghi Spring Boot 3, nhưng Spring Initializr hiện chỉ cấp phiên bản >= 4.0. Spring AI Ollama và pgvector có hỗ trợ Boot 4.

**Quyết định**: dùng Spring Boot 4.1.2, Java 21 làm mục tiêu biên dịch (JDK cài trên máy là 25, vẫn chạy được).

**Hệ quả**: một số package test đổi tên (ví dụ `org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc`). Starter tên mới: `spring-boot-starter-webmvc`, `spring-boot-starter-flyway`.
