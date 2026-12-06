package com.shelfsync;

import static com.shelfsync.RetailData.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
class Checkout {
    enum Method { CASH, CARD, UPI, WALLET }
    enum DiscountType { FIXED, PERCENT }

    record Line(@NotNull UUID productId, @Min(1) @Max(100000) int quantity,
                @NotNull @PositiveOrZero @Digits(integer=14,fraction=2) BigDecimal expectedPrice) {}
    record Discount(@NotNull DiscountType type,
                    @NotNull @PositiveOrZero @Digits(integer=14,fraction=2) BigDecimal value) {}
    record SaleInput(@NotNull UUID shiftId, @NotEmpty @Size(max=200) List<@NotNull @Valid Line> lines,
                     @Valid Discount discount, @NotNull Method method,
                     @PositiveOrZero @Digits(integer=14,fraction=2) BigDecimal tendered,
                     @Size(max=160) String reference, @Size(max=500) String note, UUID customerId) {}
    record ReturnItem(@NotNull UUID lineId, @Min(1) @Max(100000) int quantity, boolean restock) {}
    record ReturnInput(@NotEmpty @Size(max=200) List<@NotNull @Valid ReturnItem> lines,
                       UUID shiftId, @NotBlank @Size(max=500) String reason) {}
    record PricedLine(Line line, Map<String, Object> product, BigDecimal price, BigDecimal gross) {}
    record RefundLine(ReturnItem item, UUID product, BigDecimal amount) {}

    private final RetailData data;
    private final Inventory inventory;
    private final JsonMapper json;

    private final BigDecimal cashierDiscountLimit;

    Checkout(RetailData data, Inventory inventory, JsonMapper json,
             @Value("${shelfsync.cashier-discount-limit}") BigDecimal cashierDiscountLimit) {
        if (cashierDiscountLimit.signum() < 0 || cashierDiscountLimit.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("Cashier discount limit must be between 0 and 100 percent");
        }
        this.cashierDiscountLimit = cashierDiscountLimit;
        this.data = data;
        this.inventory = inventory;
        this.json = json;
    }

    @Transactional
    public UUID sell(Actor actor, UUID branch, String key, SaleInput body) {
        var location = data.branch(actor, branch, true);
        UUID prior = claim(actor, "SALE", key, branch + "|" + json.writeValueAsString(body));
        if (prior != null) return prior;
        data.activeBranch(location);
        data.one("""
            SELECT id FROM shift WHERE id=? AND branch_id=? AND actor_id=? AND closed_at IS NULL FOR UPDATE
            """, body.shiftId(), branch, actor.id());
        var sorted = body.lines().stream().sorted(Comparator.comparing(line -> line.productId().toString())).toList();
        if (sorted.stream().map(Line::productId).distinct().count() != sorted.size()) throw bad("Combine duplicate products");
        var priced = new ArrayList<PricedLine>();
        BigDecimal gross = BigDecimal.ZERO;
        for (Line line : sorted) {
            var product = data.one("""
                SELECT id,name,sku,price FROM product WHERE id=? AND business_id=? AND active FOR SHARE
                """, line.productId(), actor.business());
            BigDecimal price = money(product, "price");
            if (price.compareTo(line.expectedPrice()) != 0) throw conflict("Price changed for " + product.get("name"));
            BigDecimal lineGross = price.multiply(BigDecimal.valueOf(line.quantity()));
            priced.add(new PricedLine(line, product, price, lineGross));
            gross = gross.add(lineGross);
        }
        BigDecimal discount = discount(body.discount(), gross);
        if (actor.role().equals("CASHIER") &&
                discount.compareTo(gross.multiply(cashierDiscountLimit).movePointLeft(2)) > 0) {
            throw forbidden();
        }
        BigDecimal total = gross.subtract(discount);
        if (gross.compareTo(new BigDecimal("99999999999999.99")) > 0) throw bad("Sale total exceeds the supported limit");
        if (body.method() == Method.CASH && (body.tendered() == null || body.tendered().compareTo(total) < 0)) {
            throw bad("Cash tendered must cover the sale");
        }
        if (body.method() != Method.CASH && body.tendered() != null) throw bad("Tendered cash applies to cash sales");
        if (body.customerId() != null) {
            data.one("SELECT id FROM customer WHERE id=? AND business_id=? AND active FOR SHARE",
                body.customerId(), actor.business());
        }
        var business = data.one("SELECT name,currency FROM business WHERE id=?", actor.business());
        UUID sale = UUID.randomUUID();
        data.sql.update("""
            INSERT INTO sale(id,branch_id,shift_id,actor_id,business_date,currency,total,discount,note,
                receipt_business,receipt_branch,receipt_address,customer_id)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
            """, sale, branch, body.shiftId(), actor.id(), date(location), business.get("currency"),
            total, discount, body.note(), business.get("name"), location.get("name"), location.get("address"), body.customerId());
        BigDecimal cumulativeGross = BigDecimal.ZERO;
        BigDecimal priorDiscount = BigDecimal.ZERO;
        for (PricedLine line : priced) {
            cumulativeGross = cumulativeGross.add(line.gross());
            BigDecimal cumulativeDiscount = proportion(discount, cumulativeGross, gross);
            BigDecimal net = line.gross().subtract(cumulativeDiscount.subtract(priorDiscount));
            priorDiscount = cumulativeDiscount;
            data.sql.update("""
                INSERT INTO sale_line(id,sale_id,product_id,name,sku,quantity,price,net) VALUES (?,?,?,?,?,?,?,?)
                """, UUID.randomUUID(), sale, line.line().productId(), line.product().get("name"),
                line.product().get("sku"), line.line().quantity(), line.price(), net);
            inventory.move(actor, branch, line.line().productId(), -line.line().quantity(), "SALE", "Sale", sale);
        }
        data.sql.update("INSERT INTO payment(sale_id,method,amount,tendered,reference) VALUES (?,?,?,?,?)",
            sale, body.method().name(), total, body.tendered(), body.reference());
        data.audit(actor, branch, "SALE_COMPLETED", sale);
        complete(actor, "SALE", key, sale);
        return sale;
    }

