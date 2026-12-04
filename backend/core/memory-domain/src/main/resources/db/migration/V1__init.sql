-- V1: 初始表结构（PostgreSQL）
-- tenants / users / api_keys / memories / extraction_tasks

CREATE TABLE tenants (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name        varchar(128) NOT NULL UNIQUE,
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE users (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     uuid NOT NULL REFERENCES tenants (id),
    username      varchar(64) NOT NULL,
    password_hash varchar(128) NOT NULL,
    role          varchar(32) NOT NULL DEFAULT 'USER',
    created_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_users_tenant_username UNIQUE (tenant_id, username)
);

CREATE TABLE api_keys (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  uuid NOT NULL REFERENCES tenants (id),
    name       varchar(64) NOT NULL,
    key_hash   varchar(128) NOT NULL UNIQUE,
    revoked    boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE memories (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id      uuid NOT NULL,
    content        text NOT NULL,
    summary        text,
    source         varchar(32) NOT NULL DEFAULT 'manual',
    status         varchar(16) NOT NULL DEFAULT 'ACTIVE',
    strength       numeric(5, 2) NOT NULL DEFAULT 100.00,
    access_count   int NOT NULL DEFAULT 0,
    last_access_at timestamptz,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_memories_tenant ON memories (tenant_id, status);

CREATE TABLE extraction_tasks (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    memory_id   uuid NOT NULL REFERENCES memories (id),
    status      varchar(16) NOT NULL DEFAULT 'PENDING',
    retry_count int NOT NULL DEFAULT 0,
    result_json jsonb,
    error       text,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now()
);
