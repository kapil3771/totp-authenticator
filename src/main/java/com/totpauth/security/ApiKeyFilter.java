package com.totpauth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.totpauth.config.SecurityProperties;
import com.totpauth.dto.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

/**
 * Optional shared-secret protection for the management API. Enable it by setting TOTP_API_KEY.
 * When unset, the API is open so the local demo works out of the box; production deployments
 * should set this value or place the service behind an authenticated gateway.
 */
@Component
public class ApiKeyFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-API-Key";

    private final String expectedKey;
    private final ObjectMapper objectMapper;

    public ApiKeyFilter(SecurityProperties properties, ObjectMapper objectMapper) {
        this.expectedKey = properties.apiKey();
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !StringUtils.hasText(expectedKey) || !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String provided = request.getHeader(HEADER);
        if (provided != null && MessageDigest.isEqual(
                provided.getBytes(StandardCharsets.UTF_8),
                expectedKey.getBytes(StandardCharsets.UTF_8))) {
            filterChain.doFilter(request, response);
            return;
        }

        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiError error = new ApiError(Instant.now(), HttpStatus.UNAUTHORIZED.value(),
                "Unauthorized", "INVALID_API_KEY", "A valid X-API-Key header is required",
                request.getRequestURI(), null);
        objectMapper.writeValue(response.getWriter(), error);
    }
}
