import { FormEvent, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ColumnDef,
  flexRender,
  getCoreRowModel,
  useReactTable,
} from '@tanstack/react-table';
import {
  Activity,
  AlertTriangle,
  BarChart3,
  Bot,
  CheckCircle2,
  Clock,
  Database,
  Gamepad2,
  Layers3,
  Loader2,
  Play,
  Plus,
  RotateCcw,
  Search,
  Sparkles,
  TrendingUp,
  XCircle,
} from 'lucide-react';
import {
  Area,
  AreaChart,
  Bar,
  BarChart,
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { RelationGraph } from './components/RelationGraph';
import { api } from './lib/api';
import type { GameSummary, IngestionCandidate, SteamTopGameEntry } from './lib/types';

type View = 'dashboard' | 'games' | 'detail' | 'developer' | 'chat' | 'admin';

const navItems: { id: View; label: string; icon: typeof Activity }[] = [
  { id: 'dashboard', label: 'Dashboard', icon: Activity },
  { id: 'games', label: 'Games', icon: Gamepad2 },
  { id: 'detail', label: 'Detail', icon: Layers3 },
  { id: 'developer', label: 'Developer', icon: BarChart3 },
  { id: 'chat', label: 'Chat', icon: Bot },
  { id: 'admin', label: 'Ingestion', icon: Database },
];

function formatKrw(value: number) {
  if (value === 0) {
    return 'Free';
  }

  return new Intl.NumberFormat('ko-KR', {
    style: 'currency',
    currency: 'KRW',
    maximumFractionDigits: 0,
  }).format(value);
}

function formatDateTime(value: string | null | undefined) {
  if (!value) {
    return '없음';
  }
  return new Date(value).toLocaleString('ko-KR');
}

function formatCount(value: number | null | undefined) {
  if (value == null) {
    return '-';
  }
  return new Intl.NumberFormat('ko-KR').format(value);
}

function App() {
  const queryClient = useQueryClient();
  const [view, setView] = useState<View>('dashboard');
  const [selectedGameId, setSelectedGameId] = useState(1);
  const [search, setSearch] = useState('');
  const [tagFilter, setTagFilter] = useState('');
  const [genreFilter, setGenreFilter] = useState('');
  const [platformFilter, setPlatformFilter] = useState('');
  const [freeFilter, setFreeFilter] = useState('');
  const [discountedFilter, setDiscountedFilter] = useState('');
  const [minSatisfactionFilter, setMinSatisfactionFilter] = useState('');
  const [engineFilter, setEngineFilter] = useState('');
  const [companyFilter, setCompanyFilter] = useState('');
  const [question, setQuestion] = useState('Dota 2의 만족도가 높은 이유를 데이터로 설명해줘');
  const [appidInput, setAppidInput] = useState('1245620\n1086940\n730');
  const [matchGameIdInput, setMatchGameIdInput] = useState('5');
  const [matchSourceInput, setMatchSourceInput] = useState('igdb');
  const [matchExternalIdInput, setMatchExternalIdInput] = useState('119133');
  const [matchUrlInput, setMatchUrlInput] = useState('https://www.igdb.com/games/dota-2');
  const [operationGameIdInput, setOperationGameIdInput] = useState('5');
  const adminRefetchInterval = view === 'admin' ? 3000 : false;

  const gamesQuery = useQuery({
    queryKey: ['games', search, tagFilter, genreFilter, platformFilter, freeFilter, discountedFilter, minSatisfactionFilter, engineFilter, companyFilter],
    queryFn: () => api.games({
      query: search,
      tag: tagFilter,
      genre: genreFilter,
      platform: platformFilter,
      free: freeFilter,
      discounted: discountedFilter,
      minSatisfaction: minSatisfactionFilter,
      engine: engineFilter,
      company: companyFilter,
    }),
  });
  const popularQuery = useQuery({ queryKey: ['popular'], queryFn: api.popular });
  const satisfactionQuery = useQuery({ queryKey: ['satisfaction'], queryFn: api.satisfaction });
  const detailQuery = useQuery({ queryKey: ['detail', selectedGameId], queryFn: () => api.detail(selectedGameId) });
  const metricsQuery = useQuery({ queryKey: ['metrics', selectedGameId], queryFn: () => api.metrics(selectedGameId) });
  const relationsQuery = useQuery({ queryKey: ['relations', selectedGameId], queryFn: () => api.relations(selectedGameId) });
  const recommendationsQuery = useQuery({ queryKey: ['recommendations', selectedGameId], queryFn: () => api.recommendations(selectedGameId) });
  const ragDocumentsQuery = useQuery({ queryKey: ['rag-documents', selectedGameId], queryFn: () => api.ragDocuments(selectedGameId) });
  const trendsQuery = useQuery({ queryKey: ['trends'], queryFn: api.trends });
  const candidatesQuery = useQuery({ queryKey: ['candidates'], queryFn: api.candidates, refetchInterval: adminRefetchInterval });
  const runsQuery = useQuery({ queryKey: ['runs'], queryFn: api.runs, refetchInterval: adminRefetchInterval });
  const ragStatusQuery = useQuery({ queryKey: ['rag-status'], queryFn: api.ragStatus, refetchInterval: adminRefetchInterval });
  const apiLogsQuery = useQuery({ queryKey: ['api-logs'], queryFn: api.apiLogs, refetchInterval: adminRefetchInterval });
  const steamTopGamesQuery = useQuery({
    queryKey: ['steam-top-games'],
    queryFn: api.steamTopGames,
    refetchInterval: view === 'admin' || view === 'dashboard' ? 3000 : false,
  });

  const chatMutation = useMutation({
    mutationFn: () => api.chat(question, 'mixed'),
  });

  const addCandidatesMutation = useMutation({
    mutationFn: (appids: number[]) => api.addCandidates(appids),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['candidates'] });
      queryClient.invalidateQueries({ queryKey: ['runs'] });
    },
  });

  const retryCandidateMutation = useMutation({
    mutationFn: (id: number) => api.retryCandidate(id),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['candidates'] }),
  });

  const runMutation = useMutation({
    mutationFn: api.runIngestion,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['candidates'] });
      queryClient.invalidateQueries({ queryKey: ['runs'] });
      queryClient.invalidateQueries({ queryKey: ['rag-status'] });
      queryClient.invalidateQueries({ queryKey: ['api-logs'] });
      queryClient.invalidateQueries({ queryKey: ['games'] });
      queryClient.invalidateQueries({ queryKey: ['popular'] });
      queryClient.invalidateQueries({ queryKey: ['satisfaction'] });
    },
  });

  const collectSteamTopGamesMutation = useMutation({
    mutationFn: api.collectSteamTopGames,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['steam-top-games'] });
      queryClient.invalidateQueries({ queryKey: ['candidates'] });
      queryClient.invalidateQueries({ queryKey: ['runs'] });
      queryClient.invalidateQueries({ queryKey: ['api-logs'] });
    },
  });

  const manualMatchMutation = useMutation({
    mutationFn: api.manualMatch,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['games'] });
      queryClient.invalidateQueries({ queryKey: ['detail'] });
    },
  });

  const recalculateMetricsMutation = useMutation({
    mutationFn: (gameId: number) => api.recalculateMetrics(gameId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['games'] });
      queryClient.invalidateQueries({ queryKey: ['metrics'] });
      queryClient.invalidateQueries({ queryKey: ['trends'] });
    },
  });

  const syncGraphMutation = useMutation({
    mutationFn: (gameId: number) => api.syncGraph(gameId),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['relations'] }),
  });

  const games = gamesQuery.data ?? [];
  const popular = popularQuery.data ?? [];
  const satisfaction = satisfactionQuery.data ?? [];
  const detail = detailQuery.data;
  const metrics = metricsQuery.data ?? [];
  const relations = relationsQuery.data;
  const recommendations = recommendationsQuery.data ?? [];
  const ragDocuments = ragDocumentsQuery.data ?? [];
  const trends = trendsQuery.data;
  const candidates = candidatesQuery.data ?? [];
  const runs = runsQuery.data ?? [];
  const ragStatus = ragStatusQuery.data;
  const apiLogs = apiLogsQuery.data ?? [];
  const steamTopGames = steamTopGamesQuery.data;
  const pendingCandidateCount = candidates.filter((candidate) => candidate.status === 'PENDING').length;
  const processingCandidateCount = candidates.filter((candidate) => candidate.status === 'PROCESSING').length;
  const failedCandidateCount = candidates.filter((candidate) => candidate.status === 'FAILED').length;
  const latestRun = runs[0];

  const candidateColumns = useMemo<ColumnDef<IngestionCandidate>[]>(
    () => [
      { accessorKey: 'appid', header: 'Steam appid' },
      {
        accessorKey: 'status',
        header: 'Status',
        cell: ({ getValue }) => <span className={`status-pill ${String(getValue()).toLowerCase()}`}>{getValue<string>()}</span>,
      },
      { accessorKey: 'source', header: 'Source' },
      {
        accessorKey: 'errorMessage',
        header: 'Error',
        cell: ({ getValue }) => <span className="error-cell">{getValue<string | null>() ?? '-'}</span>,
      },
      {
        accessorKey: 'createdAt',
        header: 'Created',
        cell: ({ getValue }) => new Date(getValue<string>()).toLocaleString('ko-KR'),
      },
      {
        id: 'actions',
        header: '',
        cell: ({ row }) => (
          <button
            className="icon-button"
            disabled={row.original.status !== 'FAILED' || retryCandidateMutation.isPending}
            onClick={() => retryCandidateMutation.mutate(row.original.id)}
            title="실패 항목 재시도"
            type="button"
          >
            <RotateCcw size={16} />
          </button>
        ),
      },
    ],
    [retryCandidateMutation],
  );

  const candidateTable = useReactTable({
    data: candidates,
    columns: candidateColumns,
    getCoreRowModel: getCoreRowModel(),
  });

  function submitChat(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    chatMutation.mutate();
  }

  function addCandidates(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const appids = appidInput
      .split(/[\s,]+/)
      .map((value) => Number(value.trim()))
      .filter((value) => Number.isFinite(value) && value > 0);
    addCandidatesMutation.mutate(appids);
  }

  function submitManualMatch(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const gameId = Number(matchGameIdInput);
    if (!Number.isFinite(gameId) || gameId <= 0 || !matchSourceInput.trim() || !matchExternalIdInput.trim()) {
      return;
    }
    manualMatchMutation.mutate({
      gameId,
      source: matchSourceInput.trim(),
      externalId: matchExternalIdInput.trim(),
      url: matchUrlInput.trim(),
      checksum: '',
    });
  }

  function operationGameId() {
    const gameId = Number(operationGameIdInput);
    return Number.isFinite(gameId) && gameId > 0 ? gameId : selectedGameId;
  }

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <Gamepad2 size={24} />
          <div>
            <strong>Game Data</strong>
            <span>Steam / IGDB / RAG</span>
          </div>
        </div>
        <nav className="nav-list" aria-label="Primary">
          {navItems.map((item) => {
            const Icon = item.icon;
            return (
              <button
                className={view === item.id ? 'nav-item active' : 'nav-item'}
                key={item.id}
                onClick={() => setView(item.id)}
                type="button"
              >
                <Icon size={18} />
                <span>{item.label}</span>
              </button>
            );
          })}
        </nav>
      </aside>

      <main className="workspace">
        <header className="topbar">
          <div>
            <p className="eyebrow">MVP Workspace</p>
            <h1>게임 데이터 플랫폼</h1>
          </div>
          <label className="searchbox">
            <Search size={18} />
            <input
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder="게임, 태그, 플랫폼 검색"
            />
          </label>
        </header>

        {view === 'dashboard' && (
          <section className="view-grid">
            <div className="metric-strip">
              <Metric label="Tracked games" value={String(games.length)} trend="+ seed" />
              <Metric label="Top popularity" value={String(popular[0]?.popularityScore ?? 0)} trend={popular[0]?.name ?? '-'} />
              <Metric label="Best satisfaction" value={String(satisfaction[0]?.satisfactionScore ?? 0)} trend={satisfaction[0]?.name ?? '-'} />
              <Metric label="Pending appids" value={String(pendingCandidateCount)} trend={`${processingCandidateCount} processing`} />
            </div>

            <section className="panel wide">
              <div className="panel-heading">
                <div>
                  <p className="eyebrow">Ranking</p>
                  <h2>오늘의 인기 게임</h2>
                </div>
                <TrendingUp size={20} />
              </div>
              <div className="game-list">
                {popular.map((game) => (
                  <GameRow
                    game={game}
                    key={game.id}
                    onSelect={() => {
                      setSelectedGameId(game.id);
                      setView('detail');
                    }}
                  />
                ))}
              </div>
            </section>

            <section className="panel">
              <div className="panel-heading">
                <div>
                  <p className="eyebrow">Steam CCU</p>
                  <h2>상위 접속 게임</h2>
                </div>
                <TrendingUp size={20} />
              </div>
              <SteamTopGamesList
                items={(steamTopGames?.entries ?? []).slice(0, 8)}
                onSelect={(gameId) => {
                  setSelectedGameId(gameId);
                  setView('detail');
                }}
              />
            </section>

            <section className="panel">
              <div className="panel-heading">
                <div>
                  <p className="eyebrow">Momentum</p>
                  <h2>플레이어 추세</h2>
                </div>
                <Activity size={20} />
              </div>
              <div className="chart-box">
                <ResponsiveContainer>
                  <AreaChart data={metrics}>
                    <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                    <XAxis dataKey="date" tick={{ fontSize: 11 }} />
                    <YAxis tick={{ fontSize: 11 }} />
                    <Tooltip />
                    <Area type="monotone" dataKey="currentPlayers" stroke="#2563eb" fill="#bfdbfe" />
                  </AreaChart>
                </ResponsiveContainer>
              </div>
            </section>

            <section className="panel">
              <div className="panel-heading">
                <div>
                  <p className="eyebrow">Trend</p>
                  <h2>장르/태그 상승</h2>
                </div>
                <Sparkles size={20} />
              </div>
              <TrendList items={trends?.tags ?? []} />
            </section>
          </section>
        )}

        {view === 'games' && (
          <section className="panel wide full">
            <div className="panel-heading">
              <div>
                <p className="eyebrow">Explore</p>
                <h2>게임 검색</h2>
              </div>
              <Search size={20} />
            </div>
            <div className="filter-grid">
              <input value={genreFilter} onChange={(event) => setGenreFilter(event.target.value)} placeholder="장르" />
              <input value={tagFilter} onChange={(event) => setTagFilter(event.target.value)} placeholder="태그" />
              <input value={platformFilter} onChange={(event) => setPlatformFilter(event.target.value)} placeholder="플랫폼" />
              <input value={engineFilter} onChange={(event) => setEngineFilter(event.target.value)} placeholder="엔진" />
              <input value={companyFilter} onChange={(event) => setCompanyFilter(event.target.value)} placeholder="회사" />
              <input
                min="0"
                max="100"
                type="number"
                value={minSatisfactionFilter}
                onChange={(event) => setMinSatisfactionFilter(event.target.value)}
                placeholder="최소 만족도"
              />
              <select value={freeFilter} onChange={(event) => setFreeFilter(event.target.value)}>
                <option value="">가격 전체</option>
                <option value="true">무료</option>
                <option value="false">유료</option>
              </select>
              <select value={discountedFilter} onChange={(event) => setDiscountedFilter(event.target.value)}>
                <option value="">할인 전체</option>
                <option value="true">할인 중</option>
                <option value="false">할인 없음</option>
              </select>
            </div>
            <div className="game-grid">
              {games.map((game) => (
                <GameCard
                  game={game}
                  key={game.id}
                  onSelect={() => {
                    setSelectedGameId(game.id);
                    setView('detail');
                  }}
                />
              ))}
            </div>
          </section>
        )}

        {view === 'detail' && detail && (
          <section className="view-grid">
            <section className="detail-hero wide">
              <img src={detail.game.headerImage} alt="" />
              <div className="detail-copy">
                <p className="eyebrow">Steam {detail.game.steamAppid} / IGDB {detail.game.igdbId}</p>
                <h2>{detail.game.name}</h2>
                <p>{detail.normalizedDescription}</p>
                <div className="chip-row">
                  {detail.game.tags.map((tag) => <span className="chip" key={tag}>{tag}</span>)}
                </div>
              </div>
            </section>

            <section className="panel">
              <div className="panel-heading">
                <h2>지표</h2>
                <Activity size={20} />
              </div>
              <div className="score-grid">
                <Metric label="Popularity" value={String(detail.game.popularityScore)} trend={detail.game.trend30d} />
                <Metric label="Satisfaction" value={String(detail.game.satisfactionScore)} trend="bayesian" />
                <Metric label="Price" value={formatKrw(detail.game.currentPriceKrw)} trend={detail.game.priceBand} />
              </div>
            </section>

            <section className="panel">
              <div className="panel-heading">
                <h2>가격/리뷰 변화</h2>
                <BarChart3 size={20} />
              </div>
              <div className="chart-box">
                <ResponsiveContainer>
                  <LineChart data={metrics}>
                    <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                    <XAxis dataKey="date" tick={{ fontSize: 11 }} />
                    <YAxis tick={{ fontSize: 11 }} domain={[70, 100]} />
                    <Tooltip />
                    <Line type="monotone" dataKey="popularityScore" stroke="#2563eb" strokeWidth={2} />
                    <Line type="monotone" dataKey="satisfactionScore" stroke="#16a34a" strokeWidth={2} />
                  </LineChart>
                </ResponsiveContainer>
              </div>
            </section>

            <section className="panel wide">
              <div className="panel-heading">
                <h2>관계 그래프</h2>
                <Layers3 size={20} />
              </div>
              {relations && <RelationGraph relations={relations} />}
            </section>

            <section className="panel">
              <div className="panel-heading">
                <h2>개발 정보</h2>
                <Database size={20} />
              </div>
              <InfoList label="Developers" items={detail.developers} />
              <InfoList label="Publishers" items={detail.publishers} />
              <InfoList label="Engines" items={detail.engines} />
              <InfoList label="Languages" items={detail.languages} />
            </section>

            <section className="panel wide">
              <div className="panel-heading">
                <h2>RAG 요약</h2>
                <Bot size={20} />
              </div>
              <div className="rag-doc-list">
                {ragDocuments.map((document) => (
                  <div className="rag-doc-item" key={document.id}>
                    <div>
                      <strong>{document.title}</strong>
                      <span>{document.documentType} / chunks {document.chunkCount} / embeddings {document.embeddingCount}</span>
                    </div>
                    <p>{document.excerpt}</p>
                  </div>
                ))}
                {ragDocuments.length === 0 && <p className="muted">아직 생성된 RAG 문서가 없습니다.</p>}
              </div>
            </section>
          </section>
        )}

        {view === 'developer' && (
          <section className="view-grid">
            <section className="metric-strip">
              <Metric label="Top tag" value={trends?.tags[0]?.name ?? '-'} trend={`${trends?.tags[0]?.gameCount ?? 0} games`} />
              <Metric label="Top genre" value={trends?.genres[0]?.name ?? '-'} trend={`${trends?.genres[0]?.averageSatisfaction.toFixed(1) ?? '0.0'} sat`} />
              <Metric label="Top engine" value={trends?.engines[0]?.name ?? '-'} trend={`${trends?.engines[0]?.gameCount ?? 0} games`} />
              <Metric label="Top company" value={trends?.companies[0]?.name ?? '-'} trend={`${trends?.companies[0]?.averageSatisfaction.toFixed(1) ?? '0.0'} sat`} />
            </section>
            <section className="panel wide">
              <div className="panel-heading">
                <div>
                  <p className="eyebrow">Market map</p>
                  <h2>태그 조합 분석</h2>
                </div>
                <BarChart3 size={20} />
              </div>
              <div className="chart-box">
                <ResponsiveContainer>
                  <BarChart data={trends?.tags ?? []}>
                    <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                    <XAxis dataKey="name" tick={{ fontSize: 11 }} />
                    <YAxis tick={{ fontSize: 11 }} />
                    <Tooltip />
                    <Bar dataKey="gameCount" fill="#2563eb" radius={[4, 4, 0, 0]} />
                  </BarChart>
                </ResponsiveContainer>
              </div>
            </section>
            <section className="panel">
              <div className="panel-heading">
                <h2>장르별 성과</h2>
                <Sparkles size={20} />
              </div>
              <TrendList items={trends?.genres ?? []} />
            </section>
            <section className="panel">
              <div className="panel-heading">
                <h2>엔진별 성과</h2>
                <Layers3 size={20} />
              </div>
              <TrendList items={trends?.engines ?? []} />
            </section>
            <section className="panel">
              <div className="panel-heading">
                <h2>플랫폼별 성과</h2>
                <Database size={20} />
              </div>
              <TrendList items={trends?.platforms ?? []} />
            </section>
            <section className="panel">
              <div className="panel-heading">
                <h2>회사별 레퍼런스</h2>
                <Activity size={20} />
              </div>
              <TrendList items={trends?.companies ?? []} />
            </section>
            <section className="panel">
              <div className="panel-heading">
                <h2>경쟁작 후보</h2>
                <Gamepad2 size={20} />
              </div>
              <div className="compact-list">
                {(recommendations.length > 0 ? recommendations : satisfaction).map((game) => (
                  <button
                    className="compact-row"
                    key={game.id}
                    onClick={() => {
                      setSelectedGameId(game.id);
                      setView('detail');
                    }}
                    type="button"
                  >
                    <span>{game.name}</span>
                    <strong>{game.satisfactionScore}</strong>
                  </button>
                ))}
              </div>
            </section>
          </section>
        )}

        {view === 'chat' && (
          <section className="view-grid">
            <section className="panel wide">
              <div className="panel-heading">
                <div>
                  <p className="eyebrow">GraphRAG</p>
                  <h2>근거 기반 질문 응답</h2>
                </div>
                <Bot size={20} />
              </div>
              <form className="chat-form" onSubmit={submitChat}>
                <textarea value={question} onChange={(event) => setQuestion(event.target.value)} />
                <button className="primary-button" disabled={chatMutation.isPending} type="submit">
                  {chatMutation.isPending ? <Loader2 className="spin" size={18} /> : <Sparkles size={18} />}
                  {chatMutation.isPending ? '분석 중' : '질문 실행'}
                </button>
              </form>
              <div className="answer-box">
                <p>
                  {chatMutation.isError
                    ? `답변 생성에 실패했습니다. ${mutationErrorMessage(chatMutation.error)}`
                    : chatMutation.data?.answer ?? '질문을 실행하면 답변과 근거 데이터가 표시됩니다.'}
                </p>
              </div>
              {(chatMutation.data?.relatedGameIds?.length ?? 0) > 0 && (
                <div className="related-games-row">
                  {chatMutation.data?.relatedGameIds.map((id) => (
                    <button
                      className="id-chip"
                      key={id}
                      onClick={() => {
                        setSelectedGameId(id);
                        setView('detail');
                      }}
                      type="button"
                    >
                      #{id}
                    </button>
                  ))}
                </div>
              )}
            </section>
            <section className="panel">
              <div className="panel-heading">
                <h2>근거 데이터</h2>
                <Database size={20} />
              </div>
              <div className="evidence-list">
                {(chatMutation.data?.evidence ?? []).map((item, index) => (
                  <div className="evidence-item" key={`${item.source}-${item.dataset}-${index}`}>
                    <strong>{item.source}</strong>
                    <span>{item.dataset}</span>
                    <p>{item.summary}</p>
                  </div>
                ))}
                {!chatMutation.data && <p className="muted">아직 근거 데이터가 없습니다.</p>}
              </div>
            </section>
          </section>
        )}

        {view === 'admin' && (
          <section className="view-grid">
            <section className="metric-strip">
              <Metric
                label="RAG 문서"
                value={`${ragStatus?.documentCount ?? 0}`}
                trend={`${ragStatus?.gamesWithDocuments ?? 0}/${ragStatus?.gameCount ?? 0} games`}
              />
              <Metric
                label="RAG 청크"
                value={`${ragStatus?.chunkCount ?? 0}`}
                trend={`${ragStatus?.missingEmbeddingCount ?? 0} missing embeddings`}
              />
              <Metric
                label="임베딩"
                value={`${ragStatus?.embeddingCount ?? 0}`}
                trend={ragStatus?.models[0]?.modelName ?? 'model 없음'}
              />
              <Metric label="수집 대기" value={`${pendingCandidateCount}`} trend={`${processingCandidateCount} processing / ${failedCandidateCount} failed`} />
              <Metric
                label="Steam Top"
                value={`${steamTopGames?.entries.length ?? 0}`}
                trend={steamTopGames?.observedAt ? formatDateTime(steamTopGames.observedAt) : steamTopGames?.status ?? '대기'}
              />
              <Metric
                label="최근 실행"
                value={latestRun?.status ?? '대기'}
                trend={latestRun ? `${latestRun.successCount}/${latestRun.requestedCount} success` : 'run 없음'}
              />
            </section>

            <section className="panel wide">
              <div className="panel-heading">
                <div>
                  <p className="eyebrow">Manual ingestion</p>
                  <h2>appid 수집 테스트</h2>
                </div>
                <Database size={20} />
              </div>
              <form className="ingestion-form" onSubmit={addCandidates}>
                <textarea value={appidInput} onChange={(event) => setAppidInput(event.target.value)} />
                <div className="button-row">
                  <button className="secondary-button" disabled={addCandidatesMutation.isPending} type="submit">
                    {addCandidatesMutation.isPending ? <Loader2 className="spin" size={18} /> : <Plus size={18} />}
                    {addCandidatesMutation.isPending ? '등록 중' : '대기열 등록'}
                  </button>
                  <button className="primary-button" disabled={runMutation.isPending} onClick={() => runMutation.mutate()} type="button">
                    {runMutation.isPending ? <Loader2 className="spin" size={18} /> : <Play size={18} />}
                    {runMutation.isPending ? '수집 중' : '수집 실행'}
                  </button>
                </div>
              </form>
              <div className="operation-stack">
                {addCandidatesMutation.isPending && (
                  <OperationNotice tone="info" title="대기열 등록 요청 중" body="입력한 appid를 서버에 보내고 있습니다." />
                )}
                {addCandidatesMutation.isError && (
                  <OperationNotice tone="error" title="대기열 등록 실패" body={mutationErrorMessage(addCandidatesMutation.error)} />
                )}
                {addCandidatesMutation.isSuccess && (
                  <OperationNotice
                    tone="success"
                    title="대기열 반영 완료"
                    body={`${addCandidatesMutation.data.length}개 appid가 대기열에 반영됐습니다. 아래 대기열과 최근 실행 목록은 3초마다 갱신됩니다.`}
                  />
                )}
                {runMutation.isPending && (
                  <OperationNotice tone="info" title="수집 실행 중" body="Steam/IGDB 요청과 RAG 문서 생성이 끝날 때까지 버튼을 실행 상태로 유지합니다." />
                )}
                {runMutation.isError && (
                  <OperationNotice tone="error" title="수집 실행 실패" body={mutationErrorMessage(runMutation.error)} />
                )}
                {runMutation.isSuccess && (
                  <OperationNotice
                    tone={runMutation.data.failureCount > 0 ? 'error' : 'success'}
                    title={`수집 ${runMutation.data.status.toLowerCase()}`}
                    body={`${runMutation.data.successCount}/${runMutation.data.requestedCount}개 성공, 실패 ${runMutation.data.failureCount}개. ${runMutation.data.message}`}
                  />
                )}
              </div>
            </section>

            <section className="panel wide">
              <div className="panel-heading">
                <div>
                  <p className="eyebrow">Steam Charts</p>
                  <h2>상위 접속 게임 추적</h2>
                </div>
                <TrendingUp size={20} />
              </div>
              <div className="admin-actions top-games-actions">
                <div>
                  <p className="muted">
                    {steamTopGames?.message ?? 'Steam 상위 접속자 목록을 아직 불러오지 않았습니다.'}
                  </p>
                  <p className="muted">
                    최신 관측: {formatDateTime(steamTopGames?.observedAt)} / 상태 {steamTopGames?.status ?? '-'}
                  </p>
                </div>
                <div className="button-row">
                  <button
                    className="secondary-button"
                    disabled={collectSteamTopGamesMutation.isPending}
                    onClick={() => collectSteamTopGamesMutation.mutate()}
                    type="button"
                  >
                    {collectSteamTopGamesMutation.isPending ? <Loader2 className="spin" size={18} /> : <TrendingUp size={18} />}
                    {collectSteamTopGamesMutation.isPending ? '갱신 중' : '상위 목록 갱신'}
                  </button>
                </div>
              </div>
              <SteamTopGamesTable
                items={(steamTopGames?.entries ?? []).slice(0, 20)}
                onSelect={(gameId) => {
                  setSelectedGameId(gameId);
                  setView('detail');
                }}
              />
              <div className="operation-stack">
                {collectSteamTopGamesMutation.isError && (
                  <OperationNotice tone="error" title="Steam 상위 목록 갱신 실패" body={mutationErrorMessage(collectSteamTopGamesMutation.error)} />
                )}
                {collectSteamTopGamesMutation.isSuccess && (
                  <OperationNotice tone="success" title="Steam 상위 목록 갱신 완료" body={collectSteamTopGamesMutation.data.message} />
                )}
              </div>
            </section>

            <section className="panel wide">
              <div className="panel-heading">
                <div>
                  <p className="eyebrow">Data repair</p>
                  <h2>수동 매칭과 재처리</h2>
                </div>
                <RotateCcw size={20} />
              </div>
              <form className="admin-form" onSubmit={submitManualMatch}>
                <div className="admin-form-grid">
                  <label>
                    Game ID
                    <input value={matchGameIdInput} onChange={(event) => setMatchGameIdInput(event.target.value)} />
                  </label>
                  <label>
                    Source
                    <input value={matchSourceInput} onChange={(event) => setMatchSourceInput(event.target.value)} />
                  </label>
                  <label>
                    External ID
                    <input value={matchExternalIdInput} onChange={(event) => setMatchExternalIdInput(event.target.value)} />
                  </label>
                  <label>
                    URL
                    <input value={matchUrlInput} onChange={(event) => setMatchUrlInput(event.target.value)} />
                  </label>
                </div>
                <div className="button-row">
                  <button className="secondary-button" disabled={manualMatchMutation.isPending} type="submit">
                    <Database size={18} />
                    ID 매칭 저장
                  </button>
                </div>
                {manualMatchMutation.data && (
                  <p className="muted">
                    {manualMatchMutation.data.source}:{manualMatchMutation.data.externalId} → game {manualMatchMutation.data.gameId}
                  </p>
                )}
              </form>
              <div className="admin-actions">
                <label>
                  Game ID
                  <input value={operationGameIdInput} onChange={(event) => setOperationGameIdInput(event.target.value)} />
                </label>
                <div className="button-row">
                  <button
                    className="secondary-button"
                    disabled={recalculateMetricsMutation.isPending}
                    onClick={() => recalculateMetricsMutation.mutate(operationGameId())}
                    type="button"
                  >
                    <BarChart3 size={18} />
                    지표 재계산
                  </button>
                  <button
                    className="secondary-button"
                    disabled={syncGraphMutation.isPending}
                    onClick={() => syncGraphMutation.mutate(operationGameId())}
                    type="button"
                  >
                    <Layers3 size={18} />
                    그래프 재동기화
                  </button>
                </div>
              </div>
              {(recalculateMetricsMutation.data || syncGraphMutation.data) && (
                <p className="muted">
                  {syncGraphMutation.data?.message ?? recalculateMetricsMutation.data?.message}
                </p>
              )}
            </section>

            <section className="panel wide">
              <div className="panel-heading">
                <h2>수집 대기열</h2>
                <Activity size={20} />
              </div>
              <table className="data-table">
                <thead>
                  {candidateTable.getHeaderGroups().map((headerGroup) => (
                    <tr key={headerGroup.id}>
                      {headerGroup.headers.map((header) => (
                        <th key={header.id}>
                          {flexRender(header.column.columnDef.header, header.getContext())}
                        </th>
                      ))}
                    </tr>
                  ))}
                </thead>
                <tbody>
                  {candidateTable.getRowModel().rows.map((row) => (
                    <tr key={row.id}>
                      {row.getVisibleCells().map((cell) => (
                        <td key={cell.id}>
                          {flexRender(cell.column.columnDef.cell, cell.getContext())}
                        </td>
                      ))}
                    </tr>
                  ))}
                  {candidateTable.getRowModel().rows.length === 0 && (
                    <tr>
                      <td colSpan={candidateColumns.length}>
                        <p className="muted">아직 대기열 항목이 없습니다.</p>
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </section>

            <section className="panel">
              <div className="panel-heading">
                <h2>최근 실행</h2>
                <Play size={20} />
              </div>
              <div className="compact-list">
                {runs.map((run) => (
                  <div className="compact-row static" key={run.id}>
                    <span>
                      <span className={`status-pill ${run.status.toLowerCase()}`}>{run.status}</span>
                      <small>{formatDateTime(run.finishedAt ?? run.startedAt)}</small>
                    </span>
                    <strong>{run.successCount}/{run.requestedCount}</strong>
                  </div>
                ))}
                {runs.length === 0 && <p className="muted">아직 실행 기록이 없습니다.</p>}
              </div>
            </section>

            <section className="panel">
              <div className="panel-heading">
                <h2>임베딩 모델</h2>
                <Sparkles size={20} />
              </div>
              <div className="compact-list">
                {(ragStatus?.models ?? []).map((model) => (
                  <div className="compact-row static" key={model.modelName}>
                    <span>{model.modelName}</span>
                    <strong>{model.dimension ?? '-'}d / {model.embeddingCount}</strong>
                  </div>
                ))}
                {(ragStatus?.models.length ?? 0) === 0 && <p className="muted">아직 임베딩이 없습니다.</p>}
              </div>
            </section>

            <section className="panel wide">
              <div className="panel-heading">
                <h2>최근 API 로그</h2>
                <AlertTriangle size={20} />
              </div>
              <div className="api-log-list">
                {apiLogs.slice(0, 8).map((log) => (
                  <div className="api-log-item" key={log.id}>
                    <span className={`status-pill ${log.errorMessage ? 'failed' : 'processed'}`}>
                      {log.statusCode ?? '-'}
                    </span>
                    <div>
                      <strong>{log.source}</strong>
                      <p>{log.endpoint}</p>
                      {log.errorMessage && <small>{log.errorMessage}</small>}
                    </div>
                    <em>{log.durationMs ?? 0}ms</em>
                  </div>
                ))}
                {apiLogs.length === 0 && <p className="muted">아직 API 로그가 없습니다.</p>}
              </div>
            </section>
          </section>
        )}
      </main>
    </div>
  );
}

