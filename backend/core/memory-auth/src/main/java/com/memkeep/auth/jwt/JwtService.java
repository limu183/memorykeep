package com.memkeep.auth.jwt;

import com.memkeep.auth.AuthPrincipal;
import com.memkeep.auth.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

    private final SecretKey key;
    private final long ttlMinutes;

    public JwtService(AppProperties props) {
        this.key = io.jsonwebtoken.security.Keys.hmacShaKeyFor(
                props.getSecurity().getJwtSecret().getBytes(StandardCharsets.UTF_8));
        this.ttlMinutes = props.getSecurity().getJwtTtlMinutes();
    }

    public String generate(UUID userId, UUID tenantId, String role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(userId.toString())
                .claim("tenantId", tenantId.toString())
                .claim("role", role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttlMinutes, ChronoUnit.MINUTES)))
                .signWith(key)
                .compact();
    }

    public AuthPrincipal parse(String token) {
        Claims claims = Jwts.parser().verifyWith(key).build()
                .parseSignedClaims(token).getPayload();
        return new AuthPrincipal(
                UUID.fromString(claims.get("tenantId", String.class)),
                UUID.fromString(claims.getSubject()),
                claims.get("role", String.class));
    }

    public long ttlSeconds() {
        return ttlMinutes * 60;
    }
}
