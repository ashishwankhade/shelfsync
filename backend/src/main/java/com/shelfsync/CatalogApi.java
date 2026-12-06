package com.shelfsync;

import static com.shelfsync.RetailData.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class CatalogApi {
    record Branch(@NotBlank @Size(max=32) String code, @NotBlank @Size(max=160) String name,
                  @NotBlank @Size(max=80) String zone, @NotNull @Size(max=500) String address,
                  @NotNull Boolean active) {}
    record Category(@NotBlank @Size(max=100) String name, @NotNull Boolean active) {}
    record Product(@NotBlank @Size(max=80) String sku, @Size(max=100) String barcode,
                   @NotBlank @Size(max=200) String name, UUID categoryId,
                   @NotNull @PositiveOrZero @Digits(integer=14,fraction=2) BigDecimal price,
                   @NotNull Boolean active) {}

    private final RetailData data;

    CatalogApi(RetailData data) {
        this.data = data;
    }

    @GetMapping("/branches")
    List<Map<String, Object>> branches(Authentication auth) {
        var actor = data.actor(auth);
        return data.sql.queryForList("""
            SELECT b.* FROM branch b WHERE b.business_id=? AND (?='OWNER' OR EXISTS
                (SELECT 1 FROM assignment a WHERE a.branch_id=b.id AND a.staff_id=?))
            ORDER BY b.name,b.id
            """, actor.business(), actor.role(), actor.id());
    }

    @PatchMapping("/business")
    @Transactional
    Map<String, Object> rename(Authentication auth, @Valid @RequestBody Name body) {
        var actor = data.actor(auth);
        actor.owner();
        data.sql.update("UPDATE business SET name=? WHERE id=?", body.name(), actor.business());
        data.audit(actor, null, "BUSINESS_UPDATED", actor.business());
        return data.one("SELECT * FROM business WHERE id=?", actor.business());
    }

    record Name(@NotBlank @Size(max=160) String name) {}

    @PostMapping("/branches")
    @Transactional
    Map<String, Object> newBranch(Authentication auth, @Valid @RequestBody Branch body) {
        var actor = data.actor(auth);
        actor.owner();
        validateZone(body.zone());
        UUID id = UUID.randomUUID();
        data.sql.update("INSERT INTO branch(id,business_id,code,name,zone,address,active) VALUES (?,?,?,?,?,?,?)",
            id, actor.business(), body.code().strip(), body.name().strip(), body.zone(), body.address(), body.active());
        data.audit(actor, id, "BRANCH_CREATED", id);
        return data.branch(actor, id);
    }

    @PutMapping("/branches/{id}")
    @Transactional
    Map<String, Object> updateBranch(Authentication auth, @PathVariable UUID id, @Valid @RequestBody Branch body) {
        var actor = data.actor(auth);
        actor.owner();
        validateZone(body.zone());
        data.one("SELECT id FROM branch WHERE id=? AND business_id=? FOR UPDATE", id, actor.business());
        if (!body.active() && Boolean.TRUE.equals(data.sql.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM shift WHERE branch_id=? AND closed_at IS NULL)
              OR EXISTS (SELECT 1 FROM stock WHERE branch_id=? AND quantity>0)
              OR EXISTS (SELECT 1 FROM stock_transfer WHERE destination_branch=? AND status='IN_TRANSIT')
              OR EXISTS (SELECT 1 FROM purchase_order WHERE branch_id=? AND status<>'RECEIVED')
            """, Boolean.class, id, id, id, id))) {
            throw conflict("Resolve open shifts, stock, incoming transfers and purchase orders before deactivation");
        }
        data.sql.update("UPDATE branch SET code=?,name=?,zone=?,address=?,active=? WHERE id=?",
            body.code().strip(), body.name().strip(), body.zone(), body.address(), body.active(), id);
        data.audit(actor, id, "BRANCH_UPDATED", id);
        return data.branch(actor, id);
    }

    @GetMapping("/categories")
    List<Map<String, Object>> categories(Authentication auth, @RequestParam(defaultValue="false") boolean archived) {
        var actor = data.actor(auth);
        return data.sql.queryForList("SELECT id,name,active FROM category WHERE business_id=? AND (active OR ?) ORDER BY name",
            actor.business(), archived && actor.role().equals("OWNER"));
    }

    @PostMapping("/categories")
    @Transactional
    Map<String, Object> newCategory(Authentication auth, @Valid @RequestBody Category body) {
        var actor = data.actor(auth);
        actor.owner();
        UUID id = UUID.randomUUID();
        data.sql.update("INSERT INTO category(id,business_id,name,active) VALUES (?,?,?,?)",
            id, actor.business(), body.name().strip(), body.active());
        data.audit(actor, null, "CATEGORY_CREATED", id);
        return data.one("SELECT id,name,active FROM category WHERE id=?", id);
    }

    @PutMapping("/categories/{id}")
    @Transactional
    Map<String, Object> updateCategory(Authentication auth, @PathVariable UUID id, @Valid @RequestBody Category body) {
        var actor = data.actor(auth);
        actor.owner();
        data.one("SELECT id FROM category WHERE business_id=? AND id=? FOR UPDATE", actor.business(), id);
        if (!body.active() && Boolean.TRUE.equals(data.sql.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM product WHERE category_id=? AND active)", Boolean.class, id))) {
            throw conflict("Reassign active products before archiving the category");
        }
        data.sql.update("UPDATE category SET name=?,active=? WHERE id=?", body.name().strip(), body.active(), id);
        data.audit(actor, null, "CATEGORY_UPDATED", id);
        return data.one("SELECT id,name,active FROM category WHERE id=?", id);
    }

    @GetMapping("/products")
    List<Map<String, Object>> products(Authentication auth, @RequestParam(defaultValue="") String q,
                                      @RequestParam(required=false) UUID categoryId,
                                      @RequestParam(defaultValue="false") boolean archived,
                                      @RequestParam(defaultValue="0") int offset) {
        var actor = data.actor(auth);
        if (offset < 0 || q.length() > 200) throw bad("Invalid search or offset");
        return data.sql.queryForList("""
            SELECT id,sku,barcode,name,price,active,category_id FROM product
            WHERE business_id=? AND (active OR ?) AND (CAST(? AS uuid) IS NULL OR category_id=?)
              AND (sku=? OR barcode=? OR strpos(lower(name),lower(?))>0)
            ORDER BY (barcode IS NOT DISTINCT FROM ? OR sku=?) DESC,name,id LIMIT 100 OFFSET ?
            """, actor.business(), archived && actor.role().equals("OWNER"), categoryId, categoryId,
            q, q, q, q, q, offset);
    }

    @GetMapping("/products/{id}")
    Map<String, Object> getProduct(Authentication auth, @PathVariable UUID id) {
        var actor = data.actor(auth);
        return data.one("SELECT * FROM product WHERE id=? AND business_id=? AND (active OR ?)",
            id, actor.business(), actor.role().equals("OWNER"));
    }

    @PostMapping("/products")
    @Transactional
    Map<String, Object> newProduct(Authentication auth, @Valid @RequestBody Product body) {
        var actor = data.actor(auth);
        actor.owner();
        validateCategory(actor, body);
        UUID id = UUID.randomUUID();
        data.sql.update("""
            INSERT INTO product(id,business_id,category_id,sku,barcode,name,price,active) VALUES (?,?,?,?,?,?,?,?)
            """, id, actor.business(), body.categoryId(), body.sku().strip(), barcode(body), body.name().strip(),
            body.price(), body.active());
        data.audit(actor, null, "PRODUCT_CREATED", id);
        return getProduct(auth, id);
    }

    @PutMapping("/products/{id}")
    @Transactional
    Map<String, Object> updateProduct(Authentication auth, @PathVariable UUID id, @Valid @RequestBody Product body) {
        var actor = data.actor(auth);
        actor.owner();
        validateCategory(actor, body);
        int count = data.sql.update("""
            UPDATE product SET category_id=?,sku=?,barcode=?,name=?,price=?,active=? WHERE id=? AND business_id=?
            """, body.categoryId(), body.sku().strip(), barcode(body), body.name().strip(), body.price(),
            body.active(), id, actor.business());
        if (count == 0) throw new org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.NOT_FOUND, "Product unavailable");
        data.audit(actor, null, "PRODUCT_UPDATED", id);
        return getProduct(auth, id);
    }

    private void validateCategory(Actor actor, Product body) {
        if (body.categoryId() != null) {
            data.one("SELECT id FROM category WHERE id=? AND business_id=? AND (active OR NOT ?) FOR SHARE",
                body.categoryId(), actor.business(), body.active());
        }
    }

    private static String barcode(Product body) {
        return body.barcode() == null || body.barcode().isBlank() ? null : body.barcode().strip();
    }

    private static void validateZone(String zone) {
        try {
            ZoneId.of(zone);
        } catch (DateTimeException e) {
            throw bad("Invalid time zone");
        }
    }
}
