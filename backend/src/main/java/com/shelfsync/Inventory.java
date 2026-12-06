package com.shelfsync;

import static com.shelfsync.RetailData.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@Component
class Inventory {
    private final RetailData data;

    Inventory(RetailData data) {
        this.data = data;
    }

    void ensureBalance(UUID branch, UUID product) {
        data.sql.update("INSERT INTO stock(branch_id,product_id) VALUES (?,?) ON CONFLICT DO NOTHING", branch, product);
    }

    void move(Actor actor, UUID branch, UUID product, long change, String type, String reason, UUID source) {
        ensureBalance(branch, product);
        if (data.sql.update("""
            UPDATE stock SET quantity=quantity+? WHERE branch_id=? AND product_id=? AND quantity+?>=0
            """, change, branch, product, change) != 1) throw conflict("Insufficient stock for product " + product);
        data.sql.update("""
            INSERT INTO stock_movement(id,branch_id,product_id,actor_id,delta,type,reason,source_id)
            VALUES (?,?,?,?,?,?,?,?)
            """, UUID.randomUUID(), branch, product, actor.id(), change, type, reason, source);
    }
}

@RestController
@RequestMapping("/api/v1/branches/{branch}/stock")
class InventoryApi {
    enum Movement { OPENING, RECEIVE, ADJUST }

    record MovementInput(@NotNull UUID productId, @NotNull Movement type,
                         @Min(-1000000000) @Max(1000000000) long delta, @NotBlank @Size(max=500) String reason) {}
    record Threshold(@NotNull @PositiveOrZero Long quantity) {}

    private final RetailData data;
    private final Inventory inventory;

    InventoryApi(RetailData data, Inventory inventory) {
        this.data = data;
        this.inventory = inventory;
    }

    @GetMapping
    List<Map<String, Object>> list(Authentication auth, @PathVariable UUID branch,
                                   @RequestParam(defaultValue="false") boolean low,
                                   @RequestParam(defaultValue="0") int offset) {
        var actor = data.actor(auth);
        data.branch(actor, branch);
        if (offset < 0) throw bad("Invalid offset");
        return data.sql.queryForList("""
            SELECT p.id,p.name,p.sku,p.barcode,p.active,s.quantity,s.threshold,(s.quantity<=s.threshold) AS low_stock
            FROM stock s JOIN product p ON p.id=s.product_id
            WHERE s.branch_id=? AND (?=false OR (p.active AND s.quantity<=s.threshold))
            ORDER BY p.name,p.id LIMIT 100 OFFSET ?
            """, branch, low, offset);
    }

    @GetMapping("/movements")
    List<Map<String, Object>> history(Authentication auth, @PathVariable UUID branch,
                                      @RequestParam(required=false) UUID productId,
                                      @RequestParam(defaultValue="0") int offset) {
        var actor = data.actor(auth);
        actor.manager();
        data.branch(actor, branch);
        if (offset < 0) throw bad("Invalid offset");
        return data.sql.queryForList("""
            SELECT m.*,s.name AS actor_name,p.name AS product_name,p.sku
            FROM stock_movement m JOIN staff s ON s.id=m.actor_id JOIN product p ON p.id=m.product_id
            WHERE m.branch_id=? AND (CAST(? AS uuid) IS NULL OR m.product_id=?)
            ORDER BY m.created_at DESC,m.id LIMIT 100 OFFSET ?
            """, branch, productId, productId, offset);
    }

    @PostMapping("/movements")
    @Transactional
    Map<String, Object> move(Authentication auth, @PathVariable UUID branch, @Valid @RequestBody MovementInput body) {
        var actor = data.actor(auth);
        actor.manager();
        data.activeBranch(data.branch(actor, branch, true));
        UUID product = body.productId();
        data.one("SELECT id FROM product WHERE id=? AND business_id=? AND (active OR ?<0) FOR SHARE",
            product, actor.business(), body.delta());
        if (body.delta() == 0 || (body.type() != Movement.ADJUST && body.delta() < 0)) throw bad("Invalid stock delta");
        inventory.ensureBalance(branch, product);
        data.one("SELECT quantity FROM stock WHERE branch_id=? AND product_id=? FOR UPDATE", branch, product);
        if (body.type() == Movement.OPENING && Boolean.TRUE.equals(data.sql.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM stock_movement WHERE branch_id=? AND product_id=?)
            """, Boolean.class, branch, product))) throw conflict("Post an adjustment for existing stock");
        UUID reference = UUID.randomUUID();
        inventory.move(actor, branch, product, body.delta(), body.type().name(), body.reason(), reference);
        data.audit(actor, branch, "STOCK_" + body.type().name(), reference);
        return data.one("SELECT * FROM stock WHERE branch_id=? AND product_id=?", branch, product);
    }

    @PutMapping("/{product}/threshold")
    @Transactional
    Map<String, Object> threshold(Authentication auth, @PathVariable UUID branch, @PathVariable UUID product,
                                  @Valid @RequestBody Threshold body) {
        var actor = data.actor(auth);
        actor.manager();
        data.activeBranch(data.branch(actor, branch, true));
        data.one("SELECT id FROM product WHERE id=? AND business_id=?", product, actor.business());
        inventory.ensureBalance(branch, product);
        data.sql.update("UPDATE stock SET threshold=? WHERE branch_id=? AND product_id=?", body.quantity(), branch, product);
        data.audit(actor, branch, "STOCK_THRESHOLD_UPDATED", product);
        return data.one("SELECT * FROM stock WHERE branch_id=? AND product_id=?", branch, product);
    }
}
