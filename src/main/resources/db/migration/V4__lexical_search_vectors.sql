ALTER TABLE chunks
    ADD COLUMN IF NOT EXISTS search_vector_en tsvector
        GENERATED ALWAYS AS (
            setweight(to_tsvector('english', coalesce(content, '')), 'B')
        ) STORED;

ALTER TABLE chunks
    ADD COLUMN IF NOT EXISTS search_vector_simple tsvector
        GENERATED ALWAYS AS (
            setweight(to_tsvector('simple', coalesce(content, '')), 'B')
        ) STORED;

ALTER TABLE chunk_metadata
    ADD COLUMN IF NOT EXISTS search_vector_en tsvector
        GENERATED ALWAYS AS (
            setweight(to_tsvector('english', coalesce(section_title, '')), 'A') ||
            setweight(to_tsvector('english', coalesce(subsection_title, '')), 'A') ||
            setweight(to_tsvector('english', coalesce(section_path, '')), 'B') ||
            setweight(to_tsvector('english', coalesce(content_kind, '')), 'D')
        ) STORED;

ALTER TABLE chunk_metadata
    ADD COLUMN IF NOT EXISTS search_vector_simple tsvector
        GENERATED ALWAYS AS (
            setweight(to_tsvector('simple', coalesce(section_title, '')), 'A') ||
            setweight(to_tsvector('simple', coalesce(subsection_title, '')), 'A') ||
            setweight(to_tsvector('simple', coalesce(section_path, '')), 'B') ||
            setweight(to_tsvector('simple', coalesce(content_kind, '')), 'D')
        ) STORED;

CREATE INDEX IF NOT EXISTS idx_chunks_search_vector_en
    ON chunks
    USING GIN (search_vector_en);

CREATE INDEX IF NOT EXISTS idx_chunks_search_vector_simple
    ON chunks
    USING GIN (search_vector_simple);

CREATE INDEX IF NOT EXISTS idx_chunk_metadata_search_vector_en
    ON chunk_metadata
    USING GIN (search_vector_en);

CREATE INDEX IF NOT EXISTS idx_chunk_metadata_search_vector_simple
    ON chunk_metadata
    USING GIN (search_vector_simple);

CREATE INDEX IF NOT EXISTS idx_documents_access_tags_json
    ON documents
    USING GIN (access_tags_json);