function Metric({ label, value, trend }: { label: string; value: string; trend: string }) {
  return (
    <div className="metric">
      <span>{label}</span>
      <strong>{value}</strong>
      <small>{trend}</small>
    </div>
  );
}

function GameRow({ game, onSelect }: { game: GameSummary; onSelect: () => void }) {
  return (
    <button className="game-row" onClick={onSelect} type="button">
      <img src={game.headerImage} alt="" />
      <div>
        <strong>{game.name}</strong>
        <span>{game.shortDescription}</span>
      </div>
      <em>{game.popularityScore}</em>
    </button>
  );
}

function GameCard({ game, onSelect }: { game: GameSummary; onSelect: () => void }) {
  return (
    <button className="game-card" onClick={onSelect} type="button">
      <img src={game.headerImage} alt="" />
      <div className="game-card-body">
        <strong>{game.name}</strong>
        <p>{game.shortDescription}</p>
        <div className="chip-row">
          {game.tags.slice(0, 3).map((tag) => <span className="chip" key={tag}>{tag}</span>)}
        </div>
        <div className="game-card-footer">
          <span>{formatKrw(game.currentPriceKrw)}</span>
          <span>{game.satisfactionScore} sat</span>
        </div>
      </div>
    </button>
  );
}

function TrendList({ items }: { items: { name: string; gameCount: number; averageSatisfaction: number; direction: string }[] }) {
  return (
    <div className="trend-list">
      {items.map((item) => (
        <div className="trend-item" key={item.name}>
          <div>
            <strong>{item.name}</strong>
            <span>{item.gameCount} games</span>
          </div>
          <em>{item.averageSatisfaction.toFixed(1)}</em>
        </div>
      ))}
    </div>
  );
}

