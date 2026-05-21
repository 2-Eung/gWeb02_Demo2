INSERT INTO data_sources (code, display_name, source_type, official_documentation_url, risk_level)
VALUES
    ('steam', 'Steam', 'store_api', 'https://partner.steamgames.com/doc/webapi_overview', 'normal'),
    ('igdb', 'IGDB', 'metadata_api', 'https://api-docs.igdb.com/', 'normal'),
    ('derived_metrics', 'Derived Metrics', 'internal', NULL, 'normal')
ON CONFLICT (code) DO NOTHING;

INSERT INTO games (canonical_title, slug, release_year, game_type, is_free)
VALUES
    ('ELDEN RING', 'elden-ring', 2022, 'game', false),
    ('Baldur''s Gate 3', 'baldurs-gate-3', 2023, 'game', false),
    ('Counter-Strike 2', 'counter-strike-2', 2023, 'game', true)
ON CONFLICT (slug) DO NOTHING;

INSERT INTO external_game_ids (game_id, source_id, external_id, url, last_seen_at)
SELECT g.id, ds.id, v.external_id, v.url, now()
FROM (
    VALUES
        ('elden-ring', 'steam', '1245620', 'https://store.steampowered.com/app/1245620'),
        ('elden-ring', 'igdb', '119133', 'https://www.igdb.com/games/elden-ring'),
        ('baldurs-gate-3', 'steam', '1086940', 'https://store.steampowered.com/app/1086940'),
        ('baldurs-gate-3', 'igdb', '119171', 'https://www.igdb.com/games/baldurs-gate-3'),
        ('counter-strike-2', 'steam', '730', 'https://store.steampowered.com/app/730'),
        ('counter-strike-2', 'igdb', '637', 'https://www.igdb.com/games/counter-strike-2')
) AS v(slug, source_code, external_id, url)
JOIN games g ON g.slug = v.slug
JOIN data_sources ds ON ds.code = v.source_code
ON CONFLICT (source_id, external_id) DO NOTHING;

INSERT INTO game_descriptions (game_id, description_type, language_code, content, source_id)
SELECT g.id, 'short', 'ko', v.content, ds.id
FROM (
    VALUES
        ('elden-ring', '본격적인 다크 판타지 세계를 무대로 한 액션 RPG입니다.'),
        ('baldurs-gate-3', '파티 기반 선택과 전술 전투가 강한 CRPG입니다.'),
        ('counter-strike-2', '경쟁전 중심의 팀 기반 전술 FPS입니다.')
) AS v(slug, content)
JOIN games g ON g.slug = v.slug
JOIN data_sources ds ON ds.code = 'steam'
WHERE NOT EXISTS (
    SELECT 1 FROM game_descriptions gd
    WHERE gd.game_id = g.id AND gd.description_type = 'short' AND gd.language_code = 'ko'
);

INSERT INTO game_media_assets (game_id, asset_type, url, source_id)
SELECT g.id, 'header', v.url, ds.id
FROM (
    VALUES
        ('elden-ring', 'https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1245620/header.jpg'),
        ('baldurs-gate-3', 'https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1086940/header.jpg'),
        ('counter-strike-2', 'https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/730/header.jpg')
) AS v(slug, url)
JOIN games g ON g.slug = v.slug
JOIN data_sources ds ON ds.code = 'steam'
WHERE NOT EXISTS (
    SELECT 1 FROM game_media_assets gm
    WHERE gm.game_id = g.id AND gm.asset_type = 'header'
);

INSERT INTO genres (normalized_name, display_name)
VALUES
    ('action', 'Action'),
    ('rpg', 'RPG'),
    ('strategy', 'Strategy')
ON CONFLICT (normalized_name) DO NOTHING;

INSERT INTO tags (normalized_name, display_name, source_id)
SELECT v.normalized_name, v.display_name, ds.id
FROM (
    VALUES
        ('open-world', 'Open World'),
        ('souls-like', 'Souls-like'),
        ('fantasy', 'Fantasy'),
        ('co-op', 'Co-op'),
        ('crpg', 'CRPG'),
        ('turn-based', 'Turn-Based'),
        ('story-rich', 'Story Rich'),
        ('fps', 'FPS'),
        ('competitive', 'Competitive'),
        ('multiplayer', 'Multiplayer'),
        ('esports', 'Esports')
) AS v(normalized_name, display_name)
CROSS JOIN data_sources ds
WHERE ds.code = 'steam'
ON CONFLICT (normalized_name) DO NOTHING;

