package com.erp.inventory;

import com.erp.accounting.Posting;
import com.erp.common.*;
import com.erp.core.Settings;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** Stock views, QC on lots, mixing, count corrections and opening balances. */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class StockController {
    private final Db db;
    private final StockService stock;
    private final Access access;
    private final Posting posting;
    private final Settings settings;
    private final CostingService costing;

    private void addScope(StringBuilder where, Map<String, Object> p, String column) {
        List<Long> scope = access.scope();
        if (scope != null) { where.append(" AND ").append(column).append(" IN (:scope)"); p.put("scope", scope); }
    }

    /** Current stock per lot and warehouse. */
    @GetMapping("/stock/lots")
    public List<Map<String, Object>> lots(@RequestParam(required = false) Long warehouseId, @RequestParam(defaultValue = "false") boolean includeZero) {
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (warehouseId != null) { where.append(" AND m.warehouse_id = :w"); p.put("w", warehouseId); }
        addScope(where, p, "m.warehouse_id");
        return db.listMap("""
                SELECT l.id AS lot_id, l.ref_code, l.row_no, l.source, l.kil, l.count_value, l.gross_weight, l.waste_weight, l.net_weight, l.unit_cost, l.unit_price, l.price_status, l.pack_category,
                       m.warehouse_id, wh.name AS warehouse_name, pr.id AS product_id, pr.name AS product_name, pr.sku, pr.kind, pr.unit, pr.product_type_id, pt.name AS product_type,
                       c.name AS commodity, v.name AS variety, pa.full_name AS party_name,
                       SUM(m.quantity) AS balance, SUM(m.packs) AS packs, MIN(m.at) AS entered_at
                FROM stock_movement m JOIN lot l ON l.id = m.lot_id JOIN product pr ON pr.id = l.product_id JOIN warehouse wh ON wh.id = m.warehouse_id
                LEFT JOIN product_type pt ON pt.id = pr.product_type_id LEFT JOIN commodity c ON c.id = pr.commodity_id LEFT JOIN variety v ON v.id = pr.variety_id LEFT JOIN party pa ON pa.id = l.party_id
                """ + where + """
                 GROUP BY l.id, m.warehouse_id, wh.name, pr.id, pt.name, c.name, v.name, pa.full_name
                """ + (includeZero ? "" : " HAVING SUM(m.quantity) <> 0") + " ORDER BY l.id DESC", p);
    }

    /** Balance cards at the top of each warehouse page, updated live because they are just movement totals. */
    @GetMapping("/stock/summary")
    public List<Map<String, Object>> summary(@RequestParam(required = false) Long warehouseId) {
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (warehouseId != null) { where.append(" AND m.warehouse_id = :w"); p.put("w", warehouseId); }
        addScope(where, p, "m.warehouse_id");
        return db.listMap("""
                SELECT m.warehouse_id, wh.name AS warehouse_name, COALESCE(pt.name, pr.name) AS label, pr.kind, pr.unit, SUM(m.quantity) AS balance, SUM(m.packs) AS packs
                FROM stock_movement m JOIN product pr ON pr.id = m.product_id JOIN warehouse wh ON wh.id = m.warehouse_id LEFT JOIN product_type pt ON pt.id = pr.product_type_id
                """ + where + " GROUP BY m.warehouse_id, wh.name, COALESCE(pt.name, pr.name), pr.kind, pr.unit, pt.sort_order ORDER BY m.warehouse_id, pt.sort_order NULLS LAST", p);
    }

    /** The warehouse ledger, with the same columns as the warehouse sheets of the panel. */
    @GetMapping("/stock/movements")
    public List<Map<String, Object>> movements(@RequestParam(required = false) Long warehouseId, @RequestParam(required = false) Long lotId,
                                               @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to, @RequestParam(defaultValue = "1000") int limit) {
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (warehouseId != null) { where.append(" AND m.warehouse_id = :w"); p.put("w", warehouseId); }
        if (lotId != null) { where.append(" AND m.lot_id = :lot"); p.put("lot", lotId); }
        if (from != null) { where.append(" AND m.doc_date >= :from"); p.put("from", from); }
        if (to != null) { where.append(" AND m.doc_date <= :to"); p.put("to", to); }
        addScope(where, p, "m.warehouse_id");
        p.put("limit", Math.min(limit, 5000));
        return db.listMap("""
                SELECT m.*, wh.name AS warehouse_name, l.ref_code, l.row_no, l.kil, l.count_value, l.gross_weight, l.net_weight, l.pack_category,
                       pr.name AS product_name, pr.kind, pr.unit, c.name AS commodity, pt.name AS product_type, v.name AS variety, pa.full_name AS party_name
                FROM stock_movement m JOIN warehouse wh ON wh.id = m.warehouse_id JOIN product pr ON pr.id = m.product_id LEFT JOIN lot l ON l.id = m.lot_id
                LEFT JOIN commodity c ON c.id = pr.commodity_id LEFT JOIN product_type pt ON pt.id = pr.product_type_id LEFT JOIN variety v ON v.id = pr.variety_id LEFT JOIN party pa ON pa.id = l.party_id
                """ + where + " ORDER BY m.id DESC LIMIT :limit", p);
    }

    @GetMapping("/stock/low")
    public List<Map<String, Object>> low() {
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE p.min_stock IS NOT NULL AND p.active");
        addScope(where, p, "m.warehouse_id");
        return db.listMap("""
                SELECT p.id, p.name, p.unit, p.min_stock, m.warehouse_id, wh.name AS warehouse_name, COALESCE(SUM(m.quantity), 0) AS balance
                FROM product p LEFT JOIN stock_movement m ON m.product_id = p.id LEFT JOIN warehouse wh ON wh.id = m.warehouse_id
                """ + where + " GROUP BY p.id, m.warehouse_id, wh.name HAVING COALESCE(SUM(m.quantity), 0) < p.min_stock ORDER BY p.name", p);
    }

    /** Incoming QC: kil, count, grading, waste (bags, soil, thread) and rejection of all or part of a load. */
    @PostMapping("/qc")
    @PreAuthorize(Access.STOCK_WRITE)
    @Transactional
    public Result qc(@RequestBody Map<String, Object> in) {
        Long lotId = Vals.lng(in.get("lotId"));
        if (lotId == null) throw ApiException.bad("عطف الزامی است");
        Long warehouse = Vals.lng(in.get("warehouseId"));
        if (warehouse == null) throw ApiException.bad("انبار الزامی است");
        access.requireWarehouse(warehouse);
        var lot = db.byId("lot", lotId);
        String stage = String.valueOf(in.getOrDefault("stage", "INCOMING"));
        String decision = String.valueOf(in.getOrDefault("decision", "ACCEPTED"));
        BigDecimal waste = Vals.dec(in.get("wasteWeight"));
        BigDecimal rejected = Vals.dec(in.get("rejectedWeight"));
        if (waste.signum() < 0 || rejected.signum() < 0) throw ApiException.bad("وزن منفی مجاز نیست");
        LocalDate date = Vals.reqDate(in, "docDate");
        BigDecimal balance = stock.lotBalance(lotId, warehouse);
        if ("REJECTED".equals(decision) && rejected.signum() == 0) rejected = balance;
        if ("ACCEPTED".equals(decision) && rejected.signum() != 0) throw ApiException.bad("برای بار پذیرفته‌شده وزن مرجوعی معنا ندارد");
        if ("PARTIAL".equals(decision) && rejected.signum() == 0) throw ApiException.bad("وزن مرجوعی را وارد کنید");

        List<String> warnings = new ArrayList<>();
        stock.warnIfShort(balance, waste.add(rejected), "عطف " + lot.get("refCode"), warnings);
        int rejectedBags = Vals.intv(in.get("rejectedBags"));
        long id = db.insert("qc_record", "stage", stage, "lot_id", lotId, "run_id", Vals.lng(in.get("runId")), "doc_date", date, "kil", in.get("kil"), "count_value", in.get("countValue"),
                "grade_note", in.get("gradeNote"), "waste_weight", waste, "decision", decision, "rejected_weight", rejected, "rejected_bags", rejectedBags,
                "note", in.get("note"), "created_by", Db.currentUser());
        if (waste.signum() > 0) stock.move(date, warehouse, lot.get("productId"), lotId, "QC_WASTE", waste.negate(), 0, "qc", id, "ضایعات پس از تخلیه بار");
        if (rejected.signum() > 0) stock.move(date, warehouse, lot.get("productId"), lotId, "RETURN_TO_SUPPLIER", rejected.negate(), -rejectedBags, "qc", id, "مرجوعی به تأمین‌کننده");

        Map<String, Object> update = new HashMap<>();
        if (in.get("kil") != null) update.put("kil", in.get("kil"));
        if (in.get("countValue") != null) update.put("count_value", in.get("countValue"));
        if (waste.signum() > 0 || rejected.signum() > 0) {
            update.put("waste_weight", Vals.dec(lot.get("wasteWeight")).add(waste));
            update.put("net_weight", Vals.dec(lot.get("netWeight")).subtract(waste).subtract(rejected));
            db.exec("UPDATE waybill_line SET net_weight = net_weight - :d WHERE lot_id = :l", "d", waste.add(rejected), "l", lotId);
            Long invoiced = db.scalar(Long.class, """
                    SELECT count(*) FROM invoice_line il JOIN invoice i ON i.id = il.invoice_id WHERE il.lot_id = :l AND i.kind = 'PURCHASE' AND i.status = 'ACTIVE'""", "l", lotId);
            if (invoiced > 0) warnings.add("این عطف فاکتور خرید دارد؛ برای اصلاح مبلغ، فاکتور اصلاحی ثبت کنید");
        }
        db.update("lot", lotId, update);
        return Result.of(id, warnings);
    }

    @GetMapping("/qc")
    public List<Map<String, Object>> qcList(@RequestParam(required = false) Long lotId) {
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (lotId != null) { where.append(" AND q.lot_id = :l"); p.put("l", lotId); }
        return db.listMap("""
                SELECT q.*, l.ref_code, pr.name AS product_name, pa.full_name AS party_name FROM qc_record q JOIN lot l ON l.id = q.lot_id JOIN product pr ON pr.id = l.product_id LEFT JOIN party pa ON pa.id = l.party_id
                """ + where + " ORDER BY q.id DESC LIMIT 1000", p);
    }

    /** Mixing: leftovers of several lots go out and one new lot comes in. */
    @PostMapping("/stock/mix")
    @PreAuthorize(Access.STOCK_WRITE)
    @Transactional
    public Result mix(@RequestBody Map<String, Object> in) {
        Long warehouse = Vals.lng(in.get("warehouseId"));
        if (warehouse == null) throw ApiException.bad("انبار الزامی است");
        access.requireWarehouse(warehouse);
        List<Map<String, Object>> sources = Vals.rows(in, "sources");
        if (sources.isEmpty()) throw ApiException.bad("حداقل یک عطف برای میکس لازم است");
        LocalDate date = Vals.reqDate(in, "docDate");
        List<String> warnings = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        Object product = in.get("productId");
        if (product == null) product = db.byId("lot", Vals.lng(sources.get(0).get("lotId"))).get("productId");
        long rowNo = stock.newRowNo();
        int packs = Vals.intv(in.get("packs"));
        long newLot = db.insert("lot", "row_no", rowNo, "ref_code", stock.uniqueRef("M-" + rowNo), "product_id", product, "source", "MIX", "pack_category", in.getOrDefault("packCategory", "BAG"), "packs", packs);
        for (var s : sources) {
            Long lotId = Vals.lng(s.get("lotId"));
            BigDecimal qty = Vals.dec(s.get("quantity"));
            if (!Vals.pos(qty)) throw ApiException.bad("مقدار میکس باید بیشتر از صفر باشد");
            var lot = db.byId("lot", lotId);
            stock.warnIfShort(stock.lotBalance(lotId, warehouse), qty, "عطف " + lot.get("refCode"), warnings);
            stock.move(date, warehouse, lot.get("productId"), lotId, "MIX_OUT", qty.negate(), -Vals.intv(s.get("bags")), "mix", newLot, null);
            total = total.add(qty);
        }
        db.update("lot", newLot, "gross_weight", total, "net_weight", total, "source_id", newLot);
        stock.move(date, warehouse, product, newLot, "MIX_IN", total, packs, "mix", newLot, null);
        // The mix's cost is typed by hand later; until then the value of what went in sits on the variance account.
        db.update("lot", newLot, "unit_cost", BigDecimal.ZERO, "price_status", "NONE");
        costing.settleMix(newLot, date);
        warnings.add("قیمت تمام‌شده‌ی میکس را حسابداری در صفحه‌ی تولید، بخش «میکس‌ها» وارد می‌کند");
        return Result.of(newLot, warnings);
    }

    @GetMapping("/stock/mixes")
    @PreAuthorize(Access.FINANCE)
    public List<Map<String, Object>> mixes() {
        return db.list("""
                SELECT l.id, l.ref_code, l.net_weight, l.packs, l.unit_cost, l.price_status, l.pending_unit_cost, l.cost_pending, l.cost_proposed_by, l.cost_approved_by,
                       pr.name AS product_name, (SELECT min(m.doc_date) FROM stock_movement m WHERE m.lot_id = l.id) AS doc_date,
                       (SELECT COALESCE(SUM(-m.quantity * s.unit_cost), 0) FROM stock_movement m JOIN lot s ON s.id = m.lot_id
                        WHERE m.source_type = 'mix' AND m.source_id = l.id AND m.type = 'MIX_OUT') AS input_value,
                       (SELECT string_agg(s.ref_code, '، ') FROM stock_movement m JOIN lot s ON s.id = m.lot_id
                        WHERE m.source_type = 'mix' AND m.source_id = l.id AND m.type = 'MIX_OUT') AS source_refs
                FROM lot l JOIN product pr ON pr.id = l.product_id WHERE l.source = 'MIX' ORDER BY l.id DESC""");
    }

    /** Same rule as production: a super admin's figure applies at once, an accountant's waits for approval. */
    @PutMapping("/stock/mixes/{lotId}/cost")
    @PreAuthorize(Access.FINANCE)
    @Transactional
    public Result mixCost(@PathVariable long lotId, @RequestBody Map<String, Object> in) {
        BigDecimal cost = CostingService.cost(in.get("unitCost"));
        if (!access.hasRole("SUPER_ADMIN")) {
            costing.proposeMixCost(lotId, cost);
            return Result.of(lotId, List.of("قیمت ثبت شد و منتظر تأیید مدیرعامل یا سوپر ادمین است"));
        }
        costing.applyMixCost(lotId, cost, docDate(in));
        return Result.ok(lotId);
    }

    @PostMapping("/stock/mixes/{lotId}/cost/approve")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public Result approveMixCost(@PathVariable long lotId, @RequestBody(required = false) Map<String, Object> in) {
        costing.approveMix(lotId, docDate(in));
        return Result.ok(lotId);
    }

    @PostMapping("/stock/mixes/{lotId}/cost/reject")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public Result rejectMixCost(@PathVariable long lotId) {
        costing.rejectMix(lotId);
        return Result.ok(lotId);
    }

    private static LocalDate docDate(Map<String, Object> in) {
        return in == null || in.get("docDate") == null || String.valueOf(in.get("docDate")).isBlank() ? LocalDate.now() : Vals.reqDate(in, "docDate");
    }

    /** Fixing a difference between the physical count and the system. Super admin only. */
    @PostMapping("/stock/adjust")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public Result adjust(@RequestBody Map<String, Object> in) {
        Long warehouse = Vals.lng(in.get("warehouseId"));
        BigDecimal qty = Vals.dec(in.get("quantity"));
        if (warehouse == null || qty.signum() == 0) throw ApiException.bad("انبار و مقدار الزامی است");
        if (in.get("note") == null || String.valueOf(in.get("note")).isBlank()) throw ApiException.bad("دلیل اصلاح الزامی است");
        LocalDate date = Vals.reqDate(in, "docDate");
        Long lotId = Vals.lng(in.get("lotId"));
        Object product;
        BigDecimal unit;
        if (lotId != null) {
            var lot = db.byId("lot", lotId);
            product = lot.get("productId");
            unit = Vals.dec(lot.get("unitCost"));
        } else {
            product = Vals.lng(in.get("productId"));
            if (product == null) throw ApiException.bad("عطف یا کالا الزامی است");
            unit = stock.supplyAverageCost(product);
        }
        stock.move(date, warehouse, product, lotId, "ADJUSTMENT", qty, Vals.intv(in.get("packs")), "adjust", null, String.valueOf(in.get("note")));
        BigDecimal value = Vals.rial(qty.abs().multiply(unit));
        long inventory = settings.account("NUT".equals(db.byId("product", product).get("kind")) ? "inventory" : "supplies");
        long adj = settings.account("stock_adjustment");
        posting.auto(date, "adjust", null, "اصلاح موجودی: " + in.get("note"), qty.signum() > 0
                ? List.of(Posting.Line.dr(inventory, value), Posting.Line.cr(adj, value))
                : List.of(Posting.Line.dr(adj, value), Posting.Line.cr(inventory, value)));
        return Result.ok(null);
    }

    /** Opening stock on the first day of using the system. */
    @PostMapping("/stock/opening")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public Result opening(@RequestBody Map<String, Object> in) {
        Long warehouse = Vals.lng(in.get("warehouseId"));
        if (warehouse == null) throw ApiException.bad("انبار الزامی است");
        BigDecimal qty = Vals.dec(in.get("quantity"));
        if (!Vals.pos(qty)) throw ApiException.bad("مقدار باید بیشتر از صفر باشد");
        LocalDate date = Vals.reqDate(in, "docDate");
        long product = stock.resolveProduct(in);
        BigDecimal price = Vals.dec(in.get("unitPrice"));
        long rowNo = stock.newRowNo();
        int packs = Vals.intv(in.get("packs"));
        long lot = db.insert("lot", "row_no", rowNo, "ref_code", stock.uniqueRef(rowNo + "-" + packs), "product_id", product, "party_id", Vals.lng(in.get("partyId")), "source", "OPENING",
                "gross_weight", qty, "net_weight", qty, "packs", packs, "pack_category", "BAG", "unit_price", price, "unit_cost", price, "price_status", "FINAL",
                "kil", in.get("kil"), "count_value", in.get("countValue"));
        stock.move(date, warehouse, product, lot, "OPENING", qty, packs, "opening", lot, null);
        BigDecimal value = Vals.rial(qty.multiply(price));
        long inventory = settings.account("NUT".equals(db.byId("product", product).get("kind")) ? "inventory" : "supplies");
        posting.auto(date, "opening", lot, "موجودی اول دوره عطف " + rowNo, List.of(Posting.Line.dr(inventory, value), Posting.Line.cr(settings.account("opening_equity"), value)));
        return Result.ok(lot);
    }
}