function InfoList({ label, items }: { label: string; items: string[] }) {
  return (
    <div className="info-list">
      <span>{label}</span>
      <div className="chip-row">
        {items.map((item) => <span className="chip" key={item}>{item}</span>)}
      </div>
    </div>
  );
}

function SteamTopGamesList({ items, onSelect }: { items: SteamTopGameEntry[]; onSelect: (gameId: number) => void }) {
  return (
    <div className="steam-top-list">
      {items.map((item) => (
        <button
          className="steam-top-row"
          disabled={!item.gameId}
          key={`${item.rank}-${item.steamAppid}`}
          onClick={() => item.gameId && onSelect(item.gameId)}
          type="button"
        >
          <strong>#{item.rank}</strong>
          <span>{item.title}</span>
          <em>{formatCount(item.currentPlayers)}</em>
        </button>
      ))}
      {items.length === 0 && <p className="muted">아직 Steam 상위 목록이 없습니다.</p>}
    </div>
  );
}

function SteamTopGamesTable({ items, onSelect }: { items: SteamTopGameEntry[]; onSelect: (gameId: number) => void }) {
  return (
    <div className="steam-top-table">
      {items.map((item) => (
        <div className="steam-top-table-row" key={`${item.rank}-${item.steamAppid}`}>
          <strong>#{item.rank}</strong>
          <img src={item.headerImage || `https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/${item.steamAppid}/header.jpg`} alt="" />
          <div>
            <span>{item.title}</span>
            <small>appid {item.steamAppid}</small>
          </div>
          <em>{formatCount(item.currentPlayers)}</em>
          <span className={`status-pill ${item.tracked ? 'processed' : item.candidateStatus ? item.candidateStatus.toLowerCase() : 'pending'}`}>
            {item.tracked ? 'TRACKED' : item.candidateStatus ?? 'NEW'}
          </span>
          <button
            className="secondary-button"
            disabled={!item.gameId}
            onClick={() => item.gameId && onSelect(item.gameId)}
            type="button"
          >
            상세
          </button>
        </div>
      ))}
      {items.length === 0 && <p className="muted">Steam 상위 목록 스냅샷이 없습니다.</p>}
    </div>
  );
}

function OperationNotice({ tone, title, body }: { tone: 'info' | 'success' | 'error'; title: string; body: string }) {
  const Icon = tone === 'success' ? CheckCircle2 : tone === 'error' ? XCircle : Clock;

  return (
    <div className={`operation-notice ${tone}`}>
      <Icon size={18} />
      <div>
        <strong>{title}</strong>
        <span>{body}</span>
      </div>
    </div>
  );
}

function mutationErrorMessage(error: unknown) {
  return error instanceof Error ? error.message : '서버 응답을 확인할 수 없습니다.';
}

export default App;
