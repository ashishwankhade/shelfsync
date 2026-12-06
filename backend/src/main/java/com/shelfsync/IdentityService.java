package com.shelfsync;

import static com.shelfsync.RetailData.*;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class IdentityService {
    enum Role { OWNER, MANAGER, CASHIER }

    record Delivery(String email, String purpose, String token) {}

    private final RetailData data;
    private final PasswordEncoder passwords;
    private final ObjectProvider<JavaMailSender> mail;
    private final String publicUrl;
    private final String from;
    private final String dummyHash;
    private final SecureRandom random = new SecureRandom();

    IdentityService(RetailData data, PasswordEncoder passwords, ObjectProvider<JavaMailSender> mail,
                    @Value("${shelfsync.public-url}") String publicUrl,
                    @Value("${shelfsync.mail-from}") String from) {
        this.data = data;
        this.passwords = passwords;
        this.mail = mail;
        this.publicUrl = publicUrl;
        this.from = from;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public Map<String, UUID> provision(String businessName, String currency, String name, String email, String password) {
        UUID business = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        try {
            if (Currency.getInstance(currency).getDefaultFractionDigits() != 2) {
                throw bad("The pilot currently supports currencies with two decimal places");
            }
        } catch (IllegalArgumentException e) {
            throw bad("Use a valid currency code");
        }
        data.sql.update("INSERT INTO business VALUES (?,?,?)", business, businessName, currency);
        data.sql.update("""
            INSERT INTO staff(id,business_id,email,name,password_hash,role) VALUES (?,?,?,?,?,'OWNER')
            """, owner, business, email(email), name, encode(password));
        data.audit(new Actor(owner, business, "OWNER"), null, "BUSINESS_CREATED", business);
        return Map.of("businessId", business, "ownerId", owner);
    }

    SessionUser authenticate(String email, String password) {
        var rows = data.sql.queryForList("""
            SELECT id,password_hash,session_version FROM staff WHERE email=? AND active AND password_hash<>''
            """, email(email));
        String hash = rows.isEmpty() ? dummyHash : (String) rows.getFirst().get("password_hash");
        if (password.getBytes(StandardCharsets.UTF_8).length > 72 || !passwords.matches(password, hash) || rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }
        return new SessionUser(uuid(rows.getFirst(), "id"), (Integer) rows.getFirst().get("session_version"));
    }

    @Transactional
    public Delivery invite(Actor actor, String email, String name, Role role, List<UUID> branches) {
        actor.owner();
        if (role == Role.OWNER) throw bad("Choose manager or cashier for a staff invitation");
        UUID id = UUID.randomUUID();
        data.sql.update("""
            INSERT INTO staff(id,business_id,email,name,password_hash,role) VALUES (?,?,?,?,'',?)
            """, id, actor.business(), email(email), name, role.name());
        assign(actor, id, role, branches);
        data.audit(actor, null, "STAFF_INVITED", id);
        return token(id, email(email), "INVITE");
    }

    @Transactional
    public Delivery resend(Actor actor, UUID id) {
        actor.owner();
        var staff = data.one("""
            SELECT email FROM staff WHERE business_id=? AND id=? AND active AND password_hash='' FOR UPDATE
            """, actor.business(), id);
        return token(id, (String) staff.get("email"), "INVITE");
    }

    @Transactional
    public void update(Actor actor, UUID id, Role role, boolean active, List<UUID> branches) {
        actor.owner();
        data.one("SELECT id FROM staff WHERE business_id=? AND id=? AND role<>'OWNER' FOR UPDATE",
            actor.business(), id);
        assign(actor, id, role, branches);
        data.sql.update("UPDATE staff SET role=?,active=?,session_version=session_version+1 WHERE id=?", role.name(), active, id);
        data.audit(actor, null, "STAFF_UPDATED", id);
    }

    @Transactional
    public Delivery recover(String email) {
        var rows = data.sql.queryForList("""
            SELECT id FROM staff WHERE email=? AND active AND password_hash<>'' FOR UPDATE
            """, email(email));
        return rows.isEmpty() ? null : token(uuid(rows.getFirst(), "id"), email(email), "RESET");
    }

    @Transactional
    public void consume(String token, String password, String purpose) {
        String hash = encode(password);
        String digest = digest(token);
        var row = data.one("""
            SELECT s.id FROM staff s JOIN staff_token t ON t.staff_id=s.id
            WHERE t.digest=? AND t.purpose=? AND t.expires_at>now() AND s.active FOR UPDATE OF s
            """, digest, purpose);
        UUID id = uuid(row, "id");
        int consumed = data.sql.update("""
            DELETE FROM staff_token WHERE digest=? AND purpose=? AND expires_at>now()
            """, digest, purpose);
        if (consumed != 1) throw bad("Link is expired or has already been used");
        data.sql.update("UPDATE staff SET password_hash=?,session_version=session_version+1 WHERE id=?", hash, id);
        data.sql.update("DELETE FROM staff_token WHERE staff_id=?", id);
    }

    void send(Delivery delivery) {
        if (delivery == null) return;
        JavaMailSender sender = mail.getIfAvailable();
        if (sender == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Email delivery is unavailable");
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(delivery.email());
        boolean invite = delivery.purpose().equals("INVITE");
        message.setSubject(invite ? "Join ShelfSync" : "Reset your ShelfSync password");
        message.setText("Open " + publicUrl + (invite ? "/accept-invite" : "/reset-password")
            + "#token=" + delivery.token());
        try {
            sender.send(message);
        } catch (MailException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Email delivery is unavailable");
        }
    }

    private Delivery token(UUID id, String email, String purpose) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        data.sql.update("DELETE FROM staff_token WHERE staff_id=? AND purpose=?", id, purpose);
        data.sql.update("""
            INSERT INTO staff_token(digest,staff_id,purpose,expires_at) VALUES (?,?,?,now()+interval '1 hour')
            """, digest(token), id, purpose);
        return new Delivery(email, purpose, token);
    }

    private void assign(Actor actor, UUID id, Role role, List<UUID> branches) {
        if (role == Role.OWNER || (role == Role.CASHIER && branches.size() != 1)
                || branches.stream().distinct().count() != branches.size()) {
            throw bad("Provide distinct branch assignments and exactly one branch for a cashier");
        }
        data.sql.update("DELETE FROM assignment WHERE staff_id=?", id);
        for (UUID branch : branches) {
            data.activeBranch(data.branch(actor, branch, true));
            data.sql.update("INSERT INTO assignment VALUES (?,?)", id, branch);
        }
    }

    private String encode(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) throw bad("Password exceeds 72 UTF-8 bytes");
        return passwords.encode(password);
    }

    private static String email(String value) {
        return value.strip().toLowerCase(Locale.ROOT);
    }
}
