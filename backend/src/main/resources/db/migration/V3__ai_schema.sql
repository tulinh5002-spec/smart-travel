-- Schema cho RAG và chat.
CREATE TABLE rag_chunk (
    id           BIGSERIAL PRIMARY KEY,
    place_id     BIGINT REFERENCES place (id) ON DELETE CASCADE,
    source_type  VARCHAR(10) NOT NULL CHECK (source_type IN ('PLACE', 'REVIEWS', 'GUIDE')),
    source_key   VARCHAR(100) NOT NULL UNIQUE,
    content      TEXT        NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    embedding    VECTOR(1024),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    content_tsv  TSVECTOR GENERATED ALWAYS AS (
        to_tsvector('simple', f_unaccent(content))
    ) STORED
);
CREATE INDEX idx_rag_chunk_embedding ON rag_chunk USING hnsw (embedding vector_cosine_ops);
CREATE INDEX idx_rag_chunk_tsv ON rag_chunk USING GIN (content_tsv);
CREATE INDEX idx_rag_chunk_place ON rag_chunk (place_id);

CREATE TABLE chat_session (
    id         UUID PRIMARY KEY,
    user_id    BIGINT REFERENCES app_user (id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE chat_message (
    id         BIGSERIAL PRIMARY KEY,
    session_id UUID        NOT NULL REFERENCES chat_session (id) ON DELETE CASCADE,
    role       VARCHAR(10) NOT NULL CHECK (role IN ('USER', 'ASSISTANT')),
    content    TEXT        NOT NULL,
    sources    JSONB       NOT NULL DEFAULT '[]'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_chat_message_session ON chat_message (session_id, id);
