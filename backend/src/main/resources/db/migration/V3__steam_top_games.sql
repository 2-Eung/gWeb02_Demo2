CREATE TABLE steam_chart_snapshots (
    id BIGSERIAL PRIMARY KEY,
    source_id BIGINT REFERENCES data_sources(id),
    ranking_name VARCHAR(128) NOT NULL,
    observed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    top_n INTEGER NOT NULL,
    list_hash VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'CHANGED',
    message TEXT
);

CREATE TABLE steam_chart_entries (
    id BIGSERIAL PRIMARY KEY,
    snapshot_id BIGINT NOT NULL REFERENCES steam_chart_snapshots(id) ON DELETE CASCADE,
    steam_appid BIGINT NOT NULL,
    game_id BIGINT REFERENCES games(id) ON DELETE SET NULL,
    rank INTEGER NOT NULL,
    title VARCHAR(512),
    current_players INTEGER,
    peak_players INTEGER,
    header_image TEXT,
    store_url TEXT,
    collected_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (snapshot_id, steam_appid)
);

CREATE INDEX idx_steam_chart_snapshots_latest ON steam_chart_snapshots(ranking_name, observed_at DESC);
CREATE INDEX idx_steam_chart_entries_snapshot_rank ON steam_chart_entries(snapshot_id, rank);
CREATE INDEX idx_steam_chart_entries_appid_time ON steam_chart_entries(steam_appid, collected_at DESC);
