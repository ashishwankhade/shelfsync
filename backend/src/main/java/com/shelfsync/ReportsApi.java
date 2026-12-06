package com.shelfsync;

import static com.shelfsync.RetailData.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class ReportsApi {
    private final RetailData data;

    ReportsApi(RetailData data) {
        this.data = data;
    }

    @GetMapping("/reports/sales")
    List<Map<String, Object>> sales(Authentication auth, @RequestParam(required=false) UUID branch,
                                   @RequestParam LocalDate from, @RequestParam LocalDate to) {
        var actor = data.actor(auth);
        actor.manager();
        if (branch != null) data.branch(actor, branch);
        if (from.isAfter(to) || from.plusDays(366).isBefore(to)) throw bad("Use a range of at most 367 days");
        return data.sql.queryForList("""
            WITH accessible AS (
                SELECT b.id,b.zone FROM branch b WHERE b.business_id=?
                AND (CAST(? AS uuid) IS NULL OR b.id=?)
                AND (?='OWNER' OR EXISTS (SELECT 1 FROM assignment a WHERE a.branch_id=b.id AND a.staff_id=?))
            ), entries AS (
                SELECT s.branch_id,s.business_date,p.method,p.amount AS sold,0::numeric AS refunded,1 AS sales_count,
                    0 AS returns_count
                FROM sale s JOIN payment p ON p.sale_id=s.id JOIN accessible a ON a.id=s.branch_id
                WHERE s.business_date BETWEEN ? AND ?
                UNION ALL
                SELECT r.branch_id,r.business_date,r.method,0::numeric,r.total,0,1
                FROM returned_sale r JOIN accessible a ON a.id=r.branch_id WHERE r.business_date BETWEEN ? AND ?
            )
            SELECT e.branch_id,a.zone,e.business_date,e.method,sum(e.sold) AS sales,sum(e.refunded) AS refunds,
                   sum(e.sold-e.refunded) AS net_sales,sum(e.sales_count) AS sales_count,sum(e.returns_count) AS returns_count
            FROM entries e JOIN accessible a ON a.id=e.branch_id
            GROUP BY e.branch_id,a.zone,e.business_date,e.method ORDER BY e.business_date,e.branch_id,e.method
            """, actor.business(), branch, branch, actor.role(), actor.id(), from, to, from, to);
    }

    @GetMapping("/reports/top-products")
    List<Map<String, Object>> topProducts(Authentication auth, @RequestParam(required=false) UUID branch,
                                         @RequestParam LocalDate from, @RequestParam LocalDate to) {
        var actor = data.actor(auth);
        actor.manager();
        if (branch != null) data.branch(actor, branch);
        if (from.isAfter(to) || from.plusDays(366).isBefore(to)) throw bad("Use a range of at most 367 days");
        return data.sql.queryForList("""
            SELECT l.product_id,p.name,p.category_id,sum(l.quantity) AS units_sold,sum(l.net) AS sales_after_discounts
            FROM sale_line l JOIN sale s ON s.id=l.sale_id JOIN branch b ON b.id=s.branch_id
            JOIN product p ON p.id=l.product_id
            WHERE b.business_id=? AND s.business_date BETWEEN ? AND ?
              AND (CAST(? AS uuid) IS NULL OR s.branch_id=?)
              AND (?='OWNER' OR EXISTS (
                  SELECT 1 FROM assignment a WHERE a.branch_id=b.id AND a.staff_id=?))
            GROUP BY l.product_id,p.name,p.category_id ORDER BY units_sold DESC,l.product_id LIMIT 50
            """, actor.business(), from, to, branch, branch, actor.role(), actor.id());
    }

    @GetMapping("/audit")
    List<Map<String, Object>> audit(Authentication auth, @RequestParam(required=false) UUID branch,
                                   @RequestParam(defaultValue="0") int offset) {
        var actor = data.actor(auth);
        actor.manager();
        if (branch != null) data.branch(actor, branch);
        if (offset < 0) throw bad("Invalid offset");
        return data.sql.queryForList("""
            SELECT e.*,s.name AS actor_name FROM audit_event e JOIN staff s ON s.id=e.actor_id
            WHERE e.business_id=? AND (CAST(? AS uuid) IS NULL OR e.branch_id=?)
              AND (?='OWNER' OR EXISTS (SELECT 1 FROM assignment a WHERE a.staff_id=? AND a.branch_id=e.branch_id))
            ORDER BY e.created_at DESC,e.id LIMIT 100 OFFSET ?
            """, actor.business(), branch, branch, actor.role(), actor.id(), offset);
    }
}
