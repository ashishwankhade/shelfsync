package com.shelfsync;

import static com.shelfsync.RetailData.*;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.HtmlUtils;

@RestController
@RequestMapping("/api/v1/branches/{branch}/sales")
class SalesApi {
    private final RetailData data;
    private final Checkout checkout;

    SalesApi(RetailData data, Checkout checkout) {
        this.data = data;
        this.checkout = checkout;
    }

    @PostMapping
    Map<String, Object> sell(Authentication auth, @PathVariable UUID branch,
                            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Checkout.SaleInput body) {
        return detail(auth, branch, checkout.sell(data.actor(auth), branch, key, body));
    }

    @GetMapping
    List<Map<String, Object>> list(Authentication auth, @PathVariable UUID branch,
                                  @RequestParam(required=false) Long receipt, @RequestParam(required=false) UUID cashier,
                                  @RequestParam(required=false) LocalDate from, @RequestParam(required=false) LocalDate to,
                                  @RequestParam(required=false) Boolean returned,
                                  @RequestParam(defaultValue="0") int offset) {
        data.branch(data.actor(auth), branch);
        if (offset < 0 || (from != null && to != null && from.isAfter(to))) throw bad("Invalid date range or offset");
        return data.sql.queryForList("""
            SELECT s.id,s.receipt,s.actor_id,s.business_date,s.created_at,s.total,s.currency,p.method
            FROM sale s JOIN payment p ON p.sale_id=s.id
            WHERE s.branch_id=? AND (CAST(? AS bigint) IS NULL OR s.receipt=?)
              AND (CAST(? AS uuid) IS NULL OR s.actor_id=?)
              AND (CAST(? AS date) IS NULL OR s.business_date>=?)
              AND (CAST(? AS date) IS NULL OR s.business_date<=?)
              AND (CAST(? AS boolean) IS NULL OR ?=EXISTS (SELECT 1 FROM returned_sale r WHERE r.sale_id=s.id))
            ORDER BY s.receipt DESC LIMIT 100 OFFSET ?
            """, branch, receipt, receipt, cashier, cashier, from, from, to, to, returned, returned, offset);
    }

    @GetMapping("/{sale}")
    Map<String, Object> detail(Authentication auth, @PathVariable UUID branch, @PathVariable UUID sale) {
        data.branch(data.actor(auth), branch);
        var header = header(branch, sale);
        return Map.of("sale", header, "lines", lines(sale), "returns", data.sql.queryForList("""
            SELECT id,total,method,business_date,reason FROM returned_sale WHERE sale_id=? ORDER BY created_at,id
            """, sale));
    }

    @GetMapping(value="/{sale}/receipt", produces=MediaType.TEXT_HTML_VALUE)
    String receipt(Authentication auth, @PathVariable UUID branch, @PathVariable UUID sale,
                   jakarta.servlet.http.HttpServletResponse response) {
        data.branch(data.actor(auth), branch);
        response.setHeader("Cache-Control", "no-store");
        var row = header(branch, sale);
        StringBuilder items = new StringBuilder();
        for (var line : lines(sale)) {
            items.append("<tr><td>").append(html(line.get("name"))).append("</td><td>")
                .append(html(line.get("quantity"))).append("</td><td>").append(html(line.get("price")))
                .append("</td><td>").append(html(line.get("net"))).append("</td></tr>");
        }
        return """
            <!doctype html><html lang="en"><meta charset="utf-8"><title>Receipt %s</title>
            <style>body{font:14px system-ui;margin:1rem}table{width:100%%;text-align:left}
            @media print{body{margin:0}}</style>
            <h1>%s</h1><p>%s<br>%s</p><p>Receipt %s · %s</p>
            <table><thead><tr><th>Item</th><th>Qty</th><th>Unit</th><th>Net</th></tr></thead>
            <tbody>%s</tbody></table><p>Discount %s</p><p><strong>Total %s %s</strong></p><p>Payment %s</p>
            </html>
            """.formatted(html(row.get("receipt")), html(row.get("receipt_business")), html(row.get("receipt_branch")),
            html(row.get("receipt_address")), html(row.get("receipt")), html(row.get("business_date")),
            items, html(row.get("discount")), html(row.get("currency")), html(row.get("total")), html(row.get("method")));
    }

    @PostMapping("/{sale}/returns")
    Map<String, Object> refund(Authentication auth, @PathVariable UUID branch, @PathVariable UUID sale,
                              @RequestHeader("Idempotency-Key") String key,
                              @Valid @RequestBody Checkout.ReturnInput body) {
        return returnDetail(auth, branch, sale, checkout.refund(data.actor(auth), branch, sale, key, body));
    }

    @GetMapping("/{sale}/returns/{id}")
    Map<String, Object> returnDetail(Authentication auth, @PathVariable UUID branch, @PathVariable UUID sale,
                                    @PathVariable UUID id) {
        data.branch(data.actor(auth), branch);
        return Map.of("return", data.one("SELECT * FROM returned_sale WHERE id=? AND branch_id=? AND sale_id=?",
                id, branch, sale),
            "lines", data.sql.queryForList("SELECT * FROM return_line WHERE return_id=? ORDER BY sale_line_id", id));
    }

    private Map<String, Object> header(UUID branch, UUID sale) {
        return data.one("""
            SELECT s.*,p.method,p.tendered,p.reference,p.tendered-p.amount AS cash_change
            FROM sale s JOIN payment p ON p.sale_id=s.id WHERE s.branch_id=? AND s.id=?
            """, branch, sale);
    }

    private List<Map<String, Object>> lines(UUID sale) {
        return data.sql.queryForList("SELECT * FROM sale_line WHERE sale_id=? ORDER BY name,id", sale);
    }

    private static String html(Object value) {
        return HtmlUtils.htmlEscape(value.toString());
    }
}
