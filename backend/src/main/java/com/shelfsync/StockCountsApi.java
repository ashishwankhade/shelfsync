package com.shelfsync;

import static com.shelfsync.RetailData.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/branches/{branch}/stock-counts")
class StockCountsApi {
    record CountLine(@NotNull UUID productId, @NotNull @PositiveOrZero Long expected,
                     @NotNull @PositiveOrZero @Max(1000000000) Long counted) {}
    record Count(@NotBlank @Size(max=500) String note, @NotEmpty @Size(max=200) List<@NotNull @Valid CountLine> lines) {}
    enum Decision { POSTED, REJECTED }

    private final RetailData data;
    private final Inventory inventory;

    StockCountsApi(RetailData data, Inventory inventory) {
        this.data = data;
        this.inventory = inventory;
    }

    @PostMapping
    @Transactional
    Map<String, Object> submit(Authentication auth, @PathVariable UUID branch, @Valid @RequestBody Count body) {
        var actor = data.actor(auth);
        data.activeBranch(data.branch(actor, branch, true));
        if (body.lines().stream().map(CountLine::productId).distinct().count() != body.lines().size()) {
            throw bad("Each product can appear once in a count");
        }
        UUID id = UUID.randomUUID();
        data.sql.update("INSERT INTO stock_count(id,branch_id,submitted_by,note,status) VALUES (?,?,?,?,'PENDING')",
            id, branch, actor.id(), body.note());
        var lines = body.lines().stream().sorted(Comparator.comparing(line -> line.productId().toString())).toList();
        for (var line : lines) {
            data.one("SELECT id FROM product WHERE id=? AND business_id=? FOR SHARE", line.productId(), actor.business());
            inventory.ensureBalance(branch, line.productId());
            var row = data.one("SELECT quantity FROM stock WHERE branch_id=? AND product_id=? FOR UPDATE",
                branch, line.productId());
            if (!line.expected().equals(row.get("quantity"))) throw conflict("Stock changed while counting. Refresh the count.");
            data.sql.update("INSERT INTO stock_count_line VALUES (?,?,?,?)", id, line.productId(), line.expected(), line.counted());
        }
        data.audit(actor, branch, "STOCK_COUNT_SUBMITTED", id);
        return detail(auth, branch, id);
    }

    @GetMapping
    List<Map<String, Object>> list(Authentication auth, @PathVariable UUID branch,
                                  @RequestParam(defaultValue="0") int offset) {
        var actor = data.actor(auth);
        data.branch(actor, branch);
        if (offset < 0) throw bad("Invalid offset");
        return data.sql.queryForList("""
            SELECT * FROM stock_count WHERE branch_id=? AND (?<>'CASHIER' OR submitted_by=?)
            ORDER BY submitted_at DESC,id LIMIT 100 OFFSET ?
            """, branch, actor.role(), actor.id(), offset);
    }

    @GetMapping("/{id}")
    Map<String, Object> detail(Authentication auth, @PathVariable UUID branch, @PathVariable UUID id) {
        var actor = data.actor(auth);
        data.branch(actor, branch);
        return Map.of("count", data.one("""
            SELECT * FROM stock_count WHERE id=? AND branch_id=? AND (?<>'CASHIER' OR submitted_by=?)
            """, id, branch, actor.role(), actor.id()), "lines", lines(id));
    }

    @PostMapping("/{id}/review")
    @Transactional
    Map<String, Object> review(Authentication auth, @PathVariable UUID branch, @PathVariable UUID id,
                              @RequestParam Decision decision) {
        var actor = data.actor(auth);
        actor.manager();
        var location = data.branch(actor, branch, true);
        var count = data.one("SELECT * FROM stock_count WHERE id=? AND branch_id=? FOR UPDATE", id, branch);
        if (count.get("status").equals(decision.name())) return detail(auth, branch, id);
        if (!count.get("status").equals("PENDING")) throw conflict("The count has already been reviewed");
        if (decision == Decision.POSTED) {
            data.activeBranch(location);
            for (var line : lines(id)) {
                UUID product = uuid(line, "product_id");
                var stock = data.one("SELECT quantity FROM stock WHERE branch_id=? AND product_id=? FOR UPDATE", branch, product);
                long expected = (Long) line.get("expected");
                if (expected != (Long) stock.get("quantity")) throw conflict("Stock changed after this count was submitted");
                long delta = (Long) line.get("counted") - expected;
                if (delta != 0) inventory.move(actor, branch, product, delta, "COUNT", (String) count.get("note"), id);
            }
        }
        data.sql.update("UPDATE stock_count SET reviewed_by=?,reviewed_at=now(),status=? WHERE id=?",
            actor.id(), decision.name(), id);
        data.audit(actor, branch, "STOCK_COUNT_" + decision.name(), id);
        return detail(auth, branch, id);
    }

    private List<Map<String, Object>> lines(UUID id) {
        return data.sql.queryForList("""
            SELECT l.*,p.name,p.sku FROM stock_count_line l JOIN product p ON p.id=l.product_id
            WHERE l.count_id=? ORDER BY l.product_id
            """, id);
    }
}
