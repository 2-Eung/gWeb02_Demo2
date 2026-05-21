import type {
  ChatResponse,
  ApiRequestLog,
  GameDetail,
  GameRelations,
  GameSummary,
  IngestionCandidate,
  IngestionRun,
  MetricPoint,
  RagPipelineStatus,
  RagDocumentSummary,
  SteamTopGamesResponse,
  TrendResponse,
} from '../lib/types';

export const sampleGames: GameSummary[] = [
  {
    id: 1,
    steamAppid: 1245620,
    igdbId: 119133,
    name: 'ELDEN RING',
    shortDescription: '본격적인 다크 판타지 세계를 무대로 한 액션 RPG입니다.',
    headerImage: 'https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1245620/header.jpg',
    genres: ['Action', 'RPG'],
    tags: ['Open World', 'Souls-like', 'Fantasy', 'Co-op'],
    platforms: ['Windows', 'PlayStation', 'Xbox'],
    releaseYear: 2022,
    free: false,
    priceBand: 'premium',
    popularityScore: 92,
    satisfactionScore: 93,
    currentPriceKrw: 64800,
    discountPercent: 0,
    trend30d: 'up',
  },
  {
    id: 2,
    steamAppid: 1086940,
    igdbId: 119171,
    name: "Baldur's Gate 3",
    shortDescription: '파티 기반 선택과 전술 전투가 강한 CRPG입니다.',
    headerImage: 'https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/1086940/header.jpg',
    genres: ['RPG', 'Strategy'],
    tags: ['CRPG', 'Turn-Based', 'Co-op', 'Story Rich'],
    platforms: ['Windows', 'macOS', 'PlayStation', 'Xbox'],
    releaseYear: 2023,
    free: false,
    priceBand: 'premium',
    popularityScore: 89,
    satisfactionScore: 95,
    currentPriceKrw: 66000,
    discountPercent: 0,
    trend30d: 'stable',
  },
  {
    id: 3,
    steamAppid: 730,
    igdbId: 637,
    name: 'Counter-Strike 2',
    shortDescription: '경쟁전 중심의 팀 기반 전술 FPS입니다.',
    headerImage: 'https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/730/header.jpg',
    genres: ['Action'],
    tags: ['FPS', 'Competitive', 'Multiplayer', 'Esports'],
    platforms: ['Windows', 'Linux'],
    releaseYear: 2023,
    free: true,
    priceBand: 'free',
    popularityScore: 96,
    satisfactionScore: 81,
    currentPriceKrw: 0,
    discountPercent: 0,
    trend30d: 'up',
  },
];

export const sampleDetail: GameDetail = {
  game: sampleGames[0],
  normalizedDescription:
    'Steam appdetails와 IGDB summary를 정규화해 만든 설명 요약입니다. 가격, 리뷰, 플레이어 수, 관계 그래프가 함께 연결됩니다.',
  developers: ['FromSoftware, Inc.'],
  publishers: ['FromSoftware, Inc.', 'Bandai Namco Entertainment'],
  engines: ['Proprietary engine'],
  languages: ['한국어', '영어', '일본어', '중국어 간체'],
  requirements: [
    {
      tier: 'minimum',
      os: 'Windows 10',
      cpu: 'Intel Core i5-8400 / Ryzen 3 3300X',
      memory: '12 GB RAM',
      gpu: 'GTX 1060 3GB / RX 580 4GB',
      storage: '60 GB',
    },
    {
      tier: 'recommended',
      os: 'Windows 10/11',
      cpu: 'Intel Core i7-8700K / Ryzen 5 3600X',
      memory: '16 GB RAM',
      gpu: 'GTX 1070 8GB / RX Vega 56 8GB',
      storage: '60 GB',
    },
  ],
  sources: ['Steam', 'IGDB'],
};

export const sampleMetrics: MetricPoint[] = [
  { date: '2026-05-12', popularityScore: 82, satisfactionScore: 91, currentPlayers: 422000, discountPercent: 0 },
  { date: '2026-05-13', popularityScore: 84, satisfactionScore: 91, currentPlayers: 438000, discountPercent: 0 },
  { date: '2026-05-14', popularityScore: 86, satisfactionScore: 92, currentPlayers: 455000, discountPercent: 0 },
  { date: '2026-05-15', popularityScore: 88, satisfactionScore: 92, currentPlayers: 471000, discountPercent: 0 },
  { date: '2026-05-16', popularityScore: 89, satisfactionScore: 92, currentPlayers: 486000, discountPercent: 0 },
  { date: '2026-05-17', popularityScore: 91, satisfactionScore: 93, currentPlayers: 510000, discountPercent: 0 },
  { date: '2026-05-18', popularityScore: 92, satisfactionScore: 93, currentPlayers: 528000, discountPercent: 0 },
];

export const sampleRelations: GameRelations = {
  nodes: [
    { id: 'game-1', label: 'ELDEN RING', type: 'Game' },
    { id: 'tag-Open World', label: 'Open World', type: 'Tag' },
    { id: 'tag-Souls-like', label: 'Souls-like', type: 'Tag' },
    { id: 'genre-Action', label: 'Action', type: 'Genre' },
    { id: 'genre-RPG', label: 'RPG', type: 'Genre' },
    { id: 'company-fromsoftware', label: 'FromSoftware', type: 'Company' },
  ],
  edges: [
    { source: 'game-1', target: 'tag-Open World', type: 'HAS_TAG' },
    { source: 'game-1', target: 'tag-Souls-like', type: 'HAS_TAG' },
    { source: 'game-1', target: 'genre-Action', type: 'HAS_GENRE' },
    { source: 'game-1', target: 'genre-RPG', type: 'HAS_GENRE' },
    { source: 'game-1', target: 'company-fromsoftware', type: 'DEVELOPED_BY' },
  ],
};

