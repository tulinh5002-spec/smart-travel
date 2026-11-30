-- Schema nghiệp vụ.
CREATE TABLE app_user (
    id            BIGSERIAL PRIMARY KEY,
    email         CITEXT       NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    display_name  VARCHAR(50)  NOT NULL,
    role          VARCHAR(10)  NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    locked        BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE refresh_token (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);
CREATE INDEX idx_refresh_token_user ON refresh_token (user_id);

CREATE TABLE area (
    id   BIGSERIAL PRIMARY KEY,
    slug VARCHAR(60)  NOT NULL UNIQUE,
    name VARCHAR(100) NOT NULL,
    zone VARCHAR(20)  NOT NULL CHECK (zone IN ('TRUNG_TAM', 'NAM', 'BA_NA', 'MY_SON', 'CU_LAO_CHAM')),
    lat  DOUBLE PRECISION NOT NULL,
    lng  DOUBLE PRECISION NOT NULL
);

CREATE TABLE tag (
    id   BIGSERIAL PRIMARY KEY,
    slug VARCHAR(60)  NOT NULL UNIQUE,
    name VARCHAR(100) NOT NULL
);

CREATE TABLE place (
    id               BIGSERIAL PRIMARY KEY,
    slug             VARCHAR(120) NOT NULL UNIQUE,
    name             VARCHAR(200) NOT NULL,
    category         VARCHAR(12)  NOT NULL
        CHECK (category IN ('ATTRACTION', 'FOOD', 'CAFE', 'HOTEL', 'ACTIVITY', 'SHOPPING')),
    area_id          BIGINT       NOT NULL REFERENCES area (id),
    address          VARCHAR(300),
    lat              DOUBLE PRECISION NOT NULL,
    lng              DOUBLE PRECISION NOT NULL,
    description      TEXT,
    avg_visit_minutes INT         NOT NULL DEFAULT 60 CHECK (avg_visit_minutes > 0),
    price_level      SMALLINT     NOT NULL DEFAULT 1 CHECK (price_level BETWEEN 1 AND 4),
    image_url        VARCHAR(500),
    image_credit     VARCHAR(200),
    avg_rating       NUMERIC(3, 2) NOT NULL DEFAULT 0,
    review_count     INT          NOT NULL DEFAULT 0,
    status           VARCHAR(10)  NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PUBLISHED')),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    search_tsv       TSVECTOR GENERATED ALWAYS AS (
        setweight(to_tsvector('simple', f_unaccent(name)), 'A') ||
        setweight(to_tsvector('simple', f_unaccent(coalesce(description, ''))), 'C')
    ) STORED
);
CREATE INDEX idx_place_tsv ON place USING GIN (search_tsv);
CREATE INDEX idx_place_name_trgm ON place USING GIN (f_unaccent(name) gin_trgm_ops);
CREATE INDEX idx_place_filter ON place (status, category, area_id);

CREATE TABLE place_tag (
    place_id BIGINT NOT NULL REFERENCES place (id) ON DELETE CASCADE,
    tag_id   BIGINT NOT NULL REFERENCES tag (id) ON DELETE CASCADE,
    PRIMARY KEY (place_id, tag_id)
);

CREATE TABLE place_price (
    id          BIGSERIAL PRIMARY KEY,
    place_id    BIGINT       NOT NULL REFERENCES place (id) ON DELETE CASCADE,
    price_type  VARCHAR(20)  NOT NULL
        CHECK (price_type IN ('TICKET_ADULT', 'TICKET_CHILD', 'MEAL_PER_PERSON', 'ROOM_PER_NIGHT', 'SERVICE')),
    label       VARCHAR(100) NOT NULL,
    min_vnd     BIGINT       NOT NULL CHECK (min_vnd >= 0),
    max_vnd     BIGINT       NOT NULL,
    surveyed_at DATE         NOT NULL,
    CHECK (min_vnd <= max_vnd)
);
CREATE INDEX idx_place_price_place ON place_price (place_id);

CREATE TABLE opening_hours (
    place_id   BIGINT   NOT NULL REFERENCES place (id) ON DELETE CASCADE,
    dow        SMALLINT NOT NULL CHECK (dow BETWEEN 1 AND 7),
    open_time  TIME     NOT NULL,
    close_time TIME     NOT NULL,
    PRIMARY KEY (place_id, dow)
);

CREATE TABLE review (
    id           BIGSERIAL PRIMARY KEY,
    place_id     BIGINT      NOT NULL REFERENCES place (id) ON DELETE CASCADE,
    user_id      BIGINT      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    rating       SMALLINT    NOT NULL CHECK (rating BETWEEN 1 AND 5),
    content      TEXT        NOT NULL,
    status       VARCHAR(10) NOT NULL DEFAULT 'VISIBLE' CHECK (status IN ('VISIBLE', 'HIDDEN')),
    report_count INT         NOT NULL DEFAULT 0,
    is_seed      BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (place_id, user_id)
);
CREATE INDEX idx_review_place ON review (place_id, status, created_at DESC);

CREATE TABLE review_report (
    review_id  BIGINT      NOT NULL REFERENCES review (id) ON DELETE CASCADE,
    user_id    BIGINT      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    reason     VARCHAR(300),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (review_id, user_id)
);

-- Lộ trình lưu nguyên khối dạng jsonb (xem ADR 0003).
CREATE TABLE itinerary (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    title       VARCHAR(200) NOT NULL,
    start_date  DATE         NOT NULL,
    days        INT          NOT NULL CHECK (days BETWEEN 1 AND 5),
    budget_vnd  BIGINT       NOT NULL,
    plan        JSONB        NOT NULL,
    share_token VARCHAR(40) UNIQUE,
    version     INT          NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_itinerary_user ON itinerary (user_id, updated_at DESC);

CREATE TABLE best_time (
    month SMALLINT PRIMARY KEY CHECK (month BETWEEN 1 AND 12),
    score SMALLINT NOT NULL CHECK (score BETWEEN 1 AND 5),
    note  VARCHAR(300) NOT NULL
);
