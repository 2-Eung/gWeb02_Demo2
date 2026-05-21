CREATE TABLE data_sources (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(64) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL,
    source_type VARCHAR(64) NOT NULL,
    official_documentation_url TEXT,
    risk_level VARCHAR(32) NOT NULL DEFAULT 'normal',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE ingestion_runs (
    id BIGSERIAL PRIMARY KEY,
    source_id BIGINT REFERENCES data_sources(id),
    status VARCHAR(32) NOT NULL,
    requested_count INTEGER NOT NULL DEFAULT 0,
    success_count INTEGER NOT NULL DEFAULT 0,
    failure_count INTEGER NOT NULL DEFAULT 0,
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at TIMESTAMPTZ,
    message TEXT
);

CREATE TABLE api_request_logs (
    id BIGSERIAL PRIMARY KEY,
    ingestion_run_id BIGINT REFERENCES ingestion_runs(id),
    source_id BIGINT REFERENCES data_sources(id),
    endpoint TEXT NOT NULL,
    request_params JSONB NOT NULL DEFAULT '{}'::jsonb,
    status_code INTEGER,
    error_message TEXT,
    requested_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    duration_ms INTEGER
);

CREATE TABLE raw_payloads (
    id BIGSERIAL PRIMARY KEY,
    source_id BIGINT NOT NULL REFERENCES data_sources(id),
    external_id VARCHAR(128) NOT NULL,
    payload_hash VARCHAR(128) NOT NULL,
    payload_size_bytes INTEGER NOT NULL,
    keep_payload BOOLEAN NOT NULL DEFAULT false,
    payload_jsonb JSONB,
    collected_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (source_id, external_id, payload_hash)
);

CREATE TABLE games (
    id BIGSERIAL PRIMARY KEY,
    canonical_title VARCHAR(512) NOT NULL,
    slug VARCHAR(512) NOT NULL UNIQUE,
    release_year INTEGER,
    game_type VARCHAR(64) NOT NULL DEFAULT 'game',
    is_free BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE external_game_ids (
    id BIGSERIAL PRIMARY KEY,
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    source_id BIGINT NOT NULL REFERENCES data_sources(id),
    external_id VARCHAR(128) NOT NULL,
    url TEXT,
    checksum VARCHAR(128),
    last_seen_at TIMESTAMPTZ,
    UNIQUE (source_id, external_id)
);

CREATE TABLE game_titles (
    id BIGSERIAL PRIMARY KEY,
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    title VARCHAR(512) NOT NULL,
    title_type VARCHAR(64) NOT NULL,
    language_code VARCHAR(16),
    source_id BIGINT REFERENCES data_sources(id)
);

CREATE TABLE game_descriptions (
    id BIGSERIAL PRIMARY KEY,
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    description_type VARCHAR(64) NOT NULL,
    language_code VARCHAR(16),
    content TEXT NOT NULL,
    source_id BIGINT REFERENCES data_sources(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE game_release_dates (
    id BIGSERIAL PRIMARY KEY,
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    platform_name VARCHAR(128),
    region VARCHAR(64),
    release_date DATE,
    coming_soon BOOLEAN NOT NULL DEFAULT false,
    source_id BIGINT REFERENCES data_sources(id)
);

CREATE TABLE game_media_assets (
    id BIGSERIAL PRIMARY KEY,
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    asset_type VARCHAR(64) NOT NULL,
    url TEXT NOT NULL,
    width INTEGER,
    height INTEGER,
    source_id BIGINT REFERENCES data_sources(id)
);

CREATE TABLE game_relations (
    id BIGSERIAL PRIMARY KEY,
    source_game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    target_game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    relation_type VARCHAR(64) NOT NULL,
    source_id BIGINT REFERENCES data_sources(id),
    UNIQUE (source_game_id, target_game_id, relation_type)
);

CREATE TABLE genres (
    id BIGSERIAL PRIMARY KEY,
    normalized_name VARCHAR(128) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL
);

CREATE TABLE tags (
    id BIGSERIAL PRIMARY KEY,
    normalized_name VARCHAR(128) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL,
    source_id BIGINT REFERENCES data_sources(id)
);

CREATE TABLE themes (
    id BIGSERIAL PRIMARY KEY,
    normalized_name VARCHAR(128) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL
);

CREATE TABLE keywords (
    id BIGSERIAL PRIMARY KEY,
    normalized_name VARCHAR(128) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL
);

CREATE TABLE platforms (
    id BIGSERIAL PRIMARY KEY,
    normalized_name VARCHAR(128) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL
);

CREATE TABLE game_modes (
    id BIGSERIAL PRIMARY KEY,
    normalized_name VARCHAR(128) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL
);

CREATE TABLE player_perspectives (
    id BIGSERIAL PRIMARY KEY,
    normalized_name VARCHAR(128) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL
);

CREATE TABLE languages (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(16),
    normalized_name VARCHAR(128) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL
);

CREATE TABLE game_genres (
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    genre_id BIGINT NOT NULL REFERENCES genres(id) ON DELETE CASCADE,
    source_id BIGINT REFERENCES data_sources(id),
    PRIMARY KEY (game_id, genre_id)
);

CREATE TABLE game_tags (
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    tag_id BIGINT NOT NULL REFERENCES tags(id) ON DELETE CASCADE,
    confidence NUMERIC(5, 4),
    source_id BIGINT REFERENCES data_sources(id),
    PRIMARY KEY (game_id, tag_id)
);

CREATE TABLE game_platforms (
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    platform_id BIGINT NOT NULL REFERENCES platforms(id) ON DELETE CASCADE,
    source_id BIGINT REFERENCES data_sources(id),
    PRIMARY KEY (game_id, platform_id)
);

CREATE TABLE game_languages (
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    language_id BIGINT NOT NULL REFERENCES languages(id) ON DELETE CASCADE,
    interface_supported BOOLEAN NOT NULL DEFAULT true,
    audio_supported BOOLEAN NOT NULL DEFAULT false,
    subtitles_supported BOOLEAN NOT NULL DEFAULT false,
    source_id BIGINT REFERENCES data_sources(id),
    PRIMARY KEY (game_id, language_id)
);

CREATE TABLE companies (
    id BIGSERIAL PRIMARY KEY,
    normalized_name VARCHAR(256) NOT NULL UNIQUE,
    display_name VARCHAR(256) NOT NULL,
    country VARCHAR(64),
    source_id BIGINT REFERENCES data_sources(id)
);

CREATE TABLE game_companies (
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    company_id BIGINT NOT NULL REFERENCES companies(id) ON DELETE CASCADE,
    role VARCHAR(64) NOT NULL,
    source_id BIGINT REFERENCES data_sources(id),
    PRIMARY KEY (game_id, company_id, role)
);

CREATE TABLE engines (
    id BIGSERIAL PRIMARY KEY,
    normalized_name VARCHAR(256) NOT NULL UNIQUE,
    display_name VARCHAR(256) NOT NULL,
    source_id BIGINT REFERENCES data_sources(id)
);

CREATE TABLE game_engines (
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    engine_id BIGINT NOT NULL REFERENCES engines(id) ON DELETE CASCADE,
    source_id BIGINT REFERENCES data_sources(id),
    PRIMARY KEY (game_id, engine_id)
);

CREATE TABLE price_snapshots (
    id BIGSERIAL PRIMARY KEY,
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    store VARCHAR(64) NOT NULL,
    currency VARCHAR(16) NOT NULL,
    initial_price_minor INTEGER,
    final_price_minor INTEGER,
    discount_percent INTEGER NOT NULL DEFAULT 0,
    collected_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE review_snapshots (
    id BIGSERIAL PRIMARY KEY,
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    source_id BIGINT REFERENCES data_sources(id),
    total_reviews INTEGER,
    positive_reviews INTEGER,
    negative_reviews INTEGER,
    positive_ratio NUMERIC(6, 3),
    recent_positive_ratio NUMERIC(6, 3),
    collected_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE current_player_snapshots (
    id BIGSERIAL PRIMARY KEY,
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    player_count INTEGER NOT NULL,
    collected_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE popularity_rank_snapshots (
    id BIGSERIAL PRIMARY KEY,
    game_id BIGINT NOT NULL REFERENCES games(id) ON DELETE CASCADE,
    ranking_name VARCHAR(128) NOT NULL,
    rank INTEGER NOT NULL,
    collected_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE derived_metrics (
    id BIGSERIAL PRIMARY KEY,
    game_id BIGINT REFERENCES games(id) ON DELETE CASCADE,
    metric_name VARCHAR(128) NOT NULL,
    metric_value NUMERIC(12, 4) NOT NULL,
    metric_window VARCHAR(64),
    calculated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    inputs JSONB NOT NULL DEFAULT '{}'::jsonb
);

CREATE TABLE rag_documents (
    id BIGSERIAL PRIMARY KEY,
    game_id BIGINT REFERENCES games(id) ON DELETE CASCADE,
    document_type VARCHAR(64) NOT NULL,
    language_code VARCHAR(16) NOT NULL DEFAULT 'ko',
    title TEXT NOT NULL,
    content TEXT NOT NULL,
    source_hash VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE rag_chunks (
    id BIGSERIAL PRIMARY KEY,
    document_id BIGINT NOT NULL REFERENCES rag_documents(id) ON DELETE CASCADE,
    chunk_index INTEGER NOT NULL,
    content TEXT NOT NULL,
    token_count INTEGER,
    UNIQUE (document_id, chunk_index)
);

CREATE TABLE embeddings (
    id BIGSERIAL PRIMARY KEY,
    chunk_id BIGINT NOT NULL REFERENCES rag_chunks(id) ON DELETE CASCADE,
    model_name VARCHAR(128) NOT NULL,
    embedding REAL[],
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (chunk_id, model_name)
);

CREATE TABLE ingestion_candidates (
    id BIGSERIAL PRIMARY KEY,
    steam_appid BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    source VARCHAR(64) NOT NULL DEFAULT 'manual',
    priority INTEGER NOT NULL DEFAULT 100,
    error_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at TIMESTAMPTZ
);

CREATE INDEX idx_external_game_ids_game ON external_game_ids(game_id);
CREATE INDEX idx_raw_payloads_external ON raw_payloads(source_id, external_id, collected_at DESC);
CREATE INDEX idx_price_snapshots_game_time ON price_snapshots(game_id, collected_at DESC);
CREATE INDEX idx_review_snapshots_game_time ON review_snapshots(game_id, collected_at DESC);
CREATE INDEX idx_player_snapshots_game_time ON current_player_snapshots(game_id, collected_at DESC);
CREATE INDEX idx_derived_metrics_game_name_time ON derived_metrics(game_id, metric_name, calculated_at DESC);
CREATE INDEX idx_ingestion_candidates_status ON ingestion_candidates(status, priority, created_at);
