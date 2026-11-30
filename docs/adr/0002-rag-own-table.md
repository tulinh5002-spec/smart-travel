# ADR 0002: RAG dùng bảng `rag_chunk` tự quản

**Quyết định**: không dùng `PgVectorStore` của Spring AI; tự quản bảng `rag_chunk` qua `JdbcClient`, vẫn dùng `EmbeddingModel` của Spring AI.

**Lý do**: cần FK cascade theo place, hybrid search (vector + FTS cùng bảng), lọc theo trạng thái place, theo dõi chunk chưa embed.
