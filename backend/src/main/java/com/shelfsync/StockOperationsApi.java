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
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/v1")
class StockOperationsApi {
    record Quantity(@NotNull UUID productId, @Min(1) @Max(1000000) int quantity) {}
    record Transfer(@NotNull UUID source, @NotNull UUID destination,
                    @NotEmpty @Size(max=200) List<@NotNull @Valid Quantity> lines) {}
    record Supplier(@NotBlank @Size(max=160) String name, @Email @Size(max=254) String email,
                    @NotNull Boolean active) {}
    record Purchase(@NotNull UUID supplier, @NotEmpty @Size(max=200) List<@NotNull @Valid Quantity> lines) {}
    record Delivery(@NotBlank @Size(max=160) String reference,
                    @NotEmpty @Size(max=200) List<@NotNull @Valid Quantity> lines) {}

    private final RetailData data;
    private final Inventory inventory;
    private final JsonMapper json;

    StockOperationsApi(RetailData data, Inventory inventory, JsonMapper json) {
        this.data = data;
        this.inventory = inventory;
        this.json = json;
    }

    @PostMapping("/transfers")
    @Transactional
    Map<String, Object> requestTransfer(Authentication auth, @Valid @RequestBody Transfer body) {
        var actor = data.actor(auth);
        actor.manager();
        if (body.source().equals(body.destination())) throw bad("Choose different branches");
        data.activeBranch(data.branch(actor, body.source(), true));
        var destination = data.one("SELECT * FROM branch WHERE id=? AND business_id=? FOR SHARE",
            body.destination(), actor.business());
        data.activeBranch(destination);
        UUID id = UUID.randomUUID();
        data.sql.update("""
            INSERT INTO stock_transfer(id,business_id,source_branch,destination_branch,status) VALUES (?,?,?,?,'REQUESTED')
            """, id, actor.business(), body.source(), body.destination());
        for (Quantity line : ordered(body.lines())) {
            product(actor, line.productId());
            data.sql.update("INSERT INTO transfer_line VALUES (?,?,?)", id, line.productId(), line.quantity());
        }
        data.audit(actor, body.source(), "TRANSFER_REQUESTED", id);
        return transferDetail(auth, id);
    }

    @GetMapping("/transfers")
    List<Map<String, Object>> transfers(Authentication auth, @RequestParam(defaultValue="0") int offset) {
        var actor = data.actor(auth);
        actor.manager();
        if (offset < 0) throw bad("Invalid offset");
        return data.sql.queryForList("""
            SELECT t.* FROM stock_transfer t WHERE business_id=? AND (?='OWNER' OR EXISTS (
                SELECT 1 FROM assignment a WHERE a.staff_id=? AND a.branch_id IN(t.source_branch,t.destination_branch)))
            ORDER BY created_at DESC,id LIMIT 100 OFFSET ?
            """, actor.business(), actor.role(), actor.id(), offset);
    }

    @GetMapping("/transfers/destinations")
    List<Map<String, Object>> transferDestinations(Authentication auth) {
        var actor = data.actor(auth);
        actor.manager();
        return data.sql.queryForList("SELECT id,name FROM branch WHERE business_id=? AND active ORDER BY name,id",
            actor.business());
    }

    @GetMapping("/transfers/{id}")
    Map<String, Object> transferDetail(Authentication auth, @PathVariable UUID id) {
        var actor = data.actor(auth);
        actor.manager();
        var transfer = data.one("""
            SELECT t.* FROM stock_transfer t WHERE t.id=? AND t.business_id=? AND (?='OWNER' OR EXISTS (
                SELECT 1 FROM assignment a WHERE a.staff_id=? AND a.branch_id IN(t.source_branch,t.destination_branch)))
            """, id, actor.business(), actor.role(), actor.id());
        return Map.of("transfer", transfer, "lines", transferLines(id));
    }

    @PostMapping("/transfers/{id}/dispatch")
    @Transactional
    Map<String, Object> dispatch(Authentication auth, @PathVariable UUID id) {
        return progressTransfer(auth, id, false);
    }

    @PostMapping("/transfers/{id}/receive")
    @Transactional
    Map<String, Object> receive(Authentication auth, @PathVariable UUID id) {
        return progressTransfer(auth, id, true);
    }

