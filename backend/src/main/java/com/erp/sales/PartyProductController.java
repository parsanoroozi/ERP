package com.erp.sales;

import com.erp.accounting.Posting;
import com.erp.common.*;
import com.erp.core.Settings;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

/** Customers and suppliers share one record and one account. Products also live here. */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class PartyProductController {
    private static final Set<String> PARTY_COLS = Set.of("is_customer", "is_supplier", "person_type", "economic_code", "full_name", "national_code", "phone", "account_number",
            "province", "city", "owner_user_id", "commodity_id", "product_type_id", "variety_id", "credit_limit", "notes", "active");
    private static final Set<String> PRODUCT_COLS = Set.of("name", "unit", "pack_weight", "min_stock", "color", "size_label", "active");

    private final Db db;
    private final Settings settings;
    private final Posting posting;
    private final Access access;
    private final com.erp.inventory.StockService stock;

    private Map<String, Object> pick(Map<String, Object> in, Set<String> cols) {
        Map<String, Object> v = new LinkedHashMap<>();
        in.forEach((k, val) -> { if (cols.contains(Db.snake(k))) v.put(Db.snake(k), val); });
        return v;
    }

    @GetMapping("/parties")
    public List<Map<String, Object>> parties(@RequestParam(required = false) String role, @RequestParam(defaultValue = "false") boolean includeInactive) {
        Map<String, Object> p = new HashMap<>();
        p.put("acc", settings.account("party"));
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if ("customer".equals(role)) where.append(" AND pa.is_customer");
        if ("supplier".equals(role)) where.append(" AND pa.is_supplier");
        if (!includeInactive) where.append(" AND pa.active");
        var rows = db.listMap("""
                SELECT pa.*, u.full_name AS owner_name, c.name AS commodity_name, pt.name AS product_type_name, v.name AS variety_name,
                  COALESCE((SELECT SUM(l.debit) FROM voucher_line l JOIN voucher vo ON vo.id = l.voucher_id WHERE l.party_id = pa.id AND l.account_id = :acc AND vo.status = 'POSTED'), 0) AS debit_total,
                  COALESCE((SELECT SUM(l.credit) FROM voucher_line l JOIN voucher vo ON vo.id = l.voucher_id WHERE l.party_id = pa.id AND l.account_id = :acc AND vo.status = 'POSTED'), 0) AS credit_total
                FROM party pa LEFT JOIN app_user u ON u.id = pa.owner_user_id LEFT JOIN commodity c ON c.id = pa.commodity_id
                LEFT JOIN product_type pt ON pt.id = pa.product_type_id LEFT JOIN variety v ON v.id = pa.variety_id
                """ + where + " ORDER BY pa.id DESC", p);
        // Warehouse keepers need the names and contact details, but not money.
        if (access.isKeeper()) rows.forEach(r -> { r.remove("debitTotal"); r.remove("creditTotal"); r.remove("creditLimit"); r.remove("accountNumber"); });
        return rows;
    }

    @PostMapping("/parties")
    @PreAuthorize(Access.FINANCE)
    @Transactional
    public Map<String, Object> createParty(@RequestBody Map<String, Object> in) {
        if (in.get("fullName") == null || String.valueOf(in.get("fullName")).isBlank()) throw ApiException.bad("نام الزامی است");
        Map<String, Object> v = pick(in, PARTY_COLS);
        v.put("serial", String.valueOf(1000 + db.next("party")));
        return Map.of("id", db.insert("party", v), "serial", v.get("serial"));
    }

    @PutMapping("/parties/{id}")
    @PreAuthorize(Access.FINANCE)
    @Transactional
    public void updateParty(@PathVariable long id, @RequestBody Map<String, Object> in) {
        Map<String, Object> v = pick(in, PARTY_COLS);
        if (in.get("version") != null) v.put("version", in.get("version"));
        db.update("party", id, v);
    }

    /** Every voucher line on the person's account with a running balance: the history of dealings. */
    @GetMapping("/parties/{id}/statement")
    @PreAuthorize(Access.FINANCE)
    public Map<String, Object> statement(@PathVariable long id) {
        var rows = db.list("""
                SELECT v.id AS voucher_id, v.number AS voucher_number, v.doc_date, COALESCE(l.description, v.description) AS description, l.debit, l.credit
                FROM voucher_line l JOIN voucher v ON v.id = l.voucher_id WHERE l.party_id = :p AND l.account_id = :a AND v.status = 'POSTED' ORDER BY v.doc_date, v.id, l.id""",
                "p", id, "a", settings.account("party"));
        BigDecimal bal = BigDecimal.ZERO;
        for (var r : rows) {
            bal = bal.add(Vals.dec(r.get("debit"))).subtract(Vals.dec(r.get("credit")));
            r.put("balance", bal);
        }
        return Map.of("party", db.byId("party", id), "rows", rows, "balance", bal);
    }

    @GetMapping("/products")
    public List<Map<String, Object>> products(@RequestParam(required = false) String kind) {
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (kind != null) { where.append(" AND pr.kind = :k"); p.put("k", kind); }
        return db.listMap("""
                SELECT pr.*, c.name AS commodity_name, pt.name AS product_type_name, v.name AS variety_name
                FROM product pr LEFT JOIN commodity c ON c.id = pr.commodity_id LEFT JOIN product_type pt ON pt.id = pr.product_type_id LEFT JOIN variety v ON v.id = pr.variety_id
                """ + where + " ORDER BY pr.kind, pr.id", p);
    }

    @PostMapping("/products")
    @Transactional
    public Map<String, Object> createProduct(@RequestBody Map<String, Object> in) {
        if ("SUPPLY".equals(in.get("kind"))) {
            if (in.get("name") == null) throw ApiException.bad("نام الزامی است");
            Map<String, Object> v = pick(in, PRODUCT_COLS);
            v.put("sku", "SUP-" + String.format("%04d", db.next("sku_supply")));
            v.put("kind", "SUPPLY");
            v.putIfAbsent("unit", "عدد");
            return Map.of("id", db.insert("product", v));
        }
        long id = stock.resolveProduct(in);
        db.update("product", id, pick(in, Set.of("min_stock", "pack_weight")));
        return Map.of("id", id);
    }

    @PutMapping("/products/{id}")
    @Transactional
    public void updateProduct(@PathVariable long id, @RequestBody Map<String, Object> in) {
        Map<String, Object> v = pick(in, PRODUCT_COLS);
        if (in.get("version") != null) v.put("version", in.get("version"));
        db.update("product", id, v);
    }
}
