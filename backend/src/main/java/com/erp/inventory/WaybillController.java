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

/** Waybills: goods coming in (each row becomes a lot), going out, or moving between warehouses. */
@RestController
@RequestMapping("/api/waybills")
@RequiredArgsConstructor
public class WaybillController {
    private final Db db;
    private final StockService stock;
    private final Access access;
    private final Posting posting;
    private final Settings settings;

    private static final String LIST = """
            SELECT w.*, b.name AS branch_name, wh.name AS warehouse_name, tw.name AS to_warehouse_name, p.full_name AS party_name, p.serial AS party_serial, p.phone AS party_phone,
                   t.label AS transport_type,
                   (SELECT count(*) FROM invoice i WHERE i.waybill_id = w.id AND i.status = 'ACTIVE' AND i.kind IN ('PURCHASE','SALE')) AS invoice_count
            FROM waybill w JOIN branch b ON b.id = w.branch_id JOIN warehouse wh ON wh.id = w.warehouse_id
            LEFT JOIN warehouse tw ON tw.id = w.to_warehouse_id LEFT JOIN party p ON p.id = w.party_id LEFT JOIN lookup t ON t.id = w.transport_type_id
            """;

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) String direction, @RequestParam(defaultValue = "false") boolean includeVoid,
                                          @RequestParam(defaultValue = "false") boolean uninvoiced) {
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (direction != null) { where.append(" AND w.direction = :d"); p.put("d", direction); }
        if (!includeVoid) where.append(" AND w.status = 'ACTIVE'");
        if (uninvoiced) where.append(" AND NOT EXISTS (SELECT 1 FROM invoice i WHERE i.waybill_id = w.id AND i.status = 'ACTIVE' AND i.kind IN ('PURCHASE','SALE'))");
        List<Long> scope = access.scope();
        if (scope != null) { where.append(" AND (w.warehouse_id IN (:scope) OR w.to_warehouse_id IN (:scope))"); p.put("scope", scope); }
        return db.listMap(LIST + where + " ORDER BY w.id DESC", p);
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable long id) {
        var w = db.one(LIST + " WHERE w.id = :id", "id", id);
        List<Long> scope = access.scope();
        if (scope != null && !scope.contains(Vals.lng(w.get("warehouseId"))) && !scope.contains(Vals.lng(w.get("toWarehouseId"))))
            throw ApiException.forbidden("به این انبار دسترسی ندارید");
        w.put("lines", db.list("""
                SELECT wl.*, pr.name AS product_name, pr.sku, pr.kind AS product_kind, pr.unit AS product_unit, l.ref_code, l.unit_cost, l.unit_price FROM waybill_line wl
                JOIN product pr ON pr.id = wl.product_id LEFT JOIN lot l ON l.id = wl.lot_id WHERE wl.waybill_id = :id ORDER BY wl.row_no""", "id", id));
        return w;
    }

    @PostMapping
    @PreAuthorize(Access.STOCK_WRITE)
    @Transactional
    public Result create(@RequestBody Map<String, Object> in) {
        String direction = Vals.str(in.get("direction"));
        Long warehouse = Vals.lng(in.get("warehouseId"));
        if (warehouse == null) throw ApiException.bad("انبار الزامی است");
        access.requireWarehouse(warehouse);
        List<Map<String, Object>> lines = Vals.rows(in, "lines");
        if (lines.isEmpty()) throw ApiException.bad("حداقل یک ردیف کالا لازم است");
        LocalDate date = Vals.reqDate(in, "docDate");
        Long toWarehouse = Vals.lng(in.get("toWarehouseId"));
        Long party = Vals.lng(in.get("partyId"));
        if ("IN".equals(direction) && party == null) throw ApiException.bad("تأمین‌کننده الزامی است");
        if ("TRANSFER".equals(direction) && (toWarehouse == null || toWarehouse.equals(warehouse))) throw ApiException.bad("انبار مقصد باید با مبدأ فرق داشته باشد");

        BigDecimal totalWeight = lines.stream().map(l -> Vals.dec(l.get("grossWeight")).signum() != 0 ? Vals.dec(l.get("grossWeight")) : Vals.dec(l.get("quantity")))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int totalBags = lines.stream().mapToInt(l -> Vals.intv(l.get("bags"))).sum();
        Long branch = Vals.lng(in.get("branchId"));
        if (branch == null) branch = Vals.lng(db.byId("warehouse", warehouse).get("branchId"));
        String prefix = switch (String.valueOf(direction)) { case "IN" -> "IN-"; case "OUT" -> "OUT-"; case "TRANSFER" -> "TR-"; default -> throw ApiException.bad("نوع حواله معتبر نیست"); };

        Map<String, Object> h = new LinkedHashMap<>();
        h.put("number", prefix + db.next("waybill_" + direction));
        h.put("direction", direction);
        h.put("doc_date", date);
        h.put("branch_id", branch);
        h.put("warehouse_id", warehouse);
        h.put("to_warehouse_id", toWarehouse);
        h.put("party_id", party);
        h.put("transport_type_id", Vals.lng(in.get("transportTypeId")));
        h.put("bill_number", in.get("billNumber"));
        h.put("transport_cost", Vals.nonNeg(in.get("transportCost"), "هزینه حمل"));
        h.put("transport_payer", in.getOrDefault("transportPayer", "US"));
        h.put("driver_name", in.get("driverName"));
        h.put("vehicle_plate", in.get("vehiclePlate"));
        h.put("driver_phone", in.get("driverPhone"));
        h.put("origin_note", in.get("originNote"));
        h.put("description", in.get("description"));
        h.put("total_weight", totalWeight);
        h.put("total_bags", totalBags);
        h.put("created_by", Db.currentUser());
        long id = db.insert("waybill", h);

        List<String> warnings = new ArrayList<>();
        int row = 1;
        for (var l : lines) {
            switch (direction) {
                case "IN" -> receiveLine(id, row, l, warehouse, party, date, totalBags);
                case "OUT" -> issueLine(id, row, l, warehouse, date, warnings);
                default -> transferLine(id, row, l, warehouse, toWarehouse, date, warnings);
            }
            row++;
        }
        if ("TRANSFER".equals(direction) && "US".equals(h.get("transport_payer"))) {
            BigDecimal cost = Vals.dec(h.get("transport_cost"));
            posting.auto(date, "waybill", id, "هزینه حمل انتقال " + h.get("number"),
                    List.of(Posting.Line.dr(settings.account("shipping_expense"), cost), Posting.Line.cr(settings.account("transport_payable"), cost)));
        }
        return Result.of(id, warnings);
    }

    /** The ref code is row number + total bags of the whole waybill: "در حواله انبار اگر چند مورد ثبت شد ... جمع کیسه انها به عنوان عطف انبار بخوره". */
    private void receiveLine(long waybillId, int row, Map<String, Object> l, long warehouse, Long party, LocalDate date, int totalBags) {
        BigDecimal gross = Vals.dec(l.get("grossWeight"));
        if (!Vals.pos(gross)) throw ApiException.bad("وزن ناخالص ردیف " + row + " باید بیشتر از صفر باشد");
        BigDecimal waste = Vals.dec(l.get("wasteWeight"));
        if (waste.compareTo(gross) > 0) throw ApiException.bad("ضایعات ردیف " + row + " از وزن ناخالص بیشتر است");
        BigDecimal net = gross.subtract(waste);
        long product = stock.resolveProduct(l);
        int bags = Vals.intv(l.get("bags"));
        long rowNo = stock.newRowNo();
        long lot = db.insert("lot", "row_no", rowNo, "ref_code", stock.uniqueRef(rowNo + "-" + totalBags), "product_id", product, "party_id", party, "source", "RECEIPT",
                "source_id", waybillId, "gross_weight", gross, "waste_weight", waste, "net_weight", net, "packs", bags, "pack_category", "BAG",
                "kil", l.get("kil"), "count_value", l.get("countValue"));
        db.insert("waybill_line", "waybill_id", waybillId, "row_no", row, "product_id", product, "lot_id", lot, "gross_weight", gross, "net_weight", net, "bags", bags,
                "unit", db.byId("product", product).get("unit"));
        stock.move(date, warehouse, product, lot, "RECEIPT", net, bags, "waybill", waybillId, null);
    }

    private record Picked(Object productId, Object lotId, BigDecimal qty, int bags, String label, BigDecimal available) {}

    private Picked pick(Map<String, Object> l, long warehouse, int row) {
        Long lotId = Vals.lng(l.get("lotId"));
        BigDecimal qty = Vals.dec(l.get("quantity"));
        if (!Vals.pos(qty)) throw ApiException.bad("مقدار ردیف " + row + " باید بیشتر از صفر باشد");
        if (lotId != null) {
            var lot = db.byId("lot", lotId);
            return new Picked(lot.get("productId"), lotId, qty, Vals.intv(l.get("bags")), "عطف " + lot.get("refCode"), stock.lotBalance(lotId, warehouse));
        }
        Long product = Vals.lng(l.get("productId"));
        if (product == null) throw ApiException.bad("عطف یا کالای ردیف " + row + " مشخص نیست");
        return new Picked(product, null, qty, Vals.intv(l.get("bags")), String.valueOf(db.byId("product", product).get("name")), stock.productBalance(product, warehouse));
    }

    private void issueLine(long waybillId, int row, Map<String, Object> l, long warehouse, LocalDate date, List<String> warnings) {
        Picked p = pick(l, warehouse, row);
        stock.warnIfShort(p.available(), p.qty(), p.label(), warnings);
        db.insert("waybill_line", "waybill_id", waybillId, "row_no", row, "product_id", p.productId(), "lot_id", p.lotId(), "gross_weight", p.qty(), "net_weight", p.qty(), "bags", p.bags());
        stock.move(date, warehouse, p.productId(), p.lotId(), "ISSUE", p.qty().negate(), -p.bags(), "waybill", waybillId, null);
        stock.warnIfBelowMin(p.productId(), warehouse, warnings);
    }

    private void transferLine(long waybillId, int row, Map<String, Object> l, long from, Long to, LocalDate date, List<String> warnings) {
        Picked p = pick(l, from, row);
        stock.warnIfShort(p.available(), p.qty(), p.label(), warnings);
        db.insert("waybill_line", "waybill_id", waybillId, "row_no", row, "product_id", p.productId(), "lot_id", p.lotId(), "gross_weight", p.qty(), "net_weight", p.qty(), "bags", p.bags());
        stock.move(date, from, p.productId(), p.lotId(), "TRANSFER_OUT", p.qty().negate(), -p.bags(), "waybill", waybillId, null);
        stock.move(date, to, p.productId(), p.lotId(), "TRANSFER_IN", p.qty(), p.bags(), "waybill", waybillId, null);
        stock.warnIfBelowMin(p.productId(), from, warnings);
    }

    /** A waybill can only be voided while nothing depends on it. The movements stay and get matching reversal rows. */
    @PostMapping("/{id}/void")
    @PreAuthorize(Access.STOCK_WRITE)
    @Transactional
    public void voidWaybill(@PathVariable long id) {
        var w = db.byId("waybill", id);
        access.requireWarehouse(Vals.lng(w.get("warehouseId")));
        if ("VOID".equals(w.get("status"))) throw ApiException.conflict("این حواله قبلاً باطل شده است");
        Long invoices = db.scalar(Long.class, "SELECT count(*) FROM invoice WHERE waybill_id = :w AND status = 'ACTIVE' AND kind IN ('PURCHASE','SALE')", "w", id);
        if (invoices > 0) throw ApiException.conflict("این حواله فاکتور فعال دارد؛ اول فاکتور را باطل کنید");
        if ("IN".equals(w.get("direction"))) {
            Long other = db.scalar(Long.class, """
                    SELECT count(*) FROM stock_movement m JOIN waybill_line wl ON wl.lot_id = m.lot_id
                    WHERE wl.waybill_id = :w AND NOT (m.source_type = 'waybill' AND m.source_id = :w)""", "w", id);
            if (other > 0) throw ApiException.conflict("از این حواله برداشت یا تولید انجام شده و قابل ابطال نیست");
        }
        LocalDate date = Vals.date(w.get("docDate"));
        for (var m : db.list("SELECT * FROM stock_movement WHERE source_type = 'waybill' AND source_id = :w AND type <> 'VOID'", "w", id))
            stock.move(date, m.get("warehouseId"), m.get("productId"), m.get("lotId"), "VOID", Vals.dec(m.get("quantity")).negate(), -Vals.intv(m.get("packs")), "waybill", id, "ابطال حواله");
        db.update("waybill", id, "status", "VOID");
        posting.voidBySource("waybill", id);
    }
}
