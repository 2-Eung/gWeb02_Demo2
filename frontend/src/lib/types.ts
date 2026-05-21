export interface GameSummary {
  id: number;
  steamAppid: number | null;
  igdbId: number | null;
  name: string;
  shortDescription: string;
  headerImage: string;
  genres: string[];
  tags: string[];
  platforms: string[];
  releaseYear: number;
  free: boolean;
  priceBand: string;
  popularityScore: number;
  satisfactionScore: number;
  currentPriceKrw: number;
  discountPercent: number;
  trend30d: string;
}

export interface GameDetail {
  game: GameSummary;
  normalizedDescription: string;
  developers: string[];
  publishers: string[];
  engines: string[];
  languages: string[];
  requirements: Requirement[];
  sources: string[];
}

export interface Requirement {
  tier: string;
  os: string;
  cpu: string;
  memory: string;
  gpu: string;
  storage: string;
}

export interface MetricPoint {
  date: string;
  popularityScore: number;
  satisfactionScore: number;
  currentPlayers: number;
  discountPercent: number;
}

export interface RelationNode {
  id: string;
  label: string;
  type: string;
}

export interface RelationEdge {
  source: string;
  target: string;
  type: string;
}

export interface GameRelations {
  nodes: RelationNode[];
  edges: RelationEdge[];
}

export interface TrendItem {
  name: string;
  gameCount: number;
  averageSatisfaction: number;
  direction: string;
}

export interface TrendResponse {
  tags: TrendItem[];
  genres: TrendItem[];
  engines: TrendItem[];
  platforms: TrendItem[];
  companies: TrendItem[];
  calculatedAt: string;
}

export interface SteamTopGamesResponse {
  snapshotId: number | null;
  observedAt: string | null;
  status: string;
  message: string;
  entries: SteamTopGameEntry[];
}

export interface SteamTopGameEntry {
  rank: number;
  steamAppid: number;
  gameId: number | null;
  title: string;
  headerImage: string;
  currentPlayers: number | null;
  peakPlayers: number | null;
  storeUrl: string;
  collectedAt: string;
  tracked: boolean;
  candidateStatus: string | null;
}

export interface ChatResponse {
  id: string;
  question: string;
  answer: string;
  evidence: Evidence[];
  relatedGameIds: number[];
}

export interface Evidence {
  source: string;
  dataset: string;
  summary: string;
  collectedAt: string;
}

export interface IngestionCandidate {
  id: number;
  appid: number;
  status: string;
  source: string;
  errorMessage: string | null;
  createdAt: string;
  processedAt: string | null;
}

export interface IngestionRun {
  id: number;
  status: string;
  requestedCount: number;
  successCount: number;
  failureCount: number;
  startedAt: string;
  finishedAt: string | null;
  message: string;
}

export interface RagPipelineStatus {
  gameCount: number;
  gamesWithDocuments: number;
  documentCount: number;
  chunkCount: number;
  embeddingCount: number;
  missingEmbeddingCount: number;
  latestDocumentAt: string | null;
  latestEmbeddingAt: string | null;
  models: EmbeddingModelStatus[];
}

export interface EmbeddingModelStatus {
  modelName: string;
  embeddingCount: number;
  dimension: number | null;
  latestCreatedAt: string | null;
}

export interface ApiRequestLog {
  id: number;
  source: string;
  endpoint: string;
  statusCode: number | null;
  errorMessage: string | null;
  requestedAt: string;
  durationMs: number | null;
}

export interface ManualMatchRequest {
  gameId: number;
  source: string;
  externalId: string;
  url: string;
  checksum: string;
}

export interface ExternalGameIdMatch {
  id: number;
  gameId: number;
  source: string;
  externalId: string;
  url: string | null;
  checksum: string | null;
  lastSeenAt: string | null;
}

export interface AdminOperationResult {
  success: boolean;
  message: string;
}

export interface RagDocumentSummary {
  id: number;
  documentType: string;
  title: string;
  excerpt: string;
  chunkCount: number;
  embeddingCount: number;
  createdAt: string;
}
