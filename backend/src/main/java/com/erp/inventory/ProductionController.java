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

/**
 * Production runs (the "کیوسی" sheet). Start takes lots out of the raw warehouse; completion records each output as a new lot
 * in the production warehouse, so the warehouse page fills itself.
 */
@RestController
@RequestMapping("/api/production")
@RequiredArgsConstructor
public class ProductionController {
    private final Db db;
    private final StockService stock;
    private final CostingService costing;
    private final Access access;
    private final Posting posting;
    private final Settings settings;

    private static final String LIST = """
            SELECT r.*, op.label AS operator_name, ln.label AS line_name, wh.name AS output_warehouse_name,
                   (SELECT string_agg(l.ref_code, '، ') FROM production_input i JOIN lot l ON l.id = i.lot_id WHERE i.run_id = r.id) AS input_refs,
                   (SELECT string_agg(DISTINCT pa.full_name, '، ') FROM production_input i JOIN lot l ON l.id = i.lot_id JOIN party pa ON pa.id = l.party_id WHERE i.run_id = r.id) AS party_names
                   , EXISTS (SELECT 1 FROM production_output o JOIN product p ON p.id = o.product_id LEFT JOIN product_type pt ON pt.id = p.product_type_id
                             WHERE o.run_id = r.id AND o.unit_cost IS NULL AND COALESCE(pt.bears_cost, TRUE)) AS cost_missing
            FROM production_run r LEFT JOIN lookup op ON op.id = r.operator_id LEFT JOIN lookup ln ON ln.id = r.line_id JOIN warehouse wh ON wh.id = r.output_warehouse_id
            """;

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) String status) {
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (status != null) { where.append(" AND r.status = :s"); p.put("s", status); }
        List<Long> scope = access.scope();
        if (scope != null) { where.append(" AND r.output_warehouse_id IN (:scope)"); p.put("scope", scope); }
        return db.listMap(LIST + where + " ORDER BY r.id DESC", p);
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable long id) {
        var r = db.one(LIST + " WHERE r.id = :id", "id", id);
        access.requireWarehouse(Vals.lng(r.get("outputWarehouseId")));
        r.put("inputs", db.list("""
                SELECT i.*, l.ref_code, l.unit_cost, l.unit_price, l.transport_unit, l.price_status, pr.name AS product_name, pa.full_name AS party_name, wh.name AS warehouse_name
                FROM production_input i JOIN lot l ON l.id = i.lot_id JOIN product pr ON pr.id = l.product_id LEFT JOIN party pa ON pa.id = l.party_id JOIN warehouse wh ON wh.id = i.warehouse_id
                WHERE i.run_id = :id ORDER BY i.id""", "id", id));
        r.put("outputs", db.list("""
                SELECT o.*, l.ref_code, l.price_status, pr.name AS product_name, pt.name AS product_type, sup.name AS pack_supply_name
                FROM production_output o JOIN product pr ON pr.id = o.product_id LEFT JOIN product_type pt ON pt.id = pr.product_type_id LEFT JOIN lot l ON l.id = o.lot_id LEFT JOIN product sup ON sup.id = o.pack_supply_id
                WHERE o.run_id = :id ORDER BY o.id""", "id", id));
        r.put("transportCost", db.dec("SELECT COALESCE(SUM(i.quantity * l.transport_unit), 0) FROM production_input i JOIN lot l ON l.id = i.lot_id WHERE i.run_id = :id", "id", id));
        return r;
    }

    @PostMapping
    @PreAuthorize(Access.STOCK_WRITE)
    @Transactional
    public Result start(@RequestBody Map<String, Object> in) {
        List<Map<String, Object>> inputs = Vals.rows(in, "inputs");
        if (inputs.isEmpty()) throw ApiException.bad("حداقل یک عطف ورودی لازم است");
        Long outWarehouse = Vals.lng(in.get("outputWarehouseId"));
        if (outWarehouse == null) throw ApiException.bad("انبار تولید الزامی است");
        access.requireWarehouse(outWarehouse);
        LocalDate date = Vals.reqDate(in, "docDate");
        long seq = db.next("production");
        // One input lot keeps its row number as the production ref (panel: ردیف 100 → عطف تولید 100); a mix of lots gets its own.
        String prodRef = inputs.size() == 1 ? String.valueOf(db.byId("lot", Vals.lng(inputs.get(0).get("lotId"))).get("rowNo")) : "M" + seq;
        BigDecimal total = BigDecimal.ZERO;
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("number", "P-" + seq);
        h.put("prod_ref", prodRef);
        h.put("operator_id", Vals.lng(in.get("operatorId")));
        h.put("line_id", Vals.lng(in.get("lineId")));
        h.put("doc_date", date);
        h.put("start_time", in.get("startTime"));
        h.put("output_warehouse_id", outWarehouse);
        h.put("supplies_warehouse_id", Vals.lng(in.get("suppliesWarehouseId")));
        h.put("note", in.get("note"));
        h.put("created_by", Db.currentUser());
        long id = db.insert("production_run", h);
        List<String> warnings = new ArrayList<>();
        for (var i : inputs) {
            Long lotId = Vals.lng(i.get("lotId")), wh = Vals.lng(i.get("warehouseId"));
            BigDecimal qty = Vals.dec(i.get("quantity"));
            if (lotId == null || wh == null || !Vals.pos(qty)) throw ApiException.bad("عطف، انبار و مقدار هر ورودی الزامی است");
            access.requireWarehouse(wh);
            var lot = db.byId("lot", lotId);
            stock.warnIfShort(stock.lotBalance(lotId, wh), qty, "عطف " + lot.get("refCode"), warnings);
            int bags = Vals.intv(i.get("bags"));
            db.insert("production_input", "run_id", id, "lot_id", lotId, "warehouse_id", wh, "quantity", qty, "bags", bags);
            stock.move(date, wh, lot.get("productId"), lotId, "PRODUCTION_OUT", qty.negate(), -bags, "production", id, "خروج به تولید");
            total = total.add(qty);
        }
        db.update("production_run", id, "input_weight", total);
        return Result.of(id, warnings);
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize(Access.STOCK_WRITE)
    @Transactional
    public Result complete(@PathVariable long id, @RequestBody Map<String, Object> in) {
        var run = db.byId("production_run", id);
        access.requireWarehouse(Vals.lng(run.get("outputWarehouseId")));
        if ("COMPLETED".equals(run.get("status"))) throw ApiException.conflict("این نوبت تولید قبلاً تکمیل شده است");
        List<Map<String, Object>> outputs = Vals.rows(in, "outputs");
        if (outputs.isEmpty()) throw ApiException.bad("حداقل یک خروجی لازم است");
        LocalDate date = Vals.date(run.get("docDate"));
        String prodRef = (String) run.get("prodRef");
        var firstInput = db.one("""
                SELECT pr.commodity_id, pr.variety_id FROM production_input i JOIN lot l ON l.id = i.lot_id JOIN product pr ON pr.id = l.product_id WHERE i.run_id = :r ORDER BY i.id LIMIT 1""", "r", id);
        Long suppliesWh = Vals.lng(in.get("suppliesWarehouseId"));
        if (suppliesWh == null) suppliesWh = Vals.lng(run.get("suppliesWarehouseId"));
        if (suppliesWh == null) suppliesWh = db.scalar(Long.class, "SELECT id FROM warehouse WHERE type = 'SUPPLIES' AND active ORDER BY id LIMIT 1");

        // Typed costs apply at once only for a super admin; anyone else's run waits for the accountant and the CEO.
        boolean finance = access.hasRole("SUPER_ADMIN");
        List<String> warnings = new ArrayList<>();
        BigDecimal outWeight = BigDecimal.ZERO, supplyCost = BigDecimal.ZERO;
        for (var o : outputs) {
            BigDecimal qty = Vals.dec(o.get("quantity"));
            if (!Vals.pos(qty)) throw ApiException.bad("مقدار هر خروجی باید بیشتر از صفر باشد");
            Long typeId = Vals.lng(o.get("productTypeId"));
            if (typeId == null) throw ApiException.bad("نوع کالای خروجی الزامی است");
            Long commodity = Vals.lng(o.get("commodityId")) != null ? Vals.lng(o.get("commodityId")) : Vals.lng(firstInput.get("commodityId"));
            Long variety = o.containsKey("varietyId") ? Vals.lng(o.get("varietyId")) : Vals.lng(firstInput.get("varietyId"));
            long product = stock.resolveProduct(commodity, typeId, variety, Vals.str(o.get("color")), Vals.str(o.get("sizeLabel")));
            var type = db.byId("product_type", typeId);
            String category = String.valueOf(o.getOrDefault("packCategory", "BAG"));
            int packs = Vals.intv(o.get("packs"));
            long rowNo = stock.newRowNo();
            long lot = db.insert("lot", "row_no", rowNo, "ref_code", stock.uniqueRef(outputRef(prodRef, packs, (String) type.get("refSuffix"), category)), "product_id", product,
                    "source", "PRODUCTION", "source_id", id, "pack_category", category, "gross_weight", qty, "net_weight", qty, "packs", packs,
                    "kil", o.get("kil"), "count_value", o.get("countValue"));
            Long supply = Vals.lng(o.get("packSupplyId"));
            db.insert("production_output", "run_id", id, "product_id", product, "lot_id", lot, "pack_category", category, "pack_supply_id", supply,
                    "quantity", qty, "packs", packs, "kil", o.get("kil"), "count_value", o.get("countValue"),
                    "unit_cost", finance ? CostingService.cost(o.get("unitCost")) : null);
            stock.move(date, run.get("outputWarehouseId"), product, lot, "PRODUCTION_IN", qty, packs, "production", id, "ورود تولید");
            if (supply != null && packs > 0) {
                if (suppliesWh == null) throw ApiException.bad("انبار ملزومات تعریف نشده است");
                stock.warnIfShort(stock.productBalance(supply, suppliesWh), BigDecimal.valueOf(packs), String.valueOf(db.byId("product", supply).get("name")), warnings);
                supplyCost = supplyCost.add(stock.supplyAverageCost(supply).multiply(BigDecimal.valueOf(packs)));
                stock.move(date, suppliesWh, supply, null, "SUPPLY_USE", BigDecimal.valueOf(packs).negate(), 0, "production", id, "مصرف در تولید " + run.get("number"));
                stock.warnIfBelowMin(supply, suppliesWh, warnings);
            }
            if (o.get("kil") != null || o.get("countValue") != null)
                db.insert("qc_record", "stage", "OUTPUT", "lot_id", lot, "run_id", id, "doc_date", date, "kil", o.get("kil"), "count_value", o.get("countValue"), "decision", "ACCEPTED", "created_by", Db.currentUser());
            outWeight = outWeight.add(qty);
        }

        BigDecimal inputWeight = Vals.dec(run.get("inputWeight"));
        BigDecimal imbalance = inputWeight.subtract(outWeight);
        if (imbalance.abs().compareTo(settings.num("qc.imbalance_tolerance_kg")) > 0)
            warnings.add("اختلاف وزن ورودی و خروجی " + imbalance.stripTrailingZeros().toPlainString() + " کیلو است (ورودی " + inputWeight.stripTrailingZeros().toPlainString() + "، خروجی " + outWeight.stripTrailingZeros().toPlainString() + ")");

        BigDecimal sideCosts = Vals.rial(Vals.nonNeg(in.get("sideCosts"), "هزینه‌های جانبی"));
        db.update("production_run", id, "status", "COMPLETED", "end_time", in.get("endTime"), "side_costs", sideCosts, "supply_cost", Vals.rial(supplyCost),
                "output_weight", outWeight, "imbalance", imbalance, "supplies_warehouse_id", suppliesWh);
        if (costing.settleRun(id, date)) warnings.add("قیمت تمام‌شده‌ی بعضی خروجی‌ها وارد نشده است؛ حسابداری آن را از صفحه‌ی تولید وارد می‌کند");
        return Result.of(id, get(id), warnings);
    }

    /** The accountant enters or changes the hand-set cost of each output; goods already sold take the difference to cost of goods sold. */
    /**
     * The cost of each output, typed by hand. A super admin's figures apply at once; an accountant's wait for a super admin
     * (the CEO) to approve them. Goods already sold take the difference to cost of goods sold.
     */
    @PutMapping("/{id}/costs")
    @PreAuthorize(Access.FINANCE)
    @Transactional
    public Result setCosts(@PathVariable long id, @RequestBody Map<String, Object> in) {
        db.byId("production_run", id);
        Map<Long, BigDecimal> costs = new LinkedHashMap<>();
        for (var o : Vals.rows(in, "outputs")) {
            Long outputId = Vals.lng(o.get("id"));
            if (outputId == null) throw ApiException.bad("ردیف خروجی مشخص نیست");
            if (db.scalar(Long.class, "SELECT count(*) FROM production_output WHERE id = :i AND run_id = :r", "i", outputId, "r", id) == 0)
                throw ApiException.bad("این خروجی مال این نوبت تولید نیست");
            costs.put(outputId, CostingService.cost(o.get("unitCost")));
        }
        if (!access.hasRole("SUPER_ADMIN")) {
            costing.proposeRunCosts(id, costs);
            return Result.of(id, get(id), List.of("قیمت‌ها ثبت شد و منتظر تأیید مدیرعامل یا سوپر ادمین است"));
        }
        boolean missing = costing.applyRunCosts(id, costs, docDate(in));
        return Result.of(id, get(id), missing ? List.of("هنوز قیمت تمام‌شده‌ی بعضی خروجی‌ها وارد نشده است") : List.of());
    }

    @PostMapping("/{id}/costs/approve")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public Result approveCosts(@PathVariable long id, @RequestBody(required = false) Map<String, Object> in) {
        boolean missing = costing.approveRun(id, docDate(in));
        return Result.of(id, get(id), missing ? List.of("هنوز قیمت تمام‌شده‌ی بعضی خروجی‌ها وارد نشده است") : List.of());
    }

    @PostMapping("/{id}/costs/reject")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public Result rejectCosts(@PathVariable long id) {
        costing.rejectRun(id);
        return Result.of(id, get(id), List.of());
    }

    private static LocalDate docDate(Map<String, Object> in) {
        return in == null || in.get("docDate") == null || String.valueOf(in.get("docDate")).isBlank() ? LocalDate.now() : Vals.reqDate(in, "docDate");
    }

    /** Examples: 100-60-A (60 cartons of screen 1), 100-2-L, unpacked 100-1LN, soil and waste 100-1-Z (suffixes from Kian, Q8). */
    static String outputRef(String prodRef, int packs, String suffix, String category) {
        String sfx = suffix == null || suffix.isBlank() ? "X" : suffix;
        if ("UNPACKED".equals(category)) return prodRef + "-1" + sfx + "N";
        return prodRef + "-" + packs + "-" + sfx;
    }
}
