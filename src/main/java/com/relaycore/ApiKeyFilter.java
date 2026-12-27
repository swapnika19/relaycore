package com.relaycore;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
class ApiKeyFilter extends OncePerRequestFilter {
    private final byte[] key;
    ApiKeyFilter(@Value("${relay.api-key}") String key) {
        if (key.isBlank()) throw new IllegalStateException("API_KEY is empty");
        this.key = key.getBytes();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String given = req.getHeader("X-API-Key");
        boolean open = req.getRequestURI().equals("/health");
        if (!open && (given == null || !MessageDigest.isEqual(key, given.getBytes()))) {
            res.sendError(401);
            return;
        }
        chain.doFilter(req, res);
    }
}
