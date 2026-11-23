package com.erp.inventory;

import com.erp.accounting.Posting;
import com.erp.common.ApiException;
import com.erp.common.Db;
import com.erp.common.Vals;
import com.erp.core.Settings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Cost prices. The client has no formula: the cost of each production output and of each mix is typed by hand.
 * A super admin's figure applies at once; an accountant's waits for a super admin (the CEO) to approve it.
 * The inventory account moves by what came out minus what went in; the rest (supplies, side costs and any gap) is
 * settled against the supplies, overhead and production-variance accounts.
 */
@Service
@RequiredArgsConstructor
public class CostingService {
    private final Db db;
    private final Settings settings;
    private final Posting posting;
    private final StockService stock;

    /**
     * Writes the approved costs onto the output lots and brings the run's voucher to match, posting only the change.
     * Returns true when a cost-bearing output still has no cost.
     */
    public boolean settleRun(long runId, LocalDate date) {
        var run = db.byId("production_run", runId);
        BigDecimal inputValue = Vals.rial(db.dec("""
                SELECT COALESCE(SUM(i.quantity * l.unit_cost), 0) FROM production_input i JOIN lot l ON l.id = i.lot_id WHERE i.run_id = :r""", "r", runId));
        var outputs = db.list("""
                SELECT o.id, o.lot_id, o.quantity, o.unit_cost, COALESCE(pt.bears_cost, TRUE) AS bears_cost
                FROM production_output o JOIN product p ON p.id = o.product_id LEFT JOIN product_type pt ON pt.id = p.product_type_id WHERE o.run_id = :r""", "r", runId);
        BigDecimal outputValue = BigDecimal.ZERO;
        boolean missing = false;
        for (var o : outputs) {
            BigDecimal unit = o.get("unitCost") == null ? null : Vals.dec(o.get("unitCost"));
            String status = "FINAL";
            if (!Vals.bool(o.get("bearsCost"))) unit = BigDecimal.ZERO;
            else if (unit == null) { missing = true; status = "NONE"; }
            BigDecimal value = unit == null ? BigDecimal.ZERO : Vals.rial(Vals.dec(o.get("quantity")).multiply(unit));
            db.exec("UPDATE production_output SET unit_cost = :u, total_cost = :t WHERE id = :i", "u", unit, "t", value, "i", o.get("id"));
            if (o.get("lotId") != null)
                db.exec("UPDATE lot SET unit_cost = :u, price_status = :s WHERE id = :l", "u", unit == null ? BigDecimal.ZERO : unit, "s", status, "l", o.get("lotId"));
            outputValue = outputValue.add(value);
        }
        db.exec("UPDATE production_run SET input_cost = :c WHERE id = :r", "c", inputValue, "r", runId);

        BigDecimal supplies = Vals.dec(run.get("supplyCost")), side = Vals.dec(run.get("sideCosts"));
        BigDecimal inventoryChange = outputValue.subtract(inputValue);
        Map<Long, BigDecimal> wanted = new LinkedHashMap<>();
        wanted.put(settings.account("inventory"), inventoryChange);
        wanted.put(settings.account("supplies"), supplies.negate());
        wanted.put(settings.account("absorbed_overhead"), side.negate());
        wanted.merge(settings.account("production_variance"), inventoryChange.subtract(supplies).subtract(side).negate(), BigDecimal::add);
        posting.settle(date, "production", runId, "تولید " + run.get("number"), wanted);
        return missing;
    }

    /** Same idea for a mix: what the mixed lots were worth goes out, the hand-entered value comes in, and the gap is variance. */
    public void settleMix(long mixLotId, LocalDate date) {
        var lot = db.byId("lot", mixLotId);
        BigDecimal inputValue = Vals.rial(db.dec("""
                SELECT COALESCE(SUM(-m.quantity * l.unit_cost), 0) FROM stock_movement m JOIN lot l ON l.id = m.lot_id
                WHERE m.source_type = 'mix' AND m.source_id = :id AND m.type = 'MIX_OUT'""", "id", mixLotId));
        BigDecimal outputValue = "NONE".equals(lot.get("priceStatus")) ? BigDecimal.ZERO
                : Vals.rial(Vals.dec(lot.get("netWeight")).multiply(Vals.dec(lot.get("unitCost"))));
        BigDecimal change = outputValue.subtract(inputValue);
        Map<Long, BigDecimal> wanted = new LinkedHashMap<>();
        wanted.put(settings.account("inventory"), change);
        wanted.merge(settings.account("production_variance"), change.negate(), BigDecimal::add);
        posting.settle(date, "mix", mixLotId, "میکس " + lot.get("refCode"), wanted);
    }

    /**
     * A lot's cost changed. Runs and mixes that consumed it keep their hand-entered costs; only their variance
     * changes, posted on the given date.
     */
    public void recalcDownstream(long lotId, LocalDate date) {
        for (var r : db.list("""
                SELECT DISTINCT r.id FROM production_input i JOIN production_run r ON r.id = i.run_id WHERE i.lot_id = :l AND r.status = 'COMPLETED'""", "l", lotId))
            settleRun(Vals.lng(r.get("id")), date);
        for (var m : db.list("SELECT DISTINCT source_id FROM stock_movement WHERE lot_id = :l AND type = 'MIX_OUT'", "l", lotId))
            settleMix(Vals.lng(m.get("sourceId")), date);
    }

    // ===== Entering and approving =====

