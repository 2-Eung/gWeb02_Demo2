# Local Setup

## 필요 도구

- Java 17
- Gradle 8.14 이상 또는 9.x
- Node.js 20 이상 권장
- PostgreSQL 16 이상
- Neo4j 5.26 LTS 또는 Neo4j 2025/2026
- Neo4j 2025/2026 서버는 Java 21 이상 런타임에서 실행
- Ollama

## 환경 변수

루트의 `.env.example`을 `.env`로 복사한 뒤 값을 바꿉니다. 백엔드는 시작할 때 루트 `.env`를 자동으로 읽습니다.

```powershell
Copy-Item .env.example .env
```

PostgreSQL은 백엔드보다 먼저 켜져 있어야 합니다. 기본 DB 이름은 `game_data`입니다.

예를 들어 `.env`에서 아래 값을 실제 값으로 바꿉니다.

```env
POSTGRES_URL=jdbc:postgresql://localhost:5432/game_data
POSTGRES_USER=postgres
POSTGRES_PASSWORD=실제_PostgreSQL_비밀번호
NEO4J_URI=bolt://localhost:7687
NEO4J_USER=neo4j
NEO4J_PASSWORD=실제_Neo4j_비밀번호
```

초기에는 `FLYWAY_ENABLED=false`가 기본입니다. PostgreSQL과 pgvector 준비가 끝난 뒤 `FLYWAY_ENABLED=true`로 바꿔 마이그레이션을 실행합니다.

현재 기본 마이그레이션은 슈퍼유저 권한 없이 실행되도록 `embeddings.embedding`을 `REAL[]`로 만듭니다. pgvector를 사용할 준비가 끝난 뒤에는 [optional_pgvector.sql](/C:/Users/Eung/IdeaProjects/project/new1/backend/src/main/resources/db/migration/optional_pgvector.sql)의 SQL을 PostgreSQL 슈퍼유저 또는 확장 생성 권한이 있는 계정으로 수동 실행합니다.

## Java 버전 주의

백엔드 애플리케이션은 Java 17로 실행합니다. Neo4j는 같은 JVM 안에 임베드하지 않고 별도 서버에 Bolt 프로토콜로 접속합니다.

따라서 Neo4j 2025/2026 서버를 로컬 설치형으로 실행할 때만 Java 21 이상이 필요합니다. 백엔드 Java 17 프로세스와 Neo4j Java 21 서버 프로세스는 동시에 공존할 수 있습니다.

로컬에서 Java 버전 충돌을 피하려면 다음 중 하나를 권장합니다.

- Neo4j Desktop, Docker, 또는 Aura를 사용해 Neo4j 서버 런타임을 백엔드 JVM과 분리한다.
- 직접 설치형 Neo4j 2025/2026을 쓴다면 `JAVA_HOME` 또는 Neo4j 전용 실행 설정을 Java 21로 둔다.
- Java 17만 있는 환경에서는 Neo4j 5.26 LTS를 사용한다.

## API 확인

```powershell
curl http://localhost:8080/api/health
curl http://localhost:8080/api/games
```
