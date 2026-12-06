package com.shelfsync;

import static com.shelfsync.RetailData.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/branches/{branch}/catalog-imports")
class CatalogImportApi {
    private static final List<String> HEADERS =
        List.of("sku", "name", "barcode", "category", "price", "opening_quantity");
    private static final int ROW_LIMIT = 250;

    record CsvFile(@NotBlank @Size(max=250000) String csv) {}
    record Apply(@NotBlank @Size(max=250000) String csv, @NotBlank @Pattern(regexp="[a-f0-9]{64}") String digest) {}
    record RowError(long row, String message) {}
    record Preview(String digest, int rowCount, int productsToCreate, int openingBalancesToCreate, List<RowError> errors) {}
    private record Row(long number, String sku, String name, String barcode, String category, BigDecimal price,
                       Integer quantity) {}
    private record Plan(Preview preview, List<Row> rows) {}
    private record Opening(UUID product, int quantity) {}

    private final RetailData data;
    private final Inventory inventory;

    CatalogImportApi(RetailData data, Inventory inventory) {
        this.data = data;
        this.inventory = inventory;
    }

    @PostMapping("/preview")
    Preview preview(Authentication auth, @PathVariable UUID branch, @Valid @RequestBody CsvFile body) {
        var actor = data.actor(auth);
        actor.owner();
        data.activeBranch(data.branch(actor, branch));
        return plan(actor, branch, body.csv(), false).preview();
    }

    @PostMapping
    @Transactional
    Map<String, Object> apply(Authentication auth, @PathVariable UUID branch, @Valid @RequestBody Apply body) {
        var actor = data.actor(auth);
        actor.owner();
        var location = data.branch(actor, branch, true);
        if (!digest(body.csv()).equals(body.digest())) throw bad("The CSV differs from the preview");
        // Serialize imports across branches that share the same business catalog.
        data.one("SELECT id FROM business WHERE id=? FOR NO KEY UPDATE", actor.business());
        var prior = data.sql.queryForList("SELECT * FROM catalog_import WHERE branch_id=? AND digest=?", branch, body.digest());
        if (!prior.isEmpty()) return prior.getFirst();
        data.activeBranch(location);
        Plan plan = plan(actor, branch, body.csv(), true);
        if (!plan.preview().errors().isEmpty()) {
            var first = plan.preview().errors().getFirst();
            throw conflict("Import validation failed on row " + first.row() + ": " + first.message());
        }
        UUID id = UUID.randomUUID();
        var openings = new ArrayList<Opening>();
        int productsCreated = 0;
        for (Row row : plan.rows()) {
            UUID product = existingProduct(actor, row.sku(), true);
            if (product == null) {
                product = UUID.randomUUID();
                data.sql.update("""
                    INSERT INTO product(id,business_id,category_id,sku,barcode,name,price) VALUES (?,?,?,?,?,?,?)
                    """, product, actor.business(), category(actor, row.category()), row.sku(), row.barcode(),
                    row.name(), row.price());
                data.audit(actor, null, "PRODUCT_CREATED", product);
                productsCreated++;
            }
            if (row.quantity() != null) openings.add(new Opening(product, row.quantity()));
        }
        openings.sort(Comparator.comparing(opening -> opening.product().toString()));
        for (Opening opening : openings) {
            int inserted = data.sql.update("""
                INSERT INTO stock(branch_id,product_id) VALUES (?,?) ON CONFLICT DO NOTHING
                """, branch, opening.product());
            if (inserted != 1) throw conflict("A branch stock balance was created during the import");
            if (opening.quantity() > 0) {
                inventory.move(actor, branch, opening.product(), opening.quantity(), "OPENING", "Catalog CSV import", id);
            }
        }
        data.sql.update("""
            INSERT INTO catalog_import(id,branch_id,actor_id,digest,products_created,opening_balances_created)
            VALUES (?,?,?,?,?,?)
            """, id, branch, actor.id(), body.digest(), productsCreated, openings.size());
        data.audit(actor, branch, "CATALOG_IMPORTED", id);
        return data.one("SELECT * FROM catalog_import WHERE id=?", id);
    }