    /** Applies costs at once (super admin, or approving an accountant's proposal). Goods already sold settle against cost of goods sold. */
    public boolean applyRunCosts(long runId, Map<Long, BigDecimal> costs, LocalDate date) {
        requireCompleted(runId);
        for (var e : costs.entrySet())
            db.exec("UPDATE production_output SET unit_cost = :u, pending_unit_cost = NULL WHERE id = :i AND run_id = :r", "u", e.getValue(), "i", e.getKey(), "r", runId);
        db.exec("UPDATE production_output SET pending_unit_cost = NULL WHERE run_id = :r", "r", runId);
        db.exec("""
                UPDATE production_run SET cost_pending = FALSE, cost_approved_by = :u, cost_approved_at = :t WHERE id = :r""", "u", Db.currentUser(), "t", LocalDateTime.now(), "r", runId);
        boolean missing = settleRun(runId, date);
        for (var o : db.list("SELECT lot_id FROM production_output WHERE run_id = :r AND lot_id IS NOT NULL", "r", runId))
            recalcDownstream(Vals.lng(o.get("lotId")), date);
        stock.trueUpInventory(date, "production_cost", runId);
        db.audit("UPDATE", "production_run", runId, Db.params("costs", costs, "approved", true));
        return missing;
    }

    /** An accountant's figures wait for approval; nothing is posted and the lots keep their current cost. */
    public void proposeRunCosts(long runId, Map<Long, BigDecimal> costs) {
        requireCompleted(runId);
        db.exec("UPDATE production_output SET pending_unit_cost = unit_cost WHERE run_id = :r", "r", runId);
        for (var e : costs.entrySet())
            db.exec("UPDATE production_output SET pending_unit_cost = :u WHERE id = :i AND run_id = :r", "u", e.getValue(), "i", e.getKey(), "r", runId);
        db.exec("""
                UPDATE production_run SET cost_pending = TRUE, cost_proposed_by = :u, cost_proposed_at = :t WHERE id = :r""", "u", Db.currentUser(), "t", LocalDateTime.now(), "r", runId);
        db.audit("UPDATE", "production_run", runId, Db.params("proposedCosts", costs));
    }

    public boolean approveRun(long runId, LocalDate date) {
        if (!Vals.bool(db.byId("production_run", runId).get("costPending"))) throw ApiException.conflict("قیمتی برای تأیید در این نوبت تولید نیست");
        Map<Long, BigDecimal> costs = new LinkedHashMap<>();
        for (var o : db.list("SELECT id, pending_unit_cost FROM production_output WHERE run_id = :r", "r", runId))
            costs.put(Vals.lng(o.get("id")), o.get("pendingUnitCost") == null ? null : Vals.dec(o.get("pendingUnitCost")));
        return applyRunCosts(runId, costs, date);
    }

    public void rejectRun(long runId) {
        if (!Vals.bool(db.byId("production_run", runId).get("costPending"))) throw ApiException.conflict("قیمتی برای رد در این نوبت تولید نیست");
        db.exec("UPDATE production_output SET pending_unit_cost = NULL WHERE run_id = :r", "r", runId);
        db.exec("UPDATE production_run SET cost_pending = FALSE WHERE id = :r", "r", runId);
        db.audit("UPDATE", "production_run", runId, Db.params("proposedCosts", "rejected"));
    }

    public void applyMixCost(long lotId, BigDecimal cost, LocalDate date) {
        requireMix(lotId);
        db.exec("""
                UPDATE lot SET unit_cost = :u, price_status = :s, pending_unit_cost = NULL, cost_pending = FALSE, cost_approved_by = :by, cost_approved_at = :t WHERE id = :l""",
                "u", cost == null ? BigDecimal.ZERO : cost, "s", cost == null ? "NONE" : "FINAL", "by", Db.currentUser(), "t", LocalDateTime.now(), "l", lotId);
        settleMix(lotId, date);
        recalcDownstream(lotId, date);
        stock.trueUpInventory(date, "mix_cost", lotId);
        db.audit("UPDATE", "lot", lotId, Db.params("unitCost", cost, "approved", true));
    }

    public void proposeMixCost(long lotId, BigDecimal cost) {
        requireMix(lotId);
        db.exec("UPDATE lot SET pending_unit_cost = :u, cost_pending = TRUE, cost_proposed_by = :by, cost_proposed_at = :t WHERE id = :l",
                "u", cost, "by", Db.currentUser(), "t", LocalDateTime.now(), "l", lotId);
        db.audit("UPDATE", "lot", lotId, Db.params("proposedUnitCost", cost));
    }

    public void approveMix(long lotId, LocalDate date) {
        var lot = db.byId("lot", lotId);
        if (!Vals.bool(lot.get("costPending"))) throw ApiException.conflict("قیمتی برای تأیید در این میکس نیست");
        applyMixCost(lotId, lot.get("pendingUnitCost") == null ? null : Vals.dec(lot.get("pendingUnitCost")), date);
    }

    public void rejectMix(long lotId) {
        if (!Vals.bool(db.byId("lot", lotId).get("costPending"))) throw ApiException.conflict("قیمتی برای رد در این میکس نیست");
        db.exec("UPDATE lot SET pending_unit_cost = NULL, cost_pending = FALSE WHERE id = :l", "l", lotId);
        db.audit("UPDATE", "lot", lotId, Db.params("proposedUnitCost", "rejected"));
    }

    private void requireCompleted(long runId) {
        if (!"COMPLETED".equals(db.byId("production_run", runId).get("status"))) throw ApiException.conflict("اول باید نوبت تولید تکمیل شود");
    }

    private void requireMix(long lotId) {
        if (!"MIX".equals(db.byId("lot", lotId).get("source"))) throw ApiException.bad("این عطف میکس نیست");
    }

    /** Blank stays "not entered"; a number must not be negative. */
    public static BigDecimal cost(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        BigDecimal c = Vals.dec(v);
        if (c.signum() < 0) throw ApiException.bad("قیمت تمام‌شده نمی‌تواند منفی باشد");
        return c;
    }
}