export const sampleTrends: TrendResponse = {
  tags: [
    { name: 'Open World', gameCount: 31, averageSatisfaction: 87.2, direction: 'up' },
    { name: 'Co-op', gameCount: 24, averageSatisfaction: 82.6, direction: 'up' },
    { name: 'Souls-like', gameCount: 18, averageSatisfaction: 90.1, direction: 'stable' },
    { name: 'Survival Craft', gameCount: 29, averageSatisfaction: 78.4, direction: 'up' },
  ],
  genres: [
    { name: 'RPG', gameCount: 38, averageSatisfaction: 85.8, direction: 'up' },
    { name: 'Strategy', gameCount: 22, averageSatisfaction: 81.2, direction: 'stable' },
    { name: 'Action', gameCount: 51, averageSatisfaction: 79.4, direction: 'stable' },
  ],
  engines: [
    { name: 'Unreal Engine', gameCount: 43, averageSatisfaction: 81.4, direction: 'up' },
    { name: 'Unity', gameCount: 38, averageSatisfaction: 76.8, direction: 'stable' },
    { name: 'Proprietary', gameCount: 21, averageSatisfaction: 88.3, direction: 'stable' },
  ],
  platforms: [
    { name: 'Windows', gameCount: 92, averageSatisfaction: 82.1, direction: 'stable' },
    { name: 'Steam Deck', gameCount: 18, averageSatisfaction: 84.3, direction: 'up' },
    { name: 'macOS', gameCount: 12, averageSatisfaction: 78.4, direction: 'stable' },
  ],
  companies: [
    { name: 'Valve', gameCount: 4, averageSatisfaction: 82.1, direction: 'stable' },
    { name: 'FromSoftware', gameCount: 2, averageSatisfaction: 91.4, direction: 'up' },
  ],
  calculatedAt: new Date().toISOString(),
};

export const sampleSteamTopGames: SteamTopGamesResponse = {
  snapshotId: null,
  observedAt: new Date().toISOString(),
  status: 'DEMO',
  message: '아직 Steam 상위 접속자 스냅샷이 없어 샘플 데이터를 표시합니다.',
  entries: [
    {
      rank: 1,
      steamAppid: 730,
      gameId: 3,
      title: 'Counter-Strike 2',
      headerImage: sampleGames[2].headerImage,
      currentPlayers: 1210000,
      peakPlayers: 1510000,
      storeUrl: 'https://store.steampowered.com/app/730',
      collectedAt: new Date().toISOString(),
      tracked: true,
      candidateStatus: null,
    },
    {
      rank: 2,
      steamAppid: 570,
      gameId: null,
      title: 'Dota 2',
      headerImage: 'https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/570/header.jpg',
      currentPlayers: 690000,
      peakPlayers: 980000,
      storeUrl: 'https://store.steampowered.com/app/570',
      collectedAt: new Date().toISOString(),
      tracked: false,
      candidateStatus: 'PENDING',
    },
    {
      rank: 3,
      steamAppid: 1245620,
      gameId: 1,
      title: 'ELDEN RING',
      headerImage: sampleGames[0].headerImage,
      currentPlayers: 528000,
      peakPlayers: 953000,
      storeUrl: 'https://store.steampowered.com/app/1245620',
      collectedAt: new Date().toISOString(),
      tracked: true,
      candidateStatus: null,
    },
  ],
};

export const sampleChatResponse: ChatResponse = {
  id: 'demo-chat',
  question: '엘든 링과 비슷한 한국어 지원 게임 추천해줘',
  answer:
    '현재 샘플 데이터 기준으로는 ELDEN RING이 액션 RPG, 오픈월드, 높은 만족도 조합에서 가장 강한 기준점입니다. 실제 수집기를 연결하면 같은 태그와 언어 지원 관계를 Neo4j에서 확장하고, PostgreSQL 지표로 정렬합니다.',
  evidence: [
    {
      source: 'Steam',
      dataset: 'review_snapshots',
      summary: '긍정 리뷰 비율과 리뷰 수를 만족도 보정에 사용했습니다.',
      collectedAt: new Date().toISOString(),
    },
    {
      source: 'IGDB',
      dataset: 'games.summary',
      summary: '장르, 유사 게임, 플랫폼 관계를 후보 확장에 사용했습니다.',
      collectedAt: new Date().toISOString(),
    },
  ],
  relatedGameIds: [1, 2, 3],
};

export const sampleCandidates: IngestionCandidate[] = [
  {
    id: 1,
    appid: 1245620,
    status: 'PENDING',
    source: 'manual',
    errorMessage: null,
    createdAt: new Date().toISOString(),
    processedAt: null,
  },
];

export const sampleRuns: IngestionRun[] = [];

export const sampleRagStatus: RagPipelineStatus = {
  gameCount: 0,
  gamesWithDocuments: 0,
  documentCount: 0,
  chunkCount: 0,
  embeddingCount: 0,
  missingEmbeddingCount: 0,
  latestDocumentAt: null,
  latestEmbeddingAt: null,
  models: [],
};

export const sampleApiLogs: ApiRequestLog[] = [];

export const sampleRagDocuments: RagDocumentSummary[] = [];