    private Map<String, Object> progressTransfer(Authentication auth, UUID id, boolean receiving) {
        var actor = data.actor(auth);
        actor.manager();
        var transfer = data.one("SELECT * FROM stock_transfer WHERE id=? AND business_id=? FOR UPDATE",
            id, actor.business());
        UUID source = uuid(transfer, "source_branch");
        UUID destination = uuid(transfer, "destination_branch");
        UUID branch = receiving ? destination : source;
        data.activeBranch(data.branch(actor, branch, true));
        String status = (String) transfer.get("status");
        String expected = receiving ? "IN_TRANSIT" : "REQUESTED";
        String next = receiving ? "RECEIVED" : "IN_TRANSIT";
        if (status.equals(next) || (!receiving && status.equals("RECEIVED"))) return transferDetail(auth, id);
        if (!status.equals(expected)) throw conflict("Transfer must be " + expected);
        if (!receiving) {
            data.activeBranch(data.one("SELECT active FROM branch WHERE id=? FOR SHARE", destination));
        }
        for (var line : transferLines(id)) {
            int quantity = (Integer) line.get("quantity");
            inventory.move(actor, branch, uuid(line, "product_id"), receiving ? quantity : -quantity,
                receiving ? "TRANSFER_IN" : "TRANSFER_OUT", "Branch transfer", id);
        }
        if (receiving) data.sql.update("UPDATE stock_transfer SET status='RECEIVED',received_at=now() WHERE id=?", id);
        else data.sql.update("UPDATE stock_transfer SET status='IN_TRANSIT',dispatched_at=now() WHERE id=?", id);
        data.audit(actor, branch, receiving ? "TRANSFER_RECEIVED" : "TRANSFER_DISPATCHED", id);
        return transferDetail(auth, id);
    }

    @GetMapping("/suppliers")
    List<Map<String, Object>> suppliers(Authentication auth) {
        var actor = data.actor(auth);
        actor.manager();
        return data.sql.queryForList("SELECT * FROM supplier WHERE business_id=? ORDER BY name,id", actor.business());
    }

    @PostMapping("/suppliers")
    @Transactional
    Map<String, Object> createSupplier(Authentication auth, @Valid @RequestBody Supplier body) {
        var actor = data.actor(auth);
        actor.owner();
        UUID id = UUID.randomUUID();
        data.sql.update("INSERT INTO supplier VALUES (?,?,?,?,?)", id, actor.business(), body.name().strip(),
            body.email(), body.active());
        data.audit(actor, null, "SUPPLIER_CREATED", id);
        return data.one("SELECT * FROM supplier WHERE id=?", id);
    }

    @PutMapping("/suppliers/{id}")
    @Transactional
    Map<String, Object> updateSupplier(Authentication auth, @PathVariable UUID id, @Valid @RequestBody Supplier body) {
        var actor = data.actor(auth);
        actor.owner();
        data.one("SELECT id FROM supplier WHERE id=? AND business_id=? FOR UPDATE", id, actor.business());
        data.sql.update("UPDATE supplier SET name=?,email=?,active=? WHERE id=?",
            body.name().strip(), body.email(), body.active(), id);
        data.audit(actor, null, "SUPPLIER_UPDATED", id);
        return data.one("SELECT * FROM supplier WHERE id=?", id);
    }

    @GetMapping("/branches/{branch}/purchases")
    List<Map<String, Object>> purchases(Authentication auth, @PathVariable UUID branch,
                                      @RequestParam(defaultValue="0") int offset) {
        var actor = data.actor(auth);
        actor.manager();
        data.branch(actor, branch);
        if (offset < 0) throw bad("Invalid offset");
        return data.sql.queryForList("""
            SELECT p.*,s.name AS supplier_name FROM purchase_order p JOIN supplier s ON s.id=p.supplier_id
            WHERE p.branch_id=? ORDER BY p.created_at DESC,p.id LIMIT 100 OFFSET ?
            """, branch, offset);
    }

