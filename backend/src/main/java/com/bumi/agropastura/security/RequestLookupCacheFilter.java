package com.bumi.agropastura.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Opens a {@link RequestLookupCache} scope per HTTP request and clears it in finally. */
@Component
public class RequestLookupCacheFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        RequestLookupCache.begin();
        try {
            chain.doFilter(request, response);
        } finally {
            RequestLookupCache.end();
        }
    }
}