INSERT INTO platforms (normalized_name, display_name)
VALUES
    ('windows', 'Windows'),
    ('macos', 'macOS'),
    ('linux', 'Linux'),
    ('playstation', 'PlayStation'),
    ('xbox', 'Xbox')
ON CONFLICT (normalized_name) DO NOTHING;

INSERT INTO game_genres (game_id, genre_id)
SELECT g.id, ge.id
FROM (
    VALUES
        ('elden-ring', 'action'),
        ('elden-ring', 'rpg'),
        ('baldurs-gate-3', 'rpg'),
        ('baldurs-gate-3', 'strategy'),
        ('counter-strike-2', 'action')
) AS v(slug, genre_name)
JOIN games g ON g.slug = v.slug
JOIN genres ge ON ge.normalized_name = v.genre_name
ON CONFLICT (game_id, genre_id) DO NOTHING;

INSERT INTO game_tags (game_id, tag_id)
SELECT g.id, t.id
FROM (
    VALUES
        ('elden-ring', 'open-world'),
        ('elden-ring', 'souls-like'),
        ('elden-ring', 'fantasy'),
        ('elden-ring', 'co-op'),
        ('baldurs-gate-3', 'crpg'),
        ('baldurs-gate-3', 'turn-based'),
        ('baldurs-gate-3', 'co-op'),
        ('baldurs-gate-3', 'story-rich'),
        ('counter-strike-2', 'fps'),
        ('counter-strike-2', 'competitive'),
        ('counter-strike-2', 'multiplayer'),
        ('counter-strike-2', 'esports')
) AS v(slug, tag_name)
JOIN games g ON g.slug = v.slug
JOIN tags t ON t.normalized_name = v.tag_name
ON CONFLICT (game_id, tag_id) DO NOTHING;

INSERT INTO game_platforms (game_id, platform_id)
SELECT g.id, p.id
FROM (
    VALUES
        ('elden-ring', 'windows'),
        ('elden-ring', 'playstation'),
        ('elden-ring', 'xbox'),
        ('baldurs-gate-3', 'windows'),
        ('baldurs-gate-3', 'macos'),
        ('baldurs-gate-3', 'playstation'),
        ('baldurs-gate-3', 'xbox'),
        ('counter-strike-2', 'windows'),
        ('counter-strike-2', 'linux')
) AS v(slug, platform_name)
JOIN games g ON g.slug = v.slug
JOIN platforms p ON p.normalized_name = v.platform_name
ON CONFLICT (game_id, platform_id) DO NOTHING;

INSERT INTO price_snapshots (game_id, store, currency, initial_price_minor, final_price_minor, discount_percent, collected_at)
SELECT g.id, 'steam', 'KRW', v.price_minor, v.price_minor, 0, now()
FROM (
    VALUES
        ('elden-ring', 6480000),
        ('baldurs-gate-3', 6600000),
        ('counter-strike-2', 0)
) AS v(slug, price_minor)
JOIN games g ON g.slug = v.slug
WHERE NOT EXISTS (
    SELECT 1 FROM price_snapshots ps
    WHERE ps.game_id = g.id AND ps.store = 'steam'
);

INSERT INTO current_player_snapshots (game_id, player_count, collected_at)
SELECT g.id, v.player_count, now()
FROM (
    VALUES
        ('elden-ring', 528000),
        ('baldurs-gate-3', 286000),
        ('counter-strike-2', 1210000)
) AS v(slug, player_count)
JOIN games g ON g.slug = v.slug
WHERE NOT EXISTS (
    SELECT 1 FROM current_player_snapshots cps
    WHERE cps.game_id = g.id
);

INSERT INTO derived_metrics (game_id, metric_name, metric_value, metric_window, inputs)
SELECT g.id, v.metric_name, v.metric_value, 'latest', '{}'::jsonb
FROM (
    VALUES
        ('elden-ring', 'popularity_score', 92.0),
        ('elden-ring', 'satisfaction_score', 93.0),
        ('baldurs-gate-3', 'popularity_score', 89.0),
        ('baldurs-gate-3', 'satisfaction_score', 95.0),
        ('counter-strike-2', 'popularity_score', 96.0),
        ('counter-strike-2', 'satisfaction_score', 81.0)
) AS v(slug, metric_name, metric_value)
JOIN games g ON g.slug = v.slug
WHERE NOT EXISTS (
    SELECT 1 FROM derived_metrics dm
    WHERE dm.game_id = g.id AND dm.metric_name = v.metric_name
);
