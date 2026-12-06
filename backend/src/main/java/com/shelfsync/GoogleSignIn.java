package com.shelfsync;

import static com.shelfsync.RetailData.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.Serializable;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.*;

@Configuration(proxyBeanMethods = false)
class GoogleClientConfiguration {
    @Bean
    ClientRegistrationRepository googleRegistration(
            @Value("${shelfsync.google.client-id}") String clientId,
            @Value("${shelfsync.google.client-secret}") String secret,
            @Value("${shelfsync.google.redirect-uri}") String redirect) {
        if (clientId.isBlank() && secret.isBlank()) return registrationId -> null;
        if (clientId.isBlank() || secret.isBlank()) {
            throw new IllegalStateException("Set both GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET");
        }
        return new InMemoryClientRegistrationRepository(CommonOAuth2Provider.GOOGLE.getBuilder("google")
            .clientId(clientId).clientSecret(secret).redirectUri(redirect)
            .scope("openid", "email").build());
    }
}

@Component
class GoogleSignIn {
    private static final String LINK_REQUEST = GoogleSignIn.class.getName() + ".link";
    static final String START = "/oauth2/authorization/google";
    private final RetailData data;
    private final SecurityContextRepository contexts;
    private final ClientRegistrationRepository clients;

    private record LinkRequest(SessionUser user, Instant expires) implements Serializable {}

    GoogleSignIn(RetailData data, SecurityContextRepository contexts,
                 ClientRegistrationRepository clients) {
        this.data = data;
        this.contexts = contexts;
        this.clients = clients;
    }

    // Retain the ShelfSync identity after login and discard provider tokens.
    static final OAuth2AuthorizedClientRepository NO_TOKEN_STORAGE = new OAuth2AuthorizedClientRepository() {
        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(String registration, Authentication user,
                                                                         HttpServletRequest request) {
            return null;
        }

        @Override
        public void saveAuthorizedClient(OAuth2AuthorizedClient client, Authentication user, HttpServletRequest request,
                                         HttpServletResponse response) {}

        @Override
        public void removeAuthorizedClient(String registration, Authentication user, HttpServletRequest request,
                                           HttpServletResponse response) {}
    };

    ClientRegistrationRepository clients() {
        return clients;
    }

    boolean enabled() {
        return clients.findByRegistrationId("google") != null;
    }

    Map<String, String> startLink(Authentication auth, HttpServletRequest request) {
        if (!enabled()) throw bad("Google sign-in is unavailable");
        data.actor(auth);
        var user = (SessionUser) auth.getPrincipal();
        request.getSession().setAttribute(LINK_REQUEST, new LinkRequest(user, Instant.now().plusSeconds(600)));
        return Map.of("url", START);
    }

    boolean linked(UUID staff) {
        return Boolean.TRUE.equals(data.sql.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM google_identity WHERE staff_id=?)", Boolean.class, staff));
    }

    void success(HttpServletRequest request, HttpServletResponse response, Authentication authentication) throws IOException {
        LinkRequest link = takeLink(request);
        SessionUser linkedUser = link != null ? active(link.user()) : null;
        SessionUser user = null;
        if (authentication.getPrincipal() instanceof OidcUser oidc && Boolean.TRUE.equals(oidc.getEmailVerified())) {
            if (link == null) {
                user = lookup(oidc.getSubject());
            } else if (linkedUser != null && oidc.getEmail() != null && Instant.now().isBefore(link.expires())) {
                int created = data.sql.update("""
                    INSERT INTO google_identity(subject,staff_id)
                    SELECT ?,id FROM staff WHERE id=? AND session_version=? AND active AND email=lower(?)
                    ON CONFLICT DO NOTHING
                    """, oidc.getSubject(), linkedUser.id(), linkedUser.version(), oidc.getEmail().strip());
                SessionUser identity = created == 1 ? linkedUser : lookup(oidc.getSubject());
                if (linkedUser.equals(identity)) user = linkedUser;
            }
        }

        save(request, response, user == null ? linkedUser : user);
        if (link != null && linkedUser != null) {
            response.sendRedirect(user == null ? "/account?google=link-failed" : "/account?google=linked");
        } else {
            response.sendRedirect(user == null ? "/sign-in?google=unlinked" : "/register");
        }
    }

    void failure(HttpServletRequest request, HttpServletResponse response, Exception failure) throws IOException {
        LinkRequest link = takeLink(request);
        SessionUser user = link == null ? null : active(link.user());
        save(request, response, user);
        response.sendRedirect(user == null ? "/sign-in?google=failed" : "/account?google=link-failed");
    }

    private SessionUser lookup(String subject) {
        var rows = data.sql.queryForList("""
            SELECT s.id,s.session_version FROM google_identity g JOIN staff s ON s.id=g.staff_id
            WHERE g.subject=? AND s.active
            """, subject);
        if (rows.isEmpty()) return null;
        var user = rows.getFirst();
        return new SessionUser(uuid(user, "id"), (Integer) user.get("session_version"));
    }

    private SessionUser active(SessionUser user) {
        return Boolean.TRUE.equals(data.sql.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM staff WHERE id=? AND session_version=? AND active)
            """, Boolean.class, user.id(), user.version())) ? user : null;
    }

    private LinkRequest takeLink(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null) return null;
        LinkRequest link = (LinkRequest) session.getAttribute(LINK_REQUEST);
        session.removeAttribute(LINK_REQUEST);
        return link;
    }

    private void save(HttpServletRequest request, HttpServletResponse response, SessionUser user) {
        var context = SecurityContextHolder.createEmptyContext();
        if (user != null) {
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
        }
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
    }
}

@RestController
@RequestMapping("/api/v1/auth")
class GoogleSignInApi {
    private final GoogleSignIn google;
    private final RetailData data;

    GoogleSignInApi(GoogleSignIn google, RetailData data) {
        this.google = google;
        this.data = data;
    }

    @GetMapping("/providers")
    Map<String, Boolean> providers() {
        return Map.of("google", google.enabled());
    }

    @GetMapping("/google/link")
    Map<String, Boolean> linked(Authentication auth) {
        return Map.of("linked", google.linked(data.actor(auth).id()));
    }

    @PostMapping("/google/link")
    Map<String, String> startLink(Authentication auth, HttpServletRequest request) {
        return google.startLink(auth, request);
    }
}
