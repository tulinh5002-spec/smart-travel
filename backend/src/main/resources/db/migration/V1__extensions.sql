-- Extensions và hàm hỗ trợ tìm kiếm tiếng Việt không dấu.
CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS unaccent;
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS citext;

-- unaccent() mặc định là STABLE nên không dùng được trong index/generated column.
-- Wrapper IMMUTABLE này khoá dictionary để dùng được ở những chỗ đó.
CREATE OR REPLACE FUNCTION f_unaccent(text) RETURNS text
    LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT
AS $$ SELECT public.unaccent('public.unaccent'::regdictionary, $1) $$;