    @Transactional
    public UUID refund(Actor actor, UUID branch, UUID sale, String key, ReturnInput body) {
        actor.manager();
        var location = data.branch(actor, branch, true);
        UUID prior = claim(actor, "RETURN", key, branch + "|" + sale + "|" + json.writeValueAsString(body));
        if (prior != null) return prior;
        data.activeBranch(location);
        var payment = data.one("""
            SELECT p.method FROM sale s JOIN payment p ON p.sale_id=s.id
            WHERE s.branch_id=? AND s.id=? FOR UPDATE OF s
            """, branch, sale);
        String method = (String) payment.get("method");
        if (method.equals("CASH") && body.shiftId() == null) throw bad("Select an open shift for the cash payout");
        if (body.shiftId() != null) {
            data.one("SELECT id FROM shift WHERE id=? AND branch_id=? AND closed_at IS NULL FOR UPDATE",
                body.shiftId(), branch);
        }
        if (body.lines().stream().map(ReturnItem::lineId).distinct().count() != body.lines().size()) {
            throw bad("Combine duplicate return lines");
        }
        var lines = new ArrayList<RefundLine>();
        BigDecimal total = BigDecimal.ZERO;
        for (ReturnItem item : body.lines()) {
            var original = data.one("""
                SELECT l.product_id,l.quantity,l.net,COALESCE(sum(r.quantity),0) AS returned
                FROM sale_line l LEFT JOIN return_line r ON r.sale_line_id=l.id
                WHERE l.sale_id=? AND l.id=? GROUP BY l.id
                """, sale, item.lineId());
            long sold = ((Number) original.get("quantity")).longValue();
            long returned = ((Number) original.get("returned")).longValue();
            if (returned + item.quantity() > sold) throw conflict("Return exceeds the remaining quantity");
            BigDecimal originalNet = money(original, "net");
            BigDecimal amount = proportion(originalNet, BigDecimal.valueOf(returned + item.quantity()), BigDecimal.valueOf(sold))
                .subtract(proportion(originalNet, BigDecimal.valueOf(returned), BigDecimal.valueOf(sold)));
            total = total.add(amount);
            lines.add(new RefundLine(item, uuid(original, "product_id"), amount));
        }
        UUID id = UUID.randomUUID();
        data.sql.update("""
            INSERT INTO returned_sale(id,sale_id,branch_id,actor_id,shift_id,reason,business_date,total,method)
            VALUES (?,?,?,?,?,?,?,?,?)
            """, id, sale, branch, actor.id(), body.shiftId(), body.reason(), date(location), total, method);
        lines.sort(Comparator.comparing(line -> line.product().toString()));
        for (RefundLine line : lines) {
            data.sql.update("INSERT INTO return_line VALUES (?,?,?,?,?)", id, line.item().lineId(),
                line.item().quantity(), line.amount(), line.item().restock());
            if (line.item().restock()) {
                inventory.move(actor, branch, line.product(), line.item().quantity(), "RETURN", body.reason(), id);
            }
        }
        data.audit(actor, branch, "RETURN_COMPLETED", id);
        complete(actor, "RETURN", key, id);
        return id;
    }

    private UUID claim(Actor actor, String operation, String key, String payload) {
        if (key.isBlank() || key.length() > 160) throw bad("Provide a valid Idempotency-Key");
        String fingerprint = digest(payload);
        data.sql.update("""
            INSERT INTO request_key(actor_id,operation,key,fingerprint) VALUES (?,?,?,?) ON CONFLICT DO NOTHING
            """, actor.id(), operation, key, fingerprint);
        var row = data.one("SELECT fingerprint,result_id FROM request_key WHERE actor_id=? AND operation=? AND key=? FOR UPDATE",
            actor.id(), operation, key);
        if (!fingerprint.equals(row.get("fingerprint"))) throw conflict("That request key was used for different input");
        return uuid(row, "result_id");
    }

    private void complete(Actor actor, String operation, String key, UUID id) {
        data.sql.update("UPDATE request_key SET result_id=? WHERE actor_id=? AND operation=? AND key=?",
            id, actor.id(), operation, key);
    }

    private static BigDecimal discount(Discount request, BigDecimal gross) {
        if (request == null) return BigDecimal.ZERO;
        if (request.type() == DiscountType.PERCENT && request.value().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw bad("Percentage discount cannot exceed 100");
        }
        BigDecimal amount = request.type() == DiscountType.FIXED ? request.value()
            : gross.multiply(request.value()).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(gross) > 0) throw bad("Discount cannot exceed the subtotal");
        return amount;
    }

    private static BigDecimal proportion(BigDecimal amount, BigDecimal part, BigDecimal whole) {
        if (whole.signum() == 0) return BigDecimal.ZERO;
        return amount.multiply(part).divide(whole, 2, RoundingMode.HALF_UP);
    }
}