    @PostMapping("/branches/{branch}/purchases")
    @Transactional
    Map<String, Object> purchase(Authentication auth, @PathVariable UUID branch, @Valid @RequestBody Purchase body) {
        var actor = data.actor(auth);
        actor.manager();
        data.activeBranch(data.branch(actor, branch, true));
        data.one("SELECT id FROM supplier WHERE id=? AND business_id=? AND active FOR SHARE",
            body.supplier(), actor.business());
        UUID id = UUID.randomUUID();
        data.sql.update("""
            INSERT INTO purchase_order(id,business_id,branch_id,supplier_id,status) VALUES (?,?,?,?,'OPEN')
            """, id, actor.business(), branch, body.supplier());
        for (Quantity line : ordered(body.lines())) {
            product(actor, line.productId());
            data.sql.update("INSERT INTO purchase_line(order_id,product_id,ordered) VALUES (?,?,?)",
                id, line.productId(), line.quantity());
        }
        data.audit(actor, branch, "PURCHASE_CREATED", id);
        return purchaseDetail(auth, branch, id);
    }

    @GetMapping("/branches/{branch}/purchases/{id}")
    Map<String, Object> purchaseDetail(Authentication auth, @PathVariable UUID branch, @PathVariable UUID id) {
        var actor = data.actor(auth);
        actor.manager();
        data.branch(actor, branch);
        return Map.of("purchase", data.one("SELECT * FROM purchase_order WHERE id=? AND branch_id=?", id, branch),
            "lines", data.sql.queryForList("""
                SELECT l.*,p.name,p.sku FROM purchase_line l JOIN product p ON p.id=l.product_id
                WHERE l.order_id=? ORDER BY l.product_id
                """, id));
    }

    @PostMapping("/branches/{branch}/purchases/{id}/receive")
    @Transactional
    Map<String, Object> receivePurchase(Authentication auth, @PathVariable UUID branch, @PathVariable UUID id,
                                         @Valid @RequestBody Delivery body) {
        var actor = data.actor(auth);
        actor.manager();
        data.activeBranch(data.branch(actor, branch, true));
        var order = data.one("SELECT status FROM purchase_order WHERE id=? AND branch_id=? FOR UPDATE", id, branch);
        var lines = ordered(body.lines());
        String fingerprint = digest(json.writeValueAsString(lines));
        UUID delivery = UUID.randomUUID();
        int claimed = data.sql.update("INSERT INTO purchase_delivery VALUES (?,?,?,?) ON CONFLICT DO NOTHING",
            id, body.reference().strip(), fingerprint, delivery);
        if (claimed == 0) {
            var prior = data.one("SELECT fingerprint FROM purchase_delivery WHERE order_id=? AND reference=?",
                id, body.reference().strip());
            if (!fingerprint.equals(prior.get("fingerprint"))) throw conflict("Delivery reference already used");
            return purchaseDetail(auth, branch, id);
        }
        if (order.get("status").equals("RECEIVED")) throw conflict("Purchase order is already fully received");
        for (Quantity line : lines) {
            int updated = data.sql.update("""
                UPDATE purchase_line SET received=received+? WHERE order_id=? AND product_id=? AND received+?<=ordered
                """, line.quantity(), id, line.productId(), line.quantity());
            if (updated != 1) throw conflict("Received quantity exceeds the order or product is absent");
            inventory.move(actor, branch, line.productId(), line.quantity(), "PURCHASE", body.reference(), delivery);
        }
        data.sql.update("""
            UPDATE purchase_order SET status=CASE WHEN EXISTS (
                SELECT 1 FROM purchase_line WHERE order_id=? AND received<ordered
            ) THEN 'PARTIAL' ELSE 'RECEIVED' END WHERE id=?
            """, id, id);
        data.audit(actor, branch, "PURCHASE_RECEIVED", delivery);
        return purchaseDetail(auth, branch, id);
    }

    private void product(Actor actor, UUID id) {
        data.one("SELECT id FROM product WHERE id=? AND business_id=? AND active FOR SHARE", id, actor.business());
    }

    private List<Map<String, Object>> transferLines(UUID id) {
        return data.sql.queryForList("""
            SELECT l.*,p.name,p.sku FROM transfer_line l JOIN product p ON p.id=l.product_id
            WHERE l.transfer_id=? ORDER BY l.product_id
            """, id);
    }

    private static List<Quantity> ordered(List<Quantity> lines) {
        if (lines.stream().map(Quantity::productId).distinct().count() != lines.size()) throw bad("Combine duplicate products");
        return lines.stream().sorted(Comparator.comparing(line -> line.productId().toString())).toList();
    }
}