    private Plan plan(Actor actor, UUID branch, String csv, boolean lock) {
        var rows = new ArrayList<Row>();
        var errors = new ArrayList<RowError>();
        var skus = new HashSet<String>();
        var barcodes = new HashSet<String>();
        int rowCount = 0;
        int products = 0;
        int openings = 0;
        try (var parser = CSVFormat.DEFAULT.parse(new java.io.StringReader(csv.replaceFirst("^\uFEFF", "")))) {
            var records = parser.iterator();
            if (!records.hasNext() || !records.next().toList().equals(HEADERS)) {
                throw bad("Expected header: " + String.join(",", HEADERS));
            }
            while (records.hasNext()) {
                var record = records.next();
                if (++rowCount > ROW_LIMIT) throw bad("Import at most " + ROW_LIMIT + " products per file");
                try {
                    Row row = read(record);
                    if (!skus.add(row.sku())) throw new IllegalArgumentException("Duplicate SKU in the file");
                    if (row.barcode() != null && !barcodes.add(row.barcode())) {
                        throw new IllegalArgumentException("Duplicate barcode in the file");
                    }
                    boolean create = validate(actor, branch, row, lock);
                    if (create) products++;
                    if (row.quantity() != null) openings++;
                    rows.add(row);
                } catch (IllegalArgumentException e) {
                    errors.add(new RowError(record.getRecordNumber(), e.getMessage()));
                }
            }
        } catch (IOException | java.io.UncheckedIOException e) {
            throw bad("Invalid CSV structure");
        }
        if (rowCount == 0) throw bad("Include at least one product");
        return new Plan(new Preview(digest(csv), rowCount, products, openings, errors), rows);
    }

    private boolean validate(Actor actor, UUID branch, Row row, boolean lock) {
        UUID id = existingProduct(actor, row.sku(), lock);
        if (row.barcode() != null) {
            var assigned = data.sql.queryForList("SELECT id FROM product WHERE business_id=? AND barcode=?",
                actor.business(), row.barcode());
            if (!assigned.isEmpty() && !Objects.equals(id, uuid(assigned.getFirst(), "id"))) {
                throw new IllegalArgumentException("Barcode belongs to another product");
            }
        }
        if (row.category() != null) {
            var categories = data.sql.queryForList("SELECT active FROM category WHERE business_id=? AND name=?"
                + (lock ? " FOR SHARE" : ""), actor.business(), row.category());
            if (!categories.isEmpty() && Boolean.FALSE.equals(categories.getFirst().get("active"))) {
                throw new IllegalArgumentException("Category is archived");
            }
        }
        if (id == null) return true;

        var product = data.one("""
            SELECT p.name,p.barcode,p.price,p.active,c.name AS category
            FROM product p LEFT JOIN category c ON c.id=p.category_id WHERE p.id=?
            """, id);
        if (!Boolean.TRUE.equals(product.get("active")) || !Objects.equals(row.name(), product.get("name"))
                || !Objects.equals(row.barcode(), product.get("barcode"))
                || !Objects.equals(row.category(), product.get("category"))
                || row.price().compareTo(money(product, "price")) != 0) {
            throw new IllegalArgumentException("SKU already exists with different details or is archived");
        }
        if (row.quantity() != null && Boolean.TRUE.equals(data.sql.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM stock WHERE branch_id=? AND product_id=?)
            """, Boolean.class, branch, id))) throw new IllegalArgumentException("Branch stock already exists for this SKU");
        return false;
    }

    private UUID existingProduct(Actor actor, String sku, boolean lock) {
        var products = data.sql.queryForList("SELECT id FROM product WHERE business_id=? AND sku=?"
            + (lock ? " FOR SHARE" : ""), actor.business(), sku);
        return products.isEmpty() ? null : uuid(products.getFirst(), "id");
    }

    private UUID category(Actor actor, String name) {
        if (name == null) return null;
        data.sql.update("INSERT INTO category(id,business_id,name) VALUES (?,?,?) ON CONFLICT DO NOTHING",
            UUID.randomUUID(), actor.business(), name);
        return uuid(data.one("SELECT id FROM category WHERE business_id=? AND name=? AND active FOR SHARE",
            actor.business(), name), "id");
    }

    private static Row read(CSVRecord record) {
        if (record.size() != HEADERS.size()) throw new IllegalArgumentException("Expected exactly six fields");
        String sku = field(record, 0, 80, true);
        String name = field(record, 1, 200, true);
        String barcode = field(record, 2, 100, false);
        String category = field(record, 3, 100, false);
        String price = field(record, 4, 17, true);
        String quantity = field(record, 5, 9, false);
        if (!price.matches("[0-9]{1,14}(\\.[0-9]{1,2})?")) {
            throw new IllegalArgumentException("Use a nonnegative price with at most two decimal places");
        }
        if (quantity != null && !quantity.matches("[0-9]+")) {
            throw new IllegalArgumentException("Opening quantity must be a nonnegative whole number");
        }
        return new Row(record.getRecordNumber(), sku, name, barcode, category, new BigDecimal(price),
            quantity == null ? null : Integer.valueOf(quantity));
    }

    private static String field(CSVRecord record, int index, int limit, boolean required) {
        String value = record.get(index).strip();
        if ((required && value.isEmpty()) || value.length() > limit || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid " + HEADERS.get(index));
        }
        return value.isEmpty() ? null : value;
    }
}
