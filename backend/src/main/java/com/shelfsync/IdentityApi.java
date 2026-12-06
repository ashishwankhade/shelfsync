package com.shelfsync;

import static com.shelfsync.RetailData.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class IdentityApi {
    record Provision(@NotBlank @Size(max=160) String businessName, @Pattern(regexp="[A-Z]{3}") @NotNull String currency,
                     @NotBlank @Size(max=160) String name, @NotBlank @Email @Size(max=254) String email,
                     @NotBlank @Size(min=12,max=72) String password) {}
    record Login(@NotBlank @Email @Size(max=254) String email, @NotBlank @Size(max=72) String password) {}
    record Recover(@NotBlank @Email @Size(max=254) String email) {}
    record Password(@NotBlank @Size(max=128) String token, @NotBlank @Size(min=12,max=72) String password) {}
    record Invite(@NotBlank @Email @Size(max=254) String email, @NotBlank @Size(max=160) String name,
                  @NotNull IdentityService.Role role, @NotNull @Size(max=500) List<@NotNull UUID> branches) {}
    record Update(@NotNull IdentityService.Role role, boolean active,
                  @NotNull @Size(max=500) List<@NotNull UUID> branches) {}

    private final RetailData data;
    private final IdentityService identity;
    private final SecurityContextRepository contexts;
    private final String provisionKey;

    IdentityApi(RetailData data, IdentityService identity, SecurityContextRepository contexts,
                @Value("${shelfsync.provisioning-key}") String provisionKey) {
        this.data = data;
        this.identity = identity;
        this.contexts = contexts;
        this.provisionKey = provisionKey;
    }

    @GetMapping("/auth/csrf")
    Map<String, String> csrf(CsrfToken token, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @PostMapping("/provisioning")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, UUID> provision(@RequestHeader("X-Provisioning-Key") String key, @Valid @RequestBody Provision body) {
        if (provisionKey.length() < 32 || !MessageDigest.isEqual(provisionKey.getBytes(StandardCharsets.UTF_8),
            key.getBytes(StandardCharsets.UTF_8))) throw forbidden();
        return identity.provision(body.businessName(), body.currency(), body.name(), body.email(), body.password());
    }

    @PostMapping("/auth/login")
    Map<String, ?> login(@Valid @RequestBody Login body, HttpServletRequest request, HttpServletResponse response) {
        var user = identity.authenticate(body.email(), body.password());
        request.getSession(true);
        request.changeSessionId();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        return me(context.getAuthentication());
    }

    @GetMapping("/auth/me")
    Map<String, Object> me(Authentication auth) {
        var actor = data.actor(auth);
        return data.one("""
            SELECT s.id,s.business_id,s.name,s.email,s.role,b.currency,b.name AS business_name
            FROM staff s JOIN business b ON b.id=s.business_id WHERE s.id=?
            """, actor.id());
    }

    @PostMapping("/auth/recover")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void recover(@Valid @RequestBody Recover body) {
        var delivery = identity.recover(body.email());
        try {
            identity.send(delivery);
        } catch (org.springframework.web.server.ResponseStatusException e) {
            org.slf4j.LoggerFactory.getLogger(IdentityApi.class).warn("Password recovery email could not be delivered");
        }
    }

    @PostMapping("/auth/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@Valid @RequestBody Password body) {
        identity.consume(body.token(), body.password(), "RESET");
    }

    @PostMapping("/auth/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void accept(@Valid @RequestBody Password body) {
        identity.consume(body.token(), body.password(), "INVITE");
    }

    @PostMapping("/staff/invite")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void invite(Authentication auth, @Valid @RequestBody Invite body) {
        identity.send(identity.invite(data.actor(auth), body.email(), body.name(), body.role(), body.branches()));
    }

    @PostMapping("/staff/{id}/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void resend(Authentication auth, @PathVariable UUID id) {
        identity.send(identity.resend(data.actor(auth), id));
    }

    @PutMapping("/staff/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void update(Authentication auth, @PathVariable UUID id, @Valid @RequestBody Update body) {
        identity.update(data.actor(auth), id, body.role(), body.active(), body.branches());
    }

    @GetMapping("/staff")
    List<Map<String, Object>> staff(Authentication auth) {
        var actor = data.actor(auth);
        actor.owner();
        return data.sql.queryForList("""
            SELECT s.id,s.name,s.email,s.role,s.active,(s.password_hash='') AS invited,
                COALESCE(string_agg(a.branch_id::text,',' ORDER BY a.branch_id),'') AS branch_ids
            FROM staff s LEFT JOIN assignment a ON a.staff_id=s.id
            WHERE s.business_id=? GROUP BY s.id ORDER BY s.name,s.id
            """, actor.business());
    }
}
