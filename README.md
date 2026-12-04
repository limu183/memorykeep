# MemKeep

为 AI 应用打造的**长期记忆管理系统**——借鉴人类记忆机制，让 Agent 拥有"越常用越牢固、久不用则淡忘"的可演化记忆。

## 核心理念

传统 RAG 的记忆是"只进不出"的静态库：存进去就永远等价。MemKeep 给记忆引入**生命周期**：

```
写入 → ACTIVE（活跃）
        │  长期不被访问，强度按天衰减
        ▼
     DORMANT（休眠）→ DECAYING（衰减中）→ PURGED（清除）
        ▲
        │  被再次访问/检索命中 → 访问强化，恢复活跃
```

- **强度衰减**：每闲置一天强度 -2（可配置），低于 30 转休眠、低于 10 转衰减中、归零清除
- **访问强化**：每次命中 +5，休眠记忆强度恢复到阈值以上自动激活
- **检索隔离**：休眠与已清除的记忆自动退出检索召回
- **反思自维护**：定时一致性检查、价值评估、关系权重调整

## 特性

- **双 API 面**：管理面 `/api`（JWT 多租户）+ 服务面 `/v1`（API Key，供 Agent/应用接入）
- **三路混合检索**：BM25 关键词 + knn 向量 + Neo4j 图遍历，RRF 融合排序，任一路故障自动降级
- **图优先记忆模型**：LLM 抽取实体与三元组写入 Neo4j，支持从实体反查关联记忆
- **GraphRAG 构建**：长文本全局摘要 + 实体关系网络（Python AI 服务承载）
- **读写分离异步管线**：RocketMQ 四队列（fast 抽取 / heavy 重计算 / reflection 反思 / ai-retry 重试），轻写高并发、重算低并发隔离
- **全链路降级**：MQ 不可用 → 本地线程池兜底；AI 服务不可用 → 熔断 + 延迟重试队列，主链路永不阻塞
- **一致性对账**：定时比对 PostgreSQL / Elasticsearch / Neo4j，自动补建、状态同步、孤儿清理、向量回填
- **分布式调度**：XXL-Job 遗忘扫描 / 反思引擎 / 对账任务，本地调度兜底

## 架构

```
┌──────────────┐   /api (JWT)    ┌─────────────────────────────┐
│  管理端 / 前端 │ ──────────────▶ │                             │
└──────────────┘                 │      Java 核心 (8080)       │
┌──────────────┐   /v1 (API Key) │  权限 · 编排 · 调度 · 生命周期 │
│  Agent / 应用 │ ──────────────▶ │                             │
└──────────────┘                 └──────┬───────┬───────┬──────┘
                                        │       │       │
                     RocketMQ(四队列) ──▶│       │       │──▶ Redisson 锁 (Redis)
                                        ▼       ▼       ▼
                              ┌──────────┐ ┌────────┐ ┌──────────────┐
                              │PostgreSQL│ │  Neo4j │ │Elasticsearch │
                              │ 主库/状态机│ │ 记忆图谱 │ │  混合检索     │
                              └──────────┘ └────────┘ └──────────────┘
                                                  ▲
                              ┌───────────────────┴──────┐
                              │  Python AI 服务 (8100)    │
                              │  /embed /extract /graphrag│
                              └───────────────────────────┘
```

## 项目结构

```
backend/
├── core/                     # Java Maven 多模块工程
│   ├── memory-domain/        # 领域模型 + JPA + Flyway 迁移
│   ├── memory-auth/          # 双 API 面权限（JWT + API Key）
│   ├── memory-search/        # ES 索引 / Neo4j 图谱 / 混合检索
│   ├── memory-app/           # 业务编排 + AI 客户端（熔断降级）
│   ├── memory-api/           # REST 控制器
│   ├── memory-worker/        # RocketMQ 消费者 + XXL-Job 执行器
│   └── memory-bootstrap/     # 启动装配（可执行 Jar）
├── ai-service/               # Python FastAPI（Embedding / LLM 抽取 / GraphRAG）
├── frontend/                 # 前端（规划中）
└── docker/                   # docker-compose 基础设施 + 初始化脚本
```

## 技术栈

| 层 | 技术 |
|---|---|
| Java 核心 | JDK 21 · Spring Boot 3.3 · Spring Data JPA/ES/Neo4j · Flyway |
| 权限 | JJWT（JWT）· API Key |
| 异步 | RocketMQ 5.3（延迟消息重试） |
| 调度 | XXL-Job 2.4 · Redisson 分布式锁 |
| 韧性 | Resilience4j 熔断重试 |
| AI 服务 | Python 3.12 · FastAPI · OpenAI 兼容 SDK（DashScope / vLLM 均可） |
| 存储 | PostgreSQL 16 · Neo4j 5 · Elasticsearch 8 · Redis 7 |

## 快速启动

```bash
# 1. 基础设施（PostgreSQL / Neo4j / Elasticsearch / Redis / RocketMQ）
cd backend/docker && docker compose up -d

# 2. Python AI 服务（填入 LLM_API_KEY 后启动）
cd backend/ai-service && cp .env.example .env && uv sync
uv run uvicorn app.main:app --host 0.0.0.0 --port 8100

# 3. Java 核心
cd backend/core && mvn -DskipTests package
java -jar memory-bootstrap/target/memory-bootstrap-0.1.0-SNAPSHOT.jar
```

详细说明见 [backend/README.md](backend/README.md)。

## API 速览

| 方法 | 路径 | 鉴权 | 说明 |
|---|---|---|---|
| POST | `/api/auth/login` | - | 登录获取 JWT |
| POST/GET | `/api/memories` | JWT | 管理面记忆 CRUD |
| POST | `/api/lifecycle/decay-scan` | JWT | 手动触发遗忘扫描 |
| POST | `/api/lifecycle/reflection` | JWT | 手动触发反思引擎 |
| POST | `/api/lifecycle/reconciliation` | JWT | 手动触发一致性对账 |
| POST | `/v1/memories` | API Key | 写入记忆（异步抽取） |
| GET | `/v1/memories/search?q=&topK=` | API Key | 三路混合检索 |
| GET | `/api/keys` | JWT | 服务面 API Key 管理 |

## 安全提示

- 默认凭据 `admin/admin_password` 与 `mk_dev_api_key_change_me` 仅限开发环境，生产部署必须通过 `ADMIN_PASSWORD`、`SERVICE_API_KEY`、`SECRET_KEY` 环境变量覆盖
- compose 中 Elasticsearch 关闭了安全特性，仅适合本地测试

## License

本项目基于 [Apache-2.0](LICENSE) 许可证开源——允许任何个人与商业使用、修改、分发，含显式专利授权；保留版权与许可声明即可。