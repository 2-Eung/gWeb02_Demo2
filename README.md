# Game Data Platform

Steam, IGDB, PostgreSQL, Neo4j, Ollama를 기반으로 게임 데이터 탐색과 개발자 분석을 제공하는 MVP 골격입니다.

## 구조

- `backend`: Java 17 + Spring Boot 4 API 서버
- `frontend`: React + TypeScript + Vite SPA
- `docs`: 결정 사항과 로컬 실행 문서
- `게임_데이터_플랫폼_개발계획.md`: 원본 개발 계획

## 빠른 실행

처음 한 번:

```powershell
Copy-Item .env.example .env
```

그 다음 `.env`에서 PostgreSQL, Neo4j, Steam, IGDB 값을 실제 값으로 바꿉니다. 백엔드는 시작할 때 루트 `.env`를 자동으로 읽습니다.

PostgreSQL은 백엔드보다 먼저 켜져 있어야 합니다. 기본 DB 이름은 `game_data`입니다.

백엔드:

```powershell
.\scripts\start-backend.ps1
```

이 명령은 서버 프로세스를 계속 붙잡습니다. 다른 명령은 새 PowerShell 탭에서 실행하세요.

프론트엔드:

```powershell
npm install --prefix frontend
.\scripts\start-frontend.ps1
```

이 명령도 Vite 개발 서버를 계속 붙잡습니다.

기본 프론트엔드 주소는 `http://localhost:5173`입니다. API 주소는 `VITE_API_BASE_URL`로 바꿀 수 있습니다.

상태 확인:

```powershell
.\scripts\status.ps1
```

주요 주소:

- 프론트엔드: `http://127.0.0.1:5173`
- 백엔드 health: `http://127.0.0.1:8080/api/health`
- 의존성 health: `http://127.0.0.1:8080/api/health/dependencies`
- Neo4j Browser: `http://127.0.0.1:7474`

## 현재 구현 범위

- 샘플 데이터 기반 게임 목록, 랭킹, 트렌드, 상세, 관계 API
- 채팅 API 응답 구조와 근거 데이터 모델
- PostgreSQL 기반 appid 수집 후보 등록, 실행, 상태 조회 API
- PostgreSQL/Flyway 스키마 초안
- React 대시보드, 검색, 상세, 개발자 분석, 채팅, 수집 관리자 화면

다음 단계는 수집 실행기가 PENDING appid를 읽어 실제 Steam appdetails를 호출하고 정규화 테이블에 저장하는 작업입니다.
