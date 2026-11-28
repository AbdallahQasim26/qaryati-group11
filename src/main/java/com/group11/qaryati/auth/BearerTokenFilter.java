package com.group11.qaryati.auth;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class BearerTokenFilter extends OncePerRequestFilter {
    static final String CSRF_HEADER = "X-Qaryati-Request";
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final SessionService sessions;
    private final SessionCookies cookies;
    private final URI publicOrigin;

    public BearerTokenFilter(SessionService sessions, SessionCookies cookies) {
        this(sessions, cookies, "");
    }

    @org.springframework.beans.factory.annotation.Autowired
    public BearerTokenFilter(SessionService sessions, SessionCookies cookies,
            @org.springframework.beans.factory.annotation.Value("${qaryati.auth.public-origin:}") String publicOrigin) {
        this.sessions = sessions;
        this.cookies = cookies;
        this.publicOrigin = publicOrigin.isBlank() ? null : URI.create(publicOrigin);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            // An explicit token is the whole answer: a bad one never falls back to the cookie.
            sessions.findUser(header.substring(7).trim()).ifPresent(this::authenticate);
        } else {
            String token = cookies.read(request).orElse(null);
            if (token != null) {
                var user = sessions.findUser(token);
                if (user.isEmpty()) {
                    // Expired or revoked: the visitor simply continues as anonymous.
                    cookies.clear(request, response);
                } else if (!SAFE_METHODS.contains(request.getMethod()) && !isSameSiteRequest(request)) {
                    com.group11.qaryati.common.SecurityErrors.write(request,response,HttpServletResponse.SC_FORBIDDEN,"Cross-site request refused");
                    return;
                } else {
                    authenticate(user.get());
                }
            }
        }
        chain.doFilter(request, response);
    }

    /**
     * CSRF protection for cookie sessions. A cross-site page cannot add a custom header without a
     * CORS preflight, which this application never approves, and SameSite=Strict is the second layer.
     */
    private boolean isSameSiteRequest(HttpServletRequest request) {
        if (!"1".equals(request.getHeader(CSRF_HEADER))) return false;
        String origin = request.getHeader("Origin");
        if (origin != null) {
            return matchesRequestOrigin(origin, request);
        }
        String referer = request.getHeader("Referer");
        if (referer != null && !referer.isBlank()) {
            return matchesRequestOrigin(referer, request);
        }
        return true;
    }

    private boolean matchesRequestOrigin(String candidate, HttpServletRequest request) {
        try {
            URI uri = URI.create(candidate);
            String scheme = publicOrigin == null ? request.getScheme() : publicOrigin.getScheme();
            String host = publicOrigin == null ? request.getServerName() : publicOrigin.getHost();
            int expectedPort = publicOrigin == null ? request.getServerPort() : 443;
            if (!scheme.equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null
                    || (candidate.equals(request.getHeader("Origin"))
                            && (!uri.getRawPath().isEmpty() || uri.getRawQuery() != null || uri.getRawFragment() != null))) {
                return false;
            }
            int port = uri.getPort() != -1 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
            return host.equalsIgnoreCase(uri.getHost()) && expectedPort == port;
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private void authenticate(ApiPrincipal user) {
        var auth = new UsernamePasswordAuthenticationToken(user, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + user.role())));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }
}
