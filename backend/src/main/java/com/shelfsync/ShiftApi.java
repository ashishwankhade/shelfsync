package com.shelfsync;

import static com.shelfsync.RetailData.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/branches/{branch}/shifts")
class ShiftApi {
    record Open(@NotNull @PositiveOrZero @Digits(integer=14,fraction=2) BigDecimal opening) {}
    record Close(@NotNull @PositiveOrZero @Digits(integer=14,fraction=2) BigDecimal counted,
                 @Size(max=500) String note) {}

    private final RetailData data;

    ShiftApi(RetailData data) {
        this.data = data;
    }

    @PostMapping
    @Transactional
    Map<String, Object> open(Authentication auth, @PathVariable UUID branch, @Valid @RequestBody Open body) {
        var actor = data.actor(auth);
        data.activeBranch(data.branch(actor, branch, true));
        UUID id = UUID.randomUUID();
        data.sql.update("INSERT INTO shift(id,branch_id,actor_id,opening) VALUES (?,?,?,?)", id, branch, actor.id(), body.opening());
        data.audit(actor, branch, "SHIFT_OPENED", id);
        return detail(auth, branch, id);
    }

    @GetMapping("/current")
    Map<String, Object> current(Authentication auth, @PathVariable UUID branch) {
        var actor = data.actor(auth);
        data.branch(actor, branch);
        UUID id = uuid(data.one("SELECT id FROM shift WHERE branch_id=? AND actor_id=? AND closed_at IS NULL",
            branch, actor.id()), "id");
        return detail(auth, branch, id);
    }

    @PostMapping("/{id}/close")
    @Transactional
    Map<String, Object> close(Authentication auth, @PathVariable UUID branch, @PathVariable UUID id,
                              @Valid @RequestBody Close body) {
        var actor = data.actor(auth);
        data.branch(actor, branch);
        var shift = data.one("""
            SELECT * FROM shift WHERE id=? AND branch_id=? AND closed_at IS NULL
              AND (actor_id=? OR ?<>'CASHIER') FOR UPDATE
            """, id, branch, actor.id(), actor.role());
        if (!actor.id().equals(uuid(shift, "actor_id")) && (body.note() == null || body.note().isBlank())) {
            throw bad("Add a note when closing another staff member's shift");
        }
        BigDecimal expected = money(shift, "opening");
        for (var row : payments(id)) {
            if (row.get("method").equals("CASH")) expected = expected.add(money(row, "net"));
        }
        data.sql.update("UPDATE shift SET closed_at=now(),expected=?,counted=?,note=? WHERE id=?",
            expected, body.counted(), body.note(), id);
        data.audit(actor, branch, "SHIFT_CLOSED", id);
        return detail(auth, branch, id);
    }

    @GetMapping
    List<Map<String, Object>> list(Authentication auth, @PathVariable UUID branch,
                                  @RequestParam(defaultValue="false") boolean discrepancies,
                                  @RequestParam(defaultValue="0") int offset) {
        var actor = data.actor(auth);
        actor.manager();
        data.branch(actor, branch);
        if (offset < 0) throw bad("Invalid offset");
        return data.sql.queryForList("""
            SELECT s.*,s.counted-s.expected AS difference FROM shift s WHERE branch_id=?
              AND (NOT ? OR s.counted<>s.expected) ORDER BY opened_at DESC,id LIMIT 100 OFFSET ?
            """, branch, discrepancies, offset);
    }

    @GetMapping("/{id}")
    Map<String, Object> detail(Authentication auth, @PathVariable UUID branch, @PathVariable UUID id) {
        var actor = data.actor(auth);
        data.branch(actor, branch);
        var shift = data.one("""
            SELECT s.*,s.counted-s.expected AS difference FROM shift s
            WHERE s.id=? AND s.branch_id=? AND (?<>'CASHIER' OR s.actor_id=?)
            """, id, branch, actor.role(), actor.id());
        var payments = payments(id);
        BigDecimal expected = money(shift, "expected");
        if (expected == null) {
            expected = money(shift, "opening");
            for (var row : payments) {
                if (row.get("method").equals("CASH")) expected = expected.add(money(row, "net"));
            }
        }
        return Map.of("shift", shift, "payments", payments, "expectedCash", expected);
    }

    private List<Map<String, Object>> payments(UUID shift) {
        return data.sql.queryForList("""
            WITH entries AS (
                SELECT p.method,p.amount AS sold,0::numeric AS refunded FROM payment p
                JOIN sale s ON s.id=p.sale_id WHERE s.shift_id=?
                UNION ALL
                SELECT method,0::numeric,total FROM returned_sale WHERE shift_id=?
            )
            SELECT method,sum(sold) AS sales,sum(refunded) AS refunds,sum(sold-refunded) AS net
            FROM entries GROUP BY method ORDER BY method
            """, shift, shift);
    }
}
