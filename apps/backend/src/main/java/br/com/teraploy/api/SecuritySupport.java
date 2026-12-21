package br.com.teraploy.api;

import static br.com.teraploy.api.Api.*;
import static br.com.teraploy.api.Db.*;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.*;

@Component
final class SecuritySupport {
    private final Db db;
    private final Crypto crypto;

    SecuritySupport(Db db, Crypto crypto) {
        this.db = db;
        this.crypto = crypto;
    }

    String sessionCookie() {
        return (crypto.secure ? "__Host-" : "") + "teraploy_session";
    }

    String contextCookie() {
        return (crypto.secure ? "__Host-" : "") + "teraploy_context";
    }

    String cookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) return "";
        for (var cookie : request.getCookies()) {
            if (name.equals(cookie.getName()) && Crypto.tokenFormat(cookie.getValue()))
                return cookie.getValue();
        }
        return "";
    }

    void writeCookie(HttpServletResponse response, String name, String value, Duration age) {
        response.addHeader(
                HttpHeaders.SET_COOKIE,
                ResponseCookie.from(name, value)
                        .maxAge(age)
                        .path("/")
                        .httpOnly(true)
                        .secure(crypto.secure)
                        .sameSite("Lax")
                        .build()
                        .toString());
    }

    String csrf(HttpServletRequest request, String nonce) {
        return crypto.sign("csrf", nonce + "." + cookie(request, sessionCookie()));
    }

    void verifyCsrf(HttpServletRequest request) {
        String context = cookie(request, contextCookie());
        if (!crypto.origin.equals(request.getHeader(HttpHeaders.ORIGIN))
                || context.isEmpty()
                || !Crypto.same(csrf(request, context), request.getHeader("X-CSRF-Token"))) {
            throw problem(403, "CSRF_INVALID", "Origem ou token CSRF inválido.");
        }
    }

    Actor find(String hash) {
        if (hash == null) return null;
        var row =
                db.one(
                        """
select u.id,u.email,u.admin,u.display_name
  from session s join app_user u on u.id=s.user_id
 where s.hash=? and s.expires_at>now() and s.seen_at>now()-interval '30 minutes' and u.active
   and s.mfa
""",
                        hash);
        return row == null
                ? null
                : new Actor(
                        str(row, "id"), str(row, "email"), flag(row, "admin"), str(row, "displayName"));
    }

    Actor actor(HttpServletRequest request) {
        var actor = find((String) request.getAttribute(SESSION_HASH));
        if (actor == null) throw unauthenticated();
        return actor;
    }

    void touch(String hash) {
        db.update(
                "update session set seen_at=now() where hash=? and seen_at<now()-interval '1"
                        + " minute'",
                hash);
    }

    void revokeUser(String userId) {
        db.update("update app_user set auth_version=auth_version+1 where id=?", userId);
        db.update("delete from session where user_id=?", userId);
        db.update("delete from challenge where user_id=?", userId);
    }

    void rate(String label, int maximum) {
        long window = 600;
        long now = java.time.Instant.now().getEpochSecond();
        long bucket = now / window;
        String key = crypto.sign("rate", label + ":" + bucket);
        var row =
                db.one(
                        """
                        insert into rate_bucket(key,count,expires_at) values (?,1,to_timestamp(?))
                        on conflict(key) do update set count=least(rate_bucket.count+1,?)
                        returning count
                        """,
                        key,
                        (bucket + 1) * window,
                        maximum + 1);
        if (num(row, "count") > maximum) {
            throw new Problem(
                    429,
                    "RATE_LIMIT",
                    "Aguarde antes de tentar novamente.",
                    (int) ((bucket + 1) * window - now));
        }
    }

    static Problem unauthenticated() {
        return problem(401, "UNAUTHENTICATED", "Sessão inválida ou expirada.");
    }

    static String requestId(HttpServletRequest request) {
        return (String) request.getAttribute(REQUEST_ID);
    }
}

