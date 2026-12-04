package com.memkeep.auth;

import java.util.UUID;

/**
 * 认证主体（JWT 管理面 / API Key 服务面通用）。
 * 服务面调用时 userId 为 null。
 */
public record AuthPrincipal(UUID tenantId, UUID userId, String role) {
}
