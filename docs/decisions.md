# Decisions

작성일: 2026-05-18

## 확정

- 백엔드: Java 17, Spring Boot 4, Gradle
- 프론트엔드: React, TypeScript, Vite
- 기준 저장소: PostgreSQL
- 관계 탐색 저장소: Neo4j
- 채팅 모델: Ollama `gemma4:e2b`
- 임베딩 모델: Ollama `bge-m3`
- 외부 데이터 우선순위: Steam, IGDB
- 프로젝트 구조: `backend`, `frontend`

## MVP 범위

- 샘플 API와 UI를 먼저 완성한다.
- 수집, 정규화, 지표, RAG, GraphRAG는 확장 가능한 인터페이스를 남기고 단계적으로 붙인다.
- 원본 JSON은 전체 영구 저장하지 않고 최신 핵심 원본, 응답 해시, 수집 로그 중심으로 보존한다.

## 보류

- 사용자 계정과 개인화 추천
- RAWG, CheapShark 연동
- 리뷰 본문 전체 저장
- 대규모 실시간 랭킹
