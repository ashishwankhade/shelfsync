package com.shelfsync;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class RetailData {
    final JdbcTemplate sql;

    RetailData(JdbcTemplate sql) {
        this.sql = sql;
    }

    record Actor(UUID id, UUID business, String role) {
        void owner() {
            if (!role.equals("OWNER")) throw forbidden();
        }

        void manager() {
            if (role.equals("CASHIER")) throw forbidden();
        }
    }

    record SessionUser(UUID id, int version) implements java.security.Principal, java.io.Serializable {
        @Override
        public String getName() {
            return id.toString();
        }
    }

    Actor actor(Authentication auth) {
        if (!(auth.getPrincipal() instanceof SessionUser user)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in again");
        }
        var rows = sql.queryForList("""
            SELECT id,business_id,role FROM staff WHERE id=? AND active AND session_version=?
            """, user.id(), user.version());
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in again");
        var row = rows.getFirst();
        return new Actor(uuid(row, "id"), uuid(row, "business_id"), (String) row.get("role"));
    }

    Map<String, Object> branch(Actor actor, UUID id) {
        return branch(actor, id, false);
    }

    Map<String, Object> branch(Actor actor, UUID id, boolean lock) {
        return one("""
            SELECT b.* FROM branch b WHERE b.id=? AND b.business_id=?
              AND (?='OWNER' OR EXISTS (
                  SELECT 1 FROM assignment a WHERE a.branch_id=b.id AND a.staff_id=?))
            """ + (lock ? " FOR SHARE OF b" : ""), id, actor.business(), actor.role(), actor.id());
    }

    void activeBranch(Map<String, Object> branch) {
        if (!Boolean.TRUE.equals(branch.get("active"))) throw conflict("Branch is inactive");
    }

    Map<String, Object> one(String query, Object... args) {
        List<Map<String, Object>> result = sql.queryForList(query, args);
        if (result.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Record unavailable");
        return result.getFirst();
    }

    void audit(Actor actor, UUID branch, String action, UUID entity) {
        sql.update("INSERT INTO audit_event(id,business_id,branch_id,actor_id,action,entity_id) VALUES (?,?,?,?,?,?)",
            UUID.randomUUID(), actor.business(), branch, actor.id(), action, entity);
    }

    static UUID uuid(Map<String, Object> row, String key) {
        return (UUID) row.get(key);
    }

    static BigDecimal money(Map<String, Object> row, String key) {
        return (BigDecimal) row.get(key);
    }

    static LocalDate date(Map<String, Object> branch) {
        return LocalDate.now(ZoneId.of((String) branch.get("zone")));
    }

    static String digest(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    static ResponseStatusException forbidden() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "Permission denied");
    }
}
