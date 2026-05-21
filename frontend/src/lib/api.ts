import {
  sampleApiLogs,
  sampleCandidates,
  sampleChatResponse,
  sampleDetail,
  sampleGames,
  sampleMetrics,
  sampleRagDocuments,
  sampleRagStatus,
  sampleRelations,
  sampleRuns,
  sampleSteamTopGames,
  sampleTrends,
} from '../data/sampleData';
import type {
  AdminOperationResult,
  ApiRequestLog,
  ExternalGameIdMatch,
  ChatResponse,
  GameDetail,
  GameRelations,
  GameSummary,
  IngestionCandidate,
  IngestionRun,
  ManualMatchRequest,
  MetricPoint,
  RagDocumentSummary,
  RagPipelineStatus,
  SteamTopGamesResponse,
  TrendResponse,
} from './types';

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080';

export interface GameSearchFilters {
  query?: string;
  tag?: string;
  genre?: string;
  platform?: string;
  free?: string;
  discounted?: string;
  minSatisfaction?: string;
  engine?: string;
  company?: string;
}

async function fetchJson<T>(path: string, fallback: T, init?: RequestInit): Promise<T> {
  try {
    const response = await fetch(`${API_BASE_URL}/api${path}`, {
      headers: {
        'Content-Type': 'application/json',
      },
      ...init,
    });

    if (!response.ok) {
      throw new Error(`${response.status} ${response.statusText}`);
    }

    return (await response.json()) as T;
  } catch {
    return fallback;
  }
}

async function mutateJson<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`${API_BASE_URL}/api${path}`, {
    headers: {
      'Content-Type': 'application/json',
    },
    ...init,
  });

  if (!response.ok) {
    const message = await response.text();
    throw new Error(message || `${response.status} ${response.statusText}`);
  }

  return (await response.json()) as T;
}

export const api = {
  games: (filters: GameSearchFilters = {}): Promise<GameSummary[]> => {
    const params = new URLSearchParams();
    if (filters.query) {
      params.set('q', filters.query);
    }
    if (filters.tag) {
      params.set('tag', filters.tag);
    }
    if (filters.genre) {
      params.set('genre', filters.genre);
    }
    if (filters.platform) {
      params.set('platform', filters.platform);
    }
    if (filters.free) {
      params.set('free', filters.free);
    }
    if (filters.discounted) {
      params.set('discounted', filters.discounted);
    }
    if (filters.minSatisfaction) {
      params.set('minSatisfaction', filters.minSatisfaction);
    }
    if (filters.engine) {
      params.set('engine', filters.engine);
    }
    if (filters.company) {
      params.set('company', filters.company);
    }
    return fetchJson(`/games?${params.toString()}`, sampleGames);
  },
  popular: (): Promise<GameSummary[]> => fetchJson('/rankings/popular', sampleGames),
  satisfaction: (): Promise<GameSummary[]> => fetchJson('/rankings/satisfaction', sampleGames),
  steamTopGames: (): Promise<SteamTopGamesResponse> => fetchJson('/rankings/steam-top-games', sampleSteamTopGames),
  detail: (id: number): Promise<GameDetail> => fetchJson(`/games/${id}`, sampleDetail),
  metrics: (id: number): Promise<MetricPoint[]> => fetchJson(`/games/${id}/metrics`, sampleMetrics),
  relations: (id: number): Promise<GameRelations> => fetchJson(`/games/${id}/relations`, sampleRelations),
  recommendations: (id: number): Promise<GameSummary[]> => fetchJson(`/games/${id}/recommendations`, sampleGames),
  ragDocuments: (id: number): Promise<RagDocumentSummary[]> => fetchJson(`/games/${id}/rag-documents`, sampleRagDocuments),
  trends: (): Promise<TrendResponse> => fetchJson('/trends', sampleTrends),
  chat: (question: string, audience: string): Promise<ChatResponse> =>
    mutateJson('/chat', {
      method: 'POST',
      body: JSON.stringify({ question, audience }),
    }),
  candidates: (): Promise<IngestionCandidate[]> => fetchJson('/admin/ingestion/candidates', sampleCandidates),
  addCandidates: (appids: number[]): Promise<IngestionCandidate[]> =>
    mutateJson('/admin/ingestion/candidates', {
      method: 'POST',
      body: JSON.stringify({ appids, source: 'manual' }),
    }),
  runIngestion: (): Promise<IngestionRun> =>
    mutateJson('/admin/ingestion/run', { method: 'POST' }),
  collectSteamTopGames: (): Promise<AdminOperationResult> =>
    mutateJson('/admin/ingestion/steam-top-games/collect', { method: 'POST' }),
  runs: (): Promise<IngestionRun[]> => fetchJson('/admin/ingestion/runs', sampleRuns),
  ragStatus: (): Promise<RagPipelineStatus> => fetchJson('/admin/ingestion/rag-status', sampleRagStatus),
  retryCandidate: (id: number): Promise<IngestionCandidate> =>
    mutateJson(`/admin/ingestion/candidates/${id}/retry`, { method: 'POST' }),
  manualMatch: (request: ManualMatchRequest): Promise<ExternalGameIdMatch> =>
    mutateJson('/admin/ingestion/matches', {
      method: 'POST',
      body: JSON.stringify(request),
    }),
  recalculateMetrics: (gameId: number): Promise<AdminOperationResult> =>
    mutateJson(`/admin/ingestion/games/${gameId}/metrics/recalculate`, { method: 'POST' }),
  syncGraph: (gameId: number): Promise<AdminOperationResult> =>
    mutateJson(`/admin/ingestion/games/${gameId}/graph/sync`, { method: 'POST' }),
  apiLogs: (): Promise<ApiRequestLog[]> => fetchJson('/admin/ingestion/api-logs', sampleApiLogs),
};