@Configuration
class SecurityConfiguration {
    private static final Set<String> SAFE = Set.of("GET", "HEAD", "OPTIONS");
    private static final String[] ANONYMOUS_POST = {
        "/auth/login",
        "/github/start",
        "/github/complete",
        "/gitlab/start",
        "/gitlab/complete",
        "/auth/mfa/setup",
        "/auth/mfa/confirm",
        "/auth/mfa/verify",
        "/auth/mfa/email/send",
        "/auth/mfa/email/verify",
        "/auth/invitations/accept",
        "/auth/password-reset/confirm"
    };

    @Bean
    PasswordEncoder passwordEncoder() {
        return new Argon2PasswordEncoder(16, 32, 1, 19456, 2);
    }

    @Bean
    SecurityFilterChain filterChain(
            HttpSecurity http, SecuritySupport security, ObjectMapper mapper) throws Exception {
        var paths = PathPatternRequestMatcher.withDefaults();
        return http.csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(
                        errors ->
                                errors.authenticationEntryPoint(
                                                (req, res, ignored) ->
                                                        SecuritySupport.unauthenticated()
                                                                .write(req, res, mapper))
                                        .accessDeniedHandler(
                                                (req, res, ignored) ->
                                                        problem(403, "FORBIDDEN", "Acesso negado.")
                                                                .write(req, res, mapper)))
                .authorizeHttpRequests(
                        rules -> {
                            rules.requestMatchers(
                                            paths.matcher(HttpMethod.GET, "/v3/api-docs/**"),
                                            paths.matcher(HttpMethod.GET, "/swagger-ui/**"),
                                            paths.matcher(HttpMethod.GET, "/swagger-ui.html"),
                                            paths.matcher(HttpMethod.GET, PREFIX + "/auth/context"),
                                            paths.matcher(HttpMethod.GET, PREFIX + "/health/live"),
                                            paths.matcher(HttpMethod.GET, PREFIX + "/health/ready"))
                                    .permitAll();
                            for (String path : ANONYMOUS_POST)
                                rules.requestMatchers(paths.matcher(HttpMethod.POST, PREFIX + path))
                                        .permitAll();
                            rules.requestMatchers(paths.matcher(PREFIX + "/**"))
                                    .authenticated()
                                    .anyRequest()
                                    .denyAll();
                        })
                .addFilterBefore(
                        new OncePerRequestFilter() {
                            @Override
                            protected void doFilterInternal(
                                    HttpServletRequest req,
                                    HttpServletResponse res,
                                    FilterChain chain)
                                    throws IOException, ServletException {
                                req.setAttribute(REQUEST_ID, newId());
                                res.setHeader("X-Request-Id", SecuritySupport.requestId(req));
                                res.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
                                res.setHeader("Referrer-Policy", "no-referrer");
                                try {
                                    if (!SAFE.contains(req.getMethod())) {
                                        security.verifyCsrf(req);
                                        security.rate("write:" + req.getRemoteAddr(), 300);
                                    }
                                    String raw = security.cookie(req, security.sessionCookie());
                                    if (!raw.isEmpty()) {
                                        String hash = Crypto.digest(raw);
                                        Actor actor = security.find(hash);
                                        if (actor != null) {
                                            req.setAttribute(SESSION_HASH, hash);
                                            security.touch(hash);
                                            SecurityContextHolder.getContext()
                                                    .setAuthentication(
                                                            UsernamePasswordAuthenticationToken
                                                                    .authenticated(
                                                                            actor, null,
                                                                            List.of()));
                                        }
                                    }
                                } catch (Problem failure) {
                                    failure.write(req, res, mapper);
                                    return;
                                } catch (RuntimeException failure) {
                                    LoggerFactory.getLogger(getClass())
                                            .error(
                                                    "Falha no filtro {}",
                                                    SecuritySupport.requestId(req));
                                    problem(500, "INTERNAL_ERROR", "Erro interno.")
                                            .write(req, res, mapper);
                                    return;
                                }
                                chain.doFilter(req, res);
                            }
                        },
                        AnonymousAuthenticationFilter.class)
                .build();
    }
}
