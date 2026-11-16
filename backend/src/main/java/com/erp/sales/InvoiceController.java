package com.erp.sales;

import com.erp.accounting.Posting;
import com.erp.common.*;
import com.erp.core.Settings;
import com.erp.inventory.CostingService;
import com.erp.inventory.StockService;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * Invoices. A purchase invoice is written against an incoming waybill, a sale invoice against an outgoing one.
 * Purchase prices are settled at the end of the fiscal year, so a purchase invoice can carry a provisional price until finalized.
 */
@RestController
@RequestMapping("/api/invoices")
@RequiredArgsConstructor
@PreAuthorize(Access.FINANCE)
public class InvoiceController {
    public static final String PAID_SQL = "COALESCE((SELECT SUM(p.amount) FROM payment p WHERE p.invoice_id = i.id AND p.status = 'ACTIVE'), 0)";
    public static final String RETURNED_SQL = "COALESCE((SELECT SUM(r.total_rial) FROM invoice r WHERE r.corrects_id = i.id AND r.kind = 'SALE_RETURN' AND r.status = 'ACTIVE'), 0)";

    private final Db db;
    private final Posting posting;
    private final Settings settings;
    private final StockService stock;
    private final CostingService costing;

    private static final String LIST = """
            SELECT i.*, pa.full_name AS party_name, pa.serial AS party_serial, pa.phone AS party_phone, w.number AS waybill_number, v.number AS voucher_number, wh.name AS warehouse_name,
            """ + PAID_SQL + " AS paid, " + RETURNED_SQL + " AS returned, i.total_rial - " + PAID_SQL + " - " + RETURNED_SQL + """
             AS remaining,
            (SELECT string_agg(DISTINCT l.ref_code, '، ') FROM invoice_line il JOIN lot l ON l.id = il.lot_id WHERE il.invoice_id = i.id) AS lot_refs,
            (SELECT string_agg(DISTINCT pr.name, '، ') FROM invoice_line il JOIN product pr ON pr.id = il.product_id WHERE il.invoice_id = i.id) AS product_names,
            (SELECT SUM(il.quantity) FROM invoice_line il WHERE il.invoice_id = i.id) AS total_quantity
            FROM invoice i JOIN party pa ON pa.id = i.party_id LEFT JOIN waybill w ON w.id = i.waybill_id LEFT JOIN voucher v ON v.id = i.voucher_id LEFT JOIN warehouse wh ON wh.id = i.warehouse_id
            """;

