# Backend

MemKeep 记忆管理系统：

- `core/`：Java 核心（Spring Boot 3.x + JDK 21），承担业务、权限、持久化、调度
- `ai-service/`：Python AI 服务（FastAPI），承担 Embedding、LLM 实体抽取、快速实验
- `docker/`：基础设施编排（PostgreSQL / Neo4j / Elasticsearch / Redis / RocketMQ / XXL-Job）

## 目录

```
backend/
├── core/                     # Java Maven 多模块工程
│   ├── memory-domain/        # 领域模型 + JPA + Flyway 迁移
│   ├── memory-auth/          # 双 API 面权限（/api JWT + /v1 API Key）
│   ├── memory-search/        # 混合检索（Phase 2 实现）
│   ├── memory-app/           # 业务编排 + AI 服务客户端（熔断降级）
│   ├── memory-api/           # REST 控制器
│   ├── memory-worker/        # RocketMQ 消费者
│   └── memory-bootstrap/     # 启动装配（可执行 Jar）
├── ai-service/               # Python FastAPI（/embed /extract）
└── docker/                   # docker-compose 基础设施
```

## 快速启动

### 1. 基础设施

```bash
cd backend/docker
docker compose up -d
```

Windows Docker Desktop 注意：Elasticsearch 需要 WSL2 内核参数 `vm.max_map_count>=262144`（管理员 PowerShell 执行 `wsl -d docker-desktop sysctl -w vm.max_map_count=262144`）。

端口：PG 5432 / Neo4j 7474,7687 / ES 9200 / Redis 6379 / RocketMQ NameServer 9876 / Dashboard 18080。

XXL-Job Admin 为 Phase 3 内容，启用方式见 `docker-compose.yml` 中注释。

### 2. Python AI 服务

```bash
cd backend/ai-service
cp .env.example .env        # 填入 LLM_API_KEY
uv sync
uv run uvicorn app.main:app --host 0.0.0.0 --port 8100
```

文档：http://localhost:8100/docs

### 3. Java 核心

```bash
cd backend/core
mvn -DskipTests package
java -jar memory-bootstrap/target/memory-bootstrap-0.1.0-SNAPSHOT.jar
```

需要 JDK 21 + Maven 3.9+。数据库连接等配置见 `memory-bootstrap/src/main/resources/application.yml`，均可通过环境变量覆盖。

### 4. 验证链路

```bash
# 登录获取 JWT（默认 admin / admin_password）
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"admin_password"}'

# 管理面写入记忆（JWT）
curl -X POST http://localhost:8080/api/memories \
  -H "Authorization: Bearer <token>" -H "Content-Type: application/json" \
  -d '{"content":"张三于2026年加入了MemKeep项目","source":"conversation"}'

# 服务面写入记忆（API Key，默认 mk_dev_api_key_change_me）
curl -X POST http://localhost:8080/v1/memories \
  -H "X-API-Key: mk_dev_api_key_change_me" -H "Content-Type: application/json" \
  -d '{"content":"记忆内容","source":"agent"}'
```

写入后抽取任务异步执行：RocketMQ 正常时走 `memory-fast-tasks` 队列；MQ 不可用自动降级本地线程池；Python AI 服务不可用时任务标记 `RETRY_PENDING`，不阻塞主链路。

## 安全提示

- 默认凭据 `admin/admin_password` 与 `mk_dev_api_key_change_me` 仅限开发环境，生产部署必须通过 `ADMIN_PASSWORD`、`SERVICE_API_KEY`、`SECRET_KEY` 环境变量覆盖
- compose 中 Elasticsearch 关闭了安全特性，仅适合本地测试
