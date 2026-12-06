package com.shelfsync;

import static com.shelfsync.RetailData.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/customers")
class CustomersApi {
    record Customer(@NotBlank @Size(max=160) String name, @Email @Size(max=254) String email,
                    @Size(max=40) String phone, @NotNull Boolean active) {}

    private final RetailData data;

    CustomersApi(RetailData data) {
        this.data = data;
    }

    @GetMapping
    List<Map<String, Object>> list(Authentication auth, @RequestParam(defaultValue="") String q,
                                  @RequestParam(defaultValue="0") int offset) {
        var actor = data.actor(auth);
        if (offset < 0 || q.length() > 160) throw bad("Invalid search or offset");
        return data.sql.queryForList("""
            SELECT id,name,email,phone,active FROM customer
            WHERE business_id=? AND (active OR ?<>'CASHIER') AND
              (strpos(lower(name),lower(?))>0 OR email=? OR phone=?)
            ORDER BY name,id LIMIT 100 OFFSET ?
            """, actor.business(), actor.role(), q, q, q, offset);
    }

    @PostMapping
    @Transactional
    Map<String, Object> create(Authentication auth, @Valid @RequestBody Customer body) {
        var actor = data.actor(auth);
        UUID id = UUID.randomUUID();
        data.sql.update("INSERT INTO customer(id,business_id,name,email,phone,active) VALUES (?,?,?,?,?,?)",
            id, actor.business(), body.name().strip(), body.email(), body.phone(), body.active());
        data.audit(actor, null, "CUSTOMER_CREATED", id);
        return customer(actor, id);
    }

    @PutMapping("/{id}")
    @Transactional
    Map<String, Object> update(Authentication auth, @PathVariable UUID id, @Valid @RequestBody Customer body) {
        var actor = data.actor(auth);
        actor.manager();
        customer(actor, id);
        data.sql.update("UPDATE customer SET name=?,email=?,phone=?,active=? WHERE id=? AND business_id=?",
            body.name().strip(), body.email(), body.phone(), body.active(), id, actor.business());
        data.audit(actor, null, "CUSTOMER_UPDATED", id);
        return customer(actor, id);
    }

    @GetMapping("/{id}/sales")
    List<Map<String, Object>> purchases(Authentication auth, @PathVariable UUID id,
                                      @RequestParam(defaultValue="0") int offset) {
        var actor = data.actor(auth);
        actor.manager();
        customer(actor, id);
        if (offset < 0) throw bad("Invalid offset");
        return data.sql.queryForList("""
            SELECT s.id,s.branch_id,s.receipt,s.business_date,s.total,s.currency
            FROM sale s JOIN branch b ON b.id=s.branch_id
            WHERE s.customer_id=? AND b.business_id=? AND (?='OWNER' OR EXISTS (
                SELECT 1 FROM assignment a WHERE a.staff_id=? AND a.branch_id=b.id))
            ORDER BY s.business_date DESC,s.receipt DESC LIMIT 100 OFFSET ?
            """, id, actor.business(), actor.role(), actor.id(), offset);
    }

    private Map<String, Object> customer(Actor actor, UUID id) {
        return data.one("SELECT id,name,email,phone,active FROM customer WHERE id=? AND business_id=?",
            id, actor.business());
    }
}