    /** Voided and replaced invoices stay hidden unless asked for, as the client requested. */
    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) String kind, @RequestParam(required = false) Long partyId,
                                          @RequestParam(defaultValue = "false") boolean includeVoid, @RequestParam(defaultValue = "false") boolean openOnly) {
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (kind != null) { where.append(" AND i.kind = :k"); p.put("k", kind); }
        if (partyId != null) { where.append(" AND i.party_id = :pid"); p.put("pid", partyId); }
        if (!includeVoid) where.append(" AND i.status = 'ACTIVE'");
        if (openOnly) where.append(" AND i.total_rial - ").append(PAID_SQL).append(" - ").append(RETURNED_SQL).append(" > 0");
        return db.listMap(LIST + where + " ORDER BY i.id DESC", p);
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable long id) {
        var i = db.one(LIST + " WHERE i.id = :id", "id", id);
        i.put("lines", db.list("""
                SELECT il.*, pr.name AS product_name, pr.unit, l.ref_code, l.unit_cost FROM invoice_line il JOIN product pr ON pr.id = il.product_id LEFT JOIN lot l ON l.id = il.lot_id
                WHERE il.invoice_id = :id ORDER BY il.id""", "id", id));
        i.put("payments", db.list("""
                SELECT p.*, c.check_number FROM payment p LEFT JOIN bank_check c ON c.id = p.check_id WHERE p.invoice_id = :id ORDER BY p.id""", "id", id));
        return i;
    }

    private String nextNumber(String kind, boolean official) {
        return String.valueOf(1000 + db.next("invoice_" + kind + (official ? "_official" : "_unofficial")));
    }

    private Map<Long, BigDecimal> prices(List<Map<String, Object>> lines) {
        Map<Long, BigDecimal> m = new HashMap<>();
        for (var l : lines) m.put(Vals.lng(l.get("lineId")), Vals.dec(l.get("unitPrice")));
        return m;
    }

    private void checkPartyActive(Object partyId) {
        var party = db.byId("party", partyId);
        if (!Vals.bool(party.get("active"))) throw ApiException.bad("این طرف حساب غیرفعال است");
    }

    @PostMapping("/purchase")
    @Transactional
    public Result purchase(@RequestBody Map<String, Object> in) {
        return createPurchase(in, null);
    }

    private Result createPurchase(Map<String, Object> in, Long correctsId) {
        Long waybillId = Vals.lng(in.get("waybillId"));
        if (waybillId == null) throw ApiException.bad("حواله ورود الزامی است");
        var w = db.byId("waybill", waybillId);
        if (!"IN".equals(w.get("direction")) || !"ACTIVE".equals(w.get("status"))) throw ApiException.bad("حواله ورود معتبر نیست");
        if (db.scalar(Long.class, "SELECT count(*) FROM invoice WHERE waybill_id = :w AND kind = 'PURCHASE' AND status = 'ACTIVE'", "w", waybillId) > 0)
            throw ApiException.conflict("این حواله قبلاً فاکتور خرید دارد");
        checkPartyActive(w.get("partyId"));
        LocalDate date = Vals.reqDate(in, "docDate");
        boolean official = Vals.bool(in.get("official"));
        boolean priceFinal = Vals.bool(in.getOrDefault("priceFinal", false));
        BigDecimal discount = Vals.nonNeg(in.get("discount"), "تخفیف");
        var wlines = db.list("SELECT wl.*, pr.kind FROM waybill_line wl JOIN product pr ON pr.id = wl.product_id WHERE wl.waybill_id = :w ORDER BY wl.row_no", "w", waybillId);
        Map<Long, BigDecimal> priceOf = prices(Vals.rows(in, "lines"));

        BigDecimal subtotal = BigDecimal.ZERO, totalWeight = BigDecimal.ZERO;
        for (var l : wlines) {
            BigDecimal price = priceOf.getOrDefault(Vals.lng(l.get("id")), BigDecimal.ZERO);
            if (price.signum() < 0) throw ApiException.bad("قیمت منفی مجاز نیست");
            subtotal = subtotal.add(Vals.rial(Vals.dec(l.get("netWeight")).multiply(price)));
            totalWeight = totalWeight.add(Vals.dec(l.get("netWeight")));
        }
        if (discount.compareTo(subtotal) > 0) throw ApiException.bad("تخفیف از جمع فاکتور بیشتر است");
        BigDecimal total = subtotal.subtract(discount);
        BigDecimal transport = "US".equals(w.get("transportPayer")) ? Vals.dec(w.get("transportCost")) : BigDecimal.ZERO;
        BigDecimal transportPerKg = totalWeight.signum() == 0 ? BigDecimal.ZERO : transport.divide(totalWeight, 4, RoundingMode.HALF_UP);
        BigDecimal keepRatio = subtotal.signum() == 0 ? BigDecimal.ONE : total.divide(subtotal, 8, RoundingMode.HALF_UP);

        long id = db.insert("invoice", Db.params("kind", "PURCHASE", "official", official, "number", nextNumber("PURCHASE", official), "doc_date", date, "party_id", w.get("partyId"),
                "waybill_id", waybillId, "warehouse_id", w.get("warehouseId"), "subtotal", subtotal, "discount", discount, "shipping_cost", transport, "total", total, "total_rial", total,
                "price_final", priceFinal, "payment_method", in.get("paymentMethod"), "description", in.get("description"), "corrects_id", correctsId, "created_by", Db.currentUser()));
        BigDecimal nutValue = BigDecimal.ZERO, supplyValue = BigDecimal.ZERO;
        List<String> warnings = new ArrayList<>();
        for (var l : wlines) {
            BigDecimal qty = Vals.dec(l.get("netWeight"));
            BigDecimal price = priceOf.getOrDefault(Vals.lng(l.get("id")), BigDecimal.ZERO);
            BigDecimal amount = Vals.rial(qty.multiply(price));
            db.insert("invoice_line", "invoice_id", id, "product_id", l.get("productId"), "lot_id", l.get("lotId"), "quantity", qty, "unit_price", price, "amount", amount);
            BigDecimal cost = price.multiply(keepRatio).add(transportPerKg).setScale(4, RoundingMode.HALF_UP);
            db.exec("UPDATE lot SET unit_price = :p, transport_unit = :t, unit_cost = :c, price_status = :s WHERE id = :l",
                    "p", price, "t", transportPerKg, "c", cost, "s", priceFinal ? "FINAL" : "PROVISIONAL", "l", l.get("lotId"));
            BigDecimal value = amount.multiply(keepRatio).add(qty.multiply(transportPerKg));
            if ("NUT".equals(l.get("kind"))) nutValue = nutValue.add(value); else supplyValue = supplyValue.add(value);
        }
        if (subtotal.signum() == 0) warnings.add("فاکتور بدون قیمت ثبت شد؛ قیمت را در پایان سال مالی قطعی کنید");
        BigDecimal transportRial = Vals.rial(transport);
        BigDecimal supplyRial = Vals.rial(supplyValue);
        BigDecimal nutRial = total.add(transportRial).subtract(supplyRial);
        Long voucher = posting.auto(date, "invoice", id, "فاکتور خرید حواله " + w.get("number"), List.of(
                Posting.Line.dr(settings.account("inventory"), nutRial),
                Posting.Line.dr(settings.account("supplies"), supplyRial),
                Posting.Line.cr(settings.account("party"), Vals.lng(w.get("partyId")), total),
                Posting.Line.cr(settings.account("transport_payable"), transportRial)));
        if (voucher != null) db.update("invoice", id, "voucher_id", voucher);
        for (var l : wlines) costing.recalcDownstream(Vals.lng(l.get("lotId")), date);
        stock.trueUpInventory(date, "invoice", id);
        return Result.of(id, warnings);
    }

    /**
     * Settling the year-end price. The difference goes to the supplier's account, every run and mix that used the lot is recalculated,
     * and the inventory account follows.
     */
    @PostMapping("/{id}/finalize-price")
    @Transactional
    public Result finalizePrice(@PathVariable long id, @RequestBody Map<String, Object> in) {
        var inv = db.byId("invoice", id);
        if (!"PURCHASE".equals(inv.get("kind")) || !"ACTIVE".equals(inv.get("status"))) throw ApiException.bad("فقط فاکتور خرید فعال قابل قطعی شدن است");
        if (Vals.bool(inv.get("priceFinal"))) throw ApiException.conflict("قیمت این فاکتور قبلاً قطعی شده است");
        LocalDate date = Vals.reqDate(in, "docDate");
        Map<Long, BigDecimal> priceOf = prices(Vals.rows(in, "lines"));
        var lines = db.list("SELECT il.*, l.transport_unit, pr.kind FROM invoice_line il JOIN lot l ON l.id = il.lot_id JOIN product pr ON pr.id = il.product_id WHERE il.invoice_id = :i", "i", id);
        BigDecimal subtotal = BigDecimal.ZERO;
        Map<Long, BigDecimal> amounts = new HashMap<>();
        for (var l : lines) {
            BigDecimal price = priceOf.getOrDefault(Vals.lng(l.get("id")), Vals.dec(l.get("unitPrice")));
            BigDecimal amount = Vals.rial(Vals.dec(l.get("quantity")).multiply(price));
            amounts.put(Vals.lng(l.get("id")), amount);
            subtotal = subtotal.add(amount);
        }
        BigDecimal discount = Vals.dec(inv.get("discount"));
        BigDecimal total = subtotal.subtract(discount);
        if (total.signum() < 0) throw ApiException.bad("تخفیف از جمع فاکتور بیشتر است");
        BigDecimal keepRatio = subtotal.signum() == 0 ? BigDecimal.ONE : total.divide(subtotal, 8, RoundingMode.HALF_UP);
        BigDecimal diff = total.subtract(Vals.dec(inv.get("total")));
        BigDecimal supplyDiff = BigDecimal.ZERO;
        for (var l : lines) {
            BigDecimal price = priceOf.getOrDefault(Vals.lng(l.get("id")), Vals.dec(l.get("unitPrice")));
            BigDecimal amount = amounts.get(Vals.lng(l.get("id")));
            if ("SUPPLY".equals(l.get("kind"))) supplyDiff = supplyDiff.add(amount.subtract(Vals.dec(l.get("amount"))));
            db.exec("UPDATE invoice_line SET unit_price = :p, amount = :a WHERE id = :i", "p", price, "a", amount, "i", l.get("id"));
            BigDecimal cost = price.multiply(keepRatio).add(Vals.dec(l.get("transportUnit"))).setScale(4, RoundingMode.HALF_UP);
            db.exec("UPDATE lot SET unit_price = :p, unit_cost = :c, price_status = 'FINAL' WHERE id = :l", "p", price, "c", cost, "l", l.get("lotId"));
        }
        db.update("invoice", id, "subtotal", subtotal, "total", total, "total_rial", total, "price_final", true);
        long partyAcc = settings.account("party"), invAcc = settings.account("inventory"), supAcc = settings.account("supplies");
        Long partyId = Vals.lng(inv.get("partyId"));
        BigDecimal nutDiff = diff.subtract(supplyDiff);
        List<Posting.Line> vl = new ArrayList<>();
        if (nutDiff.signum() > 0) vl.add(Posting.Line.dr(invAcc, nutDiff));
        if (nutDiff.signum() < 0) vl.add(Posting.Line.cr(invAcc, nutDiff.negate()));
        if (supplyDiff.signum() > 0) vl.add(Posting.Line.dr(supAcc, supplyDiff));
        if (supplyDiff.signum() < 0) vl.add(Posting.Line.cr(supAcc, supplyDiff.negate()));
        if (diff.signum() > 0) vl.add(Posting.Line.cr(partyAcc, partyId, diff));
        if (diff.signum() < 0) vl.add(Posting.Line.dr(partyAcc, partyId, diff.negate()));
        posting.auto(date, "invoice", id, "قطعی شدن قیمت فاکتور خرید " + inv.get("number"), vl);
        for (var l : lines) costing.recalcDownstream(Vals.lng(l.get("lotId")), date);
        stock.trueUpInventory(date, "invoice", id);
        return Result.ok(id);
    }

    @PostMapping("/sale")
    @Transactional
    public Result sale(@RequestBody Map<String, Object> in) {
        return createSale(in, null);
    }

    private Result createSale(Map<String, Object> in, Long correctsId) {
        Long waybillId = Vals.lng(in.get("waybillId"));
        if (waybillId == null) throw ApiException.bad("حواله خروج الزامی است");
        var w = db.byId("waybill", waybillId);
        if (!"OUT".equals(w.get("direction")) || !"ACTIVE".equals(w.get("status"))) throw ApiException.bad("حواله خروج معتبر نیست");
        if (db.scalar(Long.class, "SELECT count(*) FROM invoice WHERE waybill_id = :w AND kind = 'SALE' AND status = 'ACTIVE'", "w", waybillId) > 0)
            throw ApiException.conflict("این حواله قبلاً فاکتور فروش دارد");
        Long party = Vals.lng(in.get("partyId")) != null ? Vals.lng(in.get("partyId")) : Vals.lng(w.get("partyId"));
        if (party == null) throw ApiException.bad("مشتری الزامی است");
        checkPartyActive(party);
        LocalDate date = Vals.reqDate(in, "docDate");
        boolean official = Vals.bool(in.get("official"));
        String currency = String.valueOf(in.getOrDefault("currency", "IRR"));
        BigDecimal rate = "IRR".equals(currency) ? BigDecimal.ONE : Vals.dec(in.get("exchangeRate"));
        if (!Vals.pos(rate)) throw ApiException.bad("نرخ ارز را وارد کنید");
        BigDecimal discount = Vals.nonNeg(in.get("discount"), "تخفیف");
        BigDecimal shipping = Vals.nonNeg(in.get("shippingCost"), "هزینه حمل");
        String payer = String.valueOf(in.getOrDefault("shippingPayer", "US"));
        Map<Long, BigDecimal> priceOf = prices(Vals.rows(in, "lines"));
        var wlines = db.list("""
                SELECT wl.*, l.unit_cost, pr.kind FROM waybill_line wl LEFT JOIN lot l ON l.id = wl.lot_id JOIN product pr ON pr.id = wl.product_id WHERE wl.waybill_id = :w ORDER BY wl.row_no""", "w", waybillId);
        BigDecimal subtotal = BigDecimal.ZERO;
        for (var l : wlines) {
            BigDecimal price = priceOf.get(Vals.lng(l.get("id")));
            if (price == null || !Vals.pos(price)) throw ApiException.bad("قیمت فروش همه‌ی ردیف‌ها الزامی است");
            subtotal = subtotal.add(Vals.dec(l.get("netWeight")).multiply(price));
        }
        subtotal = subtotal.setScale(2, RoundingMode.HALF_UP);
        if (discount.compareTo(subtotal) > 0) throw ApiException.bad("تخفیف از جمع فاکتور بیشتر است");
        BigDecimal chargedShipping = "PARTY".equals(payer) ? shipping : BigDecimal.ZERO;
        BigDecimal total = subtotal.subtract(discount).add(chargedShipping);
        BigDecimal totalRial = Vals.rial(total.multiply(rate));
        BigDecimal shippingRial = Vals.rial(chargedShipping.multiply(rate));
        BigDecimal salesRial = totalRial.subtract(shippingRial);

        List<String> warnings = new ArrayList<>();
        long partyAcc = settings.account("party");
        var partyRow = db.byId("party", party);
        if (partyRow.get("creditLimit") != null) {
            BigDecimal after = posting.partyBalance(party, partyAcc).add(totalRial);
            if (after.compareTo(Vals.dec(partyRow.get("creditLimit"))) > 0)
                warnings.add("بدهی این مشتری با این فاکتور از سقف اعتبار می‌گذرد: " + String.format("%,d", after.longValue()) + " ریال");
        }
        long id = db.insert("invoice", Db.params("kind", "SALE", "official", official, "number", nextNumber("SALE", official), "doc_date", date, "party_id", party,
                "waybill_id", waybillId, "warehouse_id", w.get("warehouseId"), "currency", currency, "exchange_rate", rate, "subtotal", subtotal, "discount", discount,
                "shipping_cost", shipping, "shipping_payer", payer, "total", total, "total_rial", totalRial, "payment_method", in.get("paymentMethod"),
                "description", in.get("description"), "corrects_id", correctsId, "created_by", Db.currentUser()));
        BigDecimal cogs = BigDecimal.ZERO, cogsSupply = BigDecimal.ZERO;
        for (var l : wlines) {
            BigDecimal qty = Vals.dec(l.get("netWeight"));
            BigDecimal price = priceOf.get(Vals.lng(l.get("id")));
            db.insert("invoice_line", "invoice_id", id, "product_id", l.get("productId"), "lot_id", l.get("lotId"), "quantity", qty, "unit_price", price,
                    "amount", qty.multiply(price).setScale(2, RoundingMode.HALF_UP));
            if ("NUT".equals(l.get("kind"))) cogs = cogs.add(qty.multiply(Vals.dec(l.get("unitCost"))));
            else cogsSupply = cogsSupply.add(qty.multiply(stock.supplyAverageCost(l.get("productId"))));
        }
        BigDecimal cogsRial = Vals.rial(cogs), cogsSupplyRial = Vals.rial(cogsSupply);
        BigDecimal ourShipping = "US".equals(payer) ? Vals.rial(shipping.multiply(rate)) : BigDecimal.ZERO;
        Long voucher = posting.auto(date, "invoice", id, "فاکتور فروش " + (official ? "رسمی " : "غیررسمی ") + "حواله " + w.get("number"), List.of(
                Posting.Line.dr(partyAcc, party, totalRial),
                Posting.Line.cr(settings.account("sales"), salesRial),
                Posting.Line.cr(settings.account("shipping_expense"), shippingRial),
                Posting.Line.dr(settings.account("cogs"), cogsRial.add(cogsSupplyRial)),
                Posting.Line.cr(settings.account("inventory"), cogsRial),
                Posting.Line.cr(settings.account("supplies"), cogsSupplyRial),
                Posting.Line.dr(settings.account("shipping_expense"), ourShipping),
                Posting.Line.cr(settings.account("transport_payable"), ourShipping)));
        if (voucher != null) db.update("invoice", id, "voucher_id", voucher);
        return Result.of(id, warnings);
    }

    /** A proforma has no effect on stock or accounts. */
    @PostMapping("/proforma")
    @Transactional
    public Result proforma(@RequestBody Map<String, Object> in) {
        Long party = Vals.lng(in.get("partyId"));
        if (party == null) throw ApiException.bad("مشتری الزامی است");
        LocalDate date = Vals.reqDate(in, "docDate");
        List<Map<String, Object>> lines = Vals.rows(in, "lines");
        if (lines.isEmpty()) throw ApiException.bad("حداقل یک ردیف لازم است");
        String currency = String.valueOf(in.getOrDefault("currency", "IRR"));
        BigDecimal rate = "IRR".equals(currency) ? BigDecimal.ONE : Vals.dec(in.get("exchangeRate"));
        BigDecimal discount = Vals.nonNeg(in.get("discount"), "تخفیف");
        BigDecimal subtotal = BigDecimal.ZERO;
        for (var l : lines) subtotal = subtotal.add(Vals.dec(l.get("quantity")).multiply(Vals.dec(l.get("unitPrice"))));
        BigDecimal total = subtotal.subtract(discount);
        long id = db.insert("invoice", Db.params("kind", "PROFORMA", "official", false, "number", nextNumber("PROFORMA", false), "doc_date", date, "party_id", party,
                "currency", currency, "exchange_rate", rate, "subtotal", subtotal, "discount", discount, "total", total, "total_rial", Vals.rial(total.multiply(rate)),
                "description", in.get("description"), "created_by", Db.currentUser()));
        for (var l : lines) {
            long product = stock.resolveProduct(l);
            db.insert("invoice_line", "invoice_id", id, "product_id", product, "quantity", Vals.dec(l.get("quantity")), "unit_price", Vals.dec(l.get("unitPrice")),
                    "amount", Vals.dec(l.get("quantity")).multiply(Vals.dec(l.get("unitPrice"))).setScale(2, RoundingMode.HALF_UP));
        }
        return Result.ok(id);
    }

    /** Goods returned by a customer go back onto their lot at the original cost. */
    @PostMapping("/sale-return")
    @Transactional
    public Result saleReturn(@RequestBody Map<String, Object> in) {
        Long saleId = Vals.lng(in.get("saleInvoiceId"));
        Long warehouse = Vals.lng(in.get("warehouseId"));
        if (saleId == null || warehouse == null) throw ApiException.bad("فاکتور فروش و انبار الزامی است");
        var sale = db.byId("invoice", saleId);
        if (!"SALE".equals(sale.get("kind")) || !"ACTIVE".equals(sale.get("status"))) throw ApiException.bad("فاکتور فروش فعال انتخاب کنید");
        LocalDate date = Vals.reqDate(in, "docDate");
        BigDecimal rate = Vals.dec(sale.get("exchangeRate"));
        long id = db.insert("invoice", Db.params("kind", "SALE_RETURN", "official", sale.get("official"), "number", nextNumber("SALE_RETURN", Vals.bool(sale.get("official"))), "doc_date", date,
                "party_id", sale.get("partyId"), "warehouse_id", warehouse, "currency", sale.get("currency"), "exchange_rate", rate, "corrects_id", saleId,
                "description", in.get("description"), "created_by", Db.currentUser()));
        BigDecimal subtotal = BigDecimal.ZERO, cost = BigDecimal.ZERO;
        List<Map<String, Object>> lines = Vals.rows(in, "lines");
        if (lines.isEmpty()) throw ApiException.bad("حداقل یک ردیف لازم است");
        for (var r : lines) {
            var sl = db.one("SELECT il.*, l.unit_cost FROM invoice_line il JOIN lot l ON l.id = il.lot_id WHERE il.id = :i AND il.invoice_id = :s", "i", Vals.lng(r.get("lineId")), "s", saleId);
            BigDecimal qty = Vals.dec(r.get("quantity"));
            if (!Vals.pos(qty)) continue;
            BigDecimal returnedBefore = db.dec("""
                    SELECT COALESCE(SUM(il.quantity), 0) FROM invoice_line il JOIN invoice i ON i.id = il.invoice_id
                    WHERE i.kind = 'SALE_RETURN' AND i.status = 'ACTIVE' AND i.corrects_id = :s AND il.lot_id = :l""", "s", saleId, "l", sl.get("lotId"));
            if (returnedBefore.add(qty).compareTo(Vals.dec(sl.get("quantity"))) > 0) throw ApiException.bad("مقدار مرجوعی از مقدار فروخته‌شده بیشتر است");
            BigDecimal amount = qty.multiply(Vals.dec(sl.get("unitPrice"))).setScale(2, RoundingMode.HALF_UP);
            db.insert("invoice_line", "invoice_id", id, "product_id", sl.get("productId"), "lot_id", sl.get("lotId"), "quantity", qty, "unit_price", sl.get("unitPrice"), "amount", amount);
            stock.move(date, warehouse, sl.get("productId"), sl.get("lotId"), "CUSTOMER_RETURN", qty, Vals.intv(r.get("bags")), "invoice", id, "مرجوعی از مشتری");
            subtotal = subtotal.add(amount);
            cost = cost.add(qty.multiply(Vals.dec(sl.get("unitCost"))));
        }
        if (subtotal.signum() == 0) throw ApiException.bad("مقدار مرجوعی را وارد کنید");
        BigDecimal rial = Vals.rial(subtotal.multiply(rate));
        BigDecimal costRial = Vals.rial(cost);
        db.update("invoice", id, "subtotal", subtotal, "total", subtotal, "total_rial", rial);
        Long voucher = posting.auto(date, "invoice", id, "مرجوعی فروش فاکتور " + sale.get("number"), List.of(
                Posting.Line.dr(settings.account("sales_return"), rial),
                Posting.Line.cr(settings.account("party"), Vals.lng(sale.get("partyId")), rial),
                Posting.Line.dr(settings.account("inventory"), costRial),
                Posting.Line.cr(settings.account("cogs"), costRial)));
        if (voucher != null) db.update("invoice", id, "voucher_id", voucher);
        return Result.ok(id);
    }

    @PostMapping("/{id}/void")
    @Transactional
    public Result voidInvoice(@PathVariable long id) {
        var inv = db.byId("invoice", id);
        doVoid(inv, id);
        return Result.ok(id);
    }

    private void doVoid(Map<String, Object> inv, long id) {
        if ("VOID".equals(inv.get("status"))) throw ApiException.conflict("این فاکتور قبلاً باطل شده است");
        if (db.dec("SELECT COALESCE(SUM(amount), 0) FROM payment WHERE invoice_id = :i AND status = 'ACTIVE'", "i", id).signum() != 0)
            throw ApiException.conflict("این فاکتور پرداخت فعال دارد؛ اول پرداخت‌ها را باطل کنید");
        if (db.scalar(Long.class, "SELECT count(*) FROM invoice WHERE corrects_id = :i AND kind = 'SALE_RETURN' AND status = 'ACTIVE'", "i", id) > 0)
            throw ApiException.conflict("این فاکتور مرجوعی فعال دارد");
        db.update("invoice", id, "status", "VOID");
        posting.voidBySource("invoice", id);
        LocalDate date = Vals.date(inv.get("docDate"));
        if ("PURCHASE".equals(inv.get("kind"))) {
            for (var l : db.list("SELECT lot_id FROM invoice_line WHERE invoice_id = :i", "i", id)) {
                db.exec("UPDATE lot SET unit_price = 0, transport_unit = 0, unit_cost = 0, price_status = 'NONE' WHERE id = :l", "l", l.get("lotId"));
                costing.recalcDownstream(Vals.lng(l.get("lotId")), date);
            }
        }
        if ("SALE_RETURN".equals(inv.get("kind"))) {
            for (var m : db.list("SELECT * FROM stock_movement WHERE source_type = 'invoice' AND source_id = :i AND type = 'CUSTOMER_RETURN'", "i", id))
                stock.move(date, m.get("warehouseId"), m.get("productId"), m.get("lotId"), "VOID", Vals.dec(m.get("quantity")).negate(), -Vals.intv(m.get("packs")), "invoice", id, "ابطال مرجوعی");
        }
        if ("PURCHASE".equals(inv.get("kind"))) stock.trueUpInventory(date, "invoice", id);
    }

    /** Correcting means voiding the original and issuing a new one; the original stays findable with the filter. */
    @PostMapping("/{id}/correct")
    @Transactional
    public Result correct(@PathVariable long id, @RequestBody Map<String, Object> in) {
        var inv = db.byId("invoice", id);
        if (!Set.of("PURCHASE", "SALE").contains(inv.get("kind"))) throw ApiException.bad("فقط فاکتور خرید و فروش قابل اصلاح است");
        doVoid(inv, id);
        Map<String, Object> body = new HashMap<>(in);
        body.putIfAbsent("waybillId", inv.get("waybillId"));
        body.putIfAbsent("official", inv.get("official"));
        Result r = "PURCHASE".equals(inv.get("kind")) ? createPurchase(body, id) : createSale(body, id);
        db.update("invoice", id, "corrected_by_id", r.id());
        return r;
    }
}
