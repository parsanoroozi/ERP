package com.erp.inventory;

import com.erp.accounting.Posting;
import com.erp.common.ApiException;
import com.erp.common.Db;
import com.erp.common.Vals;
import com.erp.core.Settings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/** Stock ledger, lots and products. A balance is always the sum of movements, so a lot can sit in several warehouses. */
@Service
@RequiredArgsConstructor
public class StockService {
    private final Db db;
    private final Settings settings;
    private final Posting posting;

    public void move(LocalDate date, Object warehouseId, Object productId, Object lotId, String type, BigDecimal qty, int packs,
                     String sourceType, Object sourceId, String note) {
        posting.requireAfterStart(date);
        db.insert("stock_movement", "doc_date", date, "warehouse_id", warehouseId, "product_id", productId, "lot_id", lotId, "type", type,
                "quantity", qty, "packs", packs, "source_type", sourceType, "source_id", sourceId, "note", note, "created_by", Db.currentUser());
    }

    public BigDecimal lotBalance(Object lotId, Object warehouseId) {
        return db.dec("SELECT COALESCE(SUM(quantity), 0) FROM stock_movement WHERE lot_id = :l AND warehouse_id = :w", "l", lotId, "w", warehouseId);
    }

    public BigDecimal productBalance(Object productId, Object warehouseId) {
        return db.dec("SELECT COALESCE(SUM(quantity), 0) FROM stock_movement WHERE product_id = :p AND warehouse_id = :w", "p", productId, "w", warehouseId);
    }

    /** Stock may go negative by decision of the client; the user only gets a warning. */
    public void warnIfShort(BigDecimal available, BigDecimal wanted, String label, List<String> warnings) {
        if (available.compareTo(wanted) < 0)
            warnings.add("موجودی " + label + " کافی نیست: موجود " + available.stripTrailingZeros().toPlainString() + "، درخواست " + wanted.stripTrailingZeros().toPlainString());
    }

    public void warnIfBelowMin(Object productId, Object warehouseId, List<String> warnings) {
        var p = db.byId("product", productId);
        if (p.get("minStock") != null && productBalance(productId, warehouseId).compareTo(Vals.dec(p.get("minStock"))) < 0)
            warnings.add("موجودی «" + p.get("name") + "» از حداقل تعیین‌شده کمتر شد");
    }

    /** Same commodity + type + variety (+ color and size) always resolves to one product and SKU. */
    public long resolveProduct(Map<String, Object> in) {
        Long direct = Vals.lng(in.get("productId"));
        if (direct != null) return direct;
        Long commodity = Vals.lng(in.get("commodityId")), type = Vals.lng(in.get("productTypeId")), variety = Vals.lng(in.get("varietyId"));
        if (commodity == null || type == null) throw ApiException.bad("کالا و نوع کالا الزامی است");
        return resolveProduct(commodity, type, variety, Vals.str(in.get("color")), Vals.str(in.get("sizeLabel")));
    }

    public long resolveProduct(Long commodity, Long type, Long variety, String color, String size) {
        var found = db.find("""
                SELECT id FROM product WHERE kind = 'NUT' AND commodity_id = :c AND product_type_id = :t AND COALESCE(variety_id, 0) = COALESCE(CAST(:v AS bigint), 0)
                AND COALESCE(color, '') = COALESCE(CAST(:cl AS text), '') AND COALESCE(size_label, '') = COALESCE(CAST(:sz AS text), '')""",
                "c", commodity, "t", type, "v", variety, "cl", color, "sz", size);
        if (found.isPresent()) return Vals.lng(found.get().get("id"));
        String name = db.scalar(String.class, "SELECT name FROM commodity WHERE id = :i", "i", commodity) + " - "
                + db.scalar(String.class, "SELECT name FROM product_type WHERE id = :i", "i", type);
        if (variety != null) name += " - " + db.scalar(String.class, "SELECT name FROM variety WHERE id = :i", "i", variety);
        if (color != null && !color.isBlank()) name += " - " + color;
        if (size != null && !size.isBlank()) name += " - " + size;
        return db.insert("product", "sku", "P-" + String.format("%05d", db.next("sku")), "name", name, "kind", "NUT", "commodity_id", commodity,
                "product_type_id", type, "variety_id", variety, "color", color, "size_label", size);
    }

    public long newRowNo() {
        return Objects.requireNonNull(db.scalar(Long.class, "SELECT nextval('lot_row_seq')"));
    }

    /** Ref codes must stay unique when one raw lot is processed in several runs. */
    public String uniqueRef(String ref) {
        String candidate = ref;
        int n = 2;
        while (db.scalar(Long.class, "SELECT count(*) FROM lot WHERE ref_code = :r", "r", candidate) > 0) candidate = ref + "/" + n++;
        return candidate;
    }

    /** Weighted average unit cost of a supply item, from its priced lots. */
    public BigDecimal supplyAverageCost(Object productId) {
        var r = db.one("SELECT COALESCE(SUM(net_weight * unit_cost), 0) AS v, COALESCE(SUM(net_weight), 0) AS q FROM lot WHERE product_id = :p AND unit_cost > 0", "p", productId);
        BigDecimal q = Vals.dec(r.get("q"));
        return q.signum() == 0 ? BigDecimal.ZERO : Vals.dec(r.get("v")).divide(q, 4, RoundingMode.HALF_UP);
    }

    /**
     * Brings the inventory account in line with the stock ledger after lot costs were recalculated. The difference
     * belongs to goods already sold, so it goes to cost of goods sold. Goods issued on a waybill that has no sale invoice yet
     * still count as inventory, because their cost has not left the account.
     */
    public void trueUpInventory(LocalDate date, String sourceType, Object sourceId) {
        long inventory = settings.account("inventory");
        BigDecimal ledger = db.dec("""
                SELECT COALESCE(SUM(m.quantity * l.unit_cost), 0) FROM stock_movement m JOIN lot l ON l.id = m.lot_id JOIN product p ON p.id = l.product_id WHERE p.kind = 'NUT'""");
        BigDecimal pending = db.dec("""
                SELECT COALESCE(SUM(wl.net_weight * l.unit_cost), 0) FROM waybill_line wl JOIN waybill w ON w.id = wl.waybill_id JOIN lot l ON l.id = wl.lot_id JOIN product p ON p.id = l.product_id
                WHERE w.direction = 'OUT' AND w.status = 'ACTIVE' AND p.kind = 'NUT'
                AND NOT EXISTS (SELECT 1 FROM invoice i WHERE i.waybill_id = w.id AND i.kind = 'SALE' AND i.status = 'ACTIVE')""");
        BigDecimal gl = db.dec("""
                SELECT COALESCE(SUM(vl.debit - vl.credit), 0) FROM voucher_line vl JOIN voucher v ON v.id = vl.voucher_id WHERE vl.account_id = :a AND v.status = 'POSTED'""", "a", inventory);
        BigDecimal diff = Vals.rial(ledger.add(pending).subtract(gl));
        if (diff.signum() == 0) return;
        long cogs = settings.account("cogs");
        List<Posting.Line> lines = diff.signum() > 0
                ? List.of(Posting.Line.dr(inventory, diff), Posting.Line.cr(cogs, diff))
                : List.of(Posting.Line.dr(cogs, diff.negate()), Posting.Line.cr(inventory, diff.negate()));
        posting.auto(date, sourceType, sourceId == null ? null : Vals.lng(sourceId), "اصلاح ارزش موجودی پس از تغییر قیمت", lines);
    }
}
