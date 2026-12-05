package com.group11.qaryati.auth;

import java.util.List;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import com.group11.qaryati.config.QaryatiProperties;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public FilterRegistrationBean<BearerTokenFilter> bearerRegistration(BearerTokenFilter filter) {
        // Run only inside Spring Security, after its context has been established.
        var registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<RateLimitingFilter> rateLimitRegistration(RateLimitingFilter filter) {
        var registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(QaryatiProperties properties) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(properties.cors().allowedOrigins());
        config.setAllowedMethods(properties.cors().allowedMethods());
        config.setAllowCredentials(properties.cors().allowCredentials());
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Qaryati-Request",
                "X-Correlation-ID", "X-Request-ID"));
        config.setExposedHeaders(List.of("X-Correlation-ID", "Retry-After"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
            BearerTokenFilter bearerFilter,
            RateLimitingFilter rateLimitingFilter,
            CorsConfigurationSource corsConfigurationSource) throws Exception {
        http
            // Sessions come from a bearer header or an HttpOnly cookie. BearerTokenFilter applies CSRF rules to the cookie.
            .csrf(csrf -> csrf.disable())
            .cors(cors -> cors.configurationSource(corsConfigurationSource))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .formLogin(form -> form.disable())
            .httpBasic(basic -> basic.disable())
            .logout(logout -> logout.disable())
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers(HttpMethod.GET, "/", "/index.html", "/villages.html", "/village.html", "/review.html", "/map.html",
                        "/compare.html", "/favorites.html", "/about.html", "/admin.html", "/community.html", "/identity.html", "/photos.html", "/images/**",
                        "/favicon.ico", "/css/**", "/js/**", "/assets/*/css/**", "/assets/*/js/**",
                        "/api/v1/villages/**", "/api/v1/statistics/overview",
                        "/api/v1/auth/session", "/actuator/health", "/actuator/info", "/healthz").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/register",
                        "/api/v1/auth/login").permitAll()
                .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/v1/community/localities", "/api/v1/community/localities/*",
                        "/api/v1/community/localities/*/ambassadors", "/api/v1/community/ambassadors", "/api/v1/community/posts",
                        "/api/v1/community/posts/*/replies", "/api/v1/community/profiles/*",
                        "/api/v1/community/localities/*/members").permitAll()
                .requestMatchers("/api/v1/community/**").authenticated()
                .requestMatchers("/api/v1/auth/me", "/api/v1/auth/logout", "/api/v1/auth/password",
                        "/api/v1/auth/sessions", "/api/v1/edit-requests/**", "/api/v1/quality/**", "/api/v1/photo-submissions", "/api/v1/photo-submissions/**").authenticated()
                .anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                    .authenticationEntryPoint((req, res, ex) -> {
                        com.group11.qaryati.common.SecurityErrors.write(req, res, HttpServletResponse.SC_UNAUTHORIZED, "Authentication required");
                    })
                    .accessDeniedHandler((req, res, ex) -> {
                        com.group11.qaryati.common.SecurityErrors.write(req, res, HttpServletResponse.SC_FORBIDDEN, "Access denied");
                    }))
                .addFilterBefore(bearerFilter, CorsFilter.class)
            .addFilterBefore(rateLimitingFilter, BearerTokenFilter.class);
        return http.build();
    }
}
