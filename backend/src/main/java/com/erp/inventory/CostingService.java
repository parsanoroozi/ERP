package com.erp.inventory;

import com.erp.accounting.Posting;
import com.erp.common.Db;
import com.erp.common.Vals;
import com.erp.core.Settings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * Production cost. The client has no formula: the accountant types the cost of each output by hand, at completion or later.
 * The inventory account moves by what came out minus what went in; the rest (supplies, side costs and any gap) is settled
 * against the supplies, overhead and production-variance accounts. A mix still takes the weighted average of its sources.
 */
@Service
@RequiredArgsConstructor
public class CostingService {
    private final Db db;
    private final Settings settings;
    private final Posting posting;

    /**
     * Writes the hand-entered costs onto the output lots and brings the run's voucher to match, posting only the change.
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

    public void recalcMix(long mixLotId) {
        var sources = db.list("""
                SELECT -m.quantity AS quantity, l.unit_cost, l.price_status FROM stock_movement m JOIN lot l ON l.id = m.lot_id
                WHERE m.source_type = 'mix' AND m.source_id = :id AND m.type = 'MIX_OUT'""", "id", mixLotId);
        BigDecimal qty = BigDecimal.ZERO, value = BigDecimal.ZERO;
        for (var s : sources) {
            qty = qty.add(Vals.dec(s.get("quantity")));
            value = value.add(Vals.dec(s.get("quantity")).multiply(Vals.dec(s.get("unitCost"))));
        }
        BigDecimal unit = qty.signum() == 0 ? BigDecimal.ZERO : value.divide(qty, 4, RoundingMode.HALF_UP);
        db.exec("UPDATE lot SET unit_cost = :u, price_status = :s WHERE id = :l", "u", unit, "s",
                worst(sources.stream().map(s -> String.valueOf(s.get("priceStatus"))).toList()), "l", mixLotId);
    }

    /**
     * A lot's cost changed. Mixes made from it follow it; production runs that consumed it keep their hand-entered output
     * costs, and only their variance changes, posted on the given date.
     */
    public void recalcDownstream(long lotId, LocalDate date) {
        Deque<Long> queue = new ArrayDeque<>(List.of(lotId));
        Set<Long> seen = new HashSet<>();
        while (!queue.isEmpty()) {
            long current = queue.poll();
            if (!seen.add(current)) continue;
            for (var r : db.list("""
                    SELECT DISTINCT r.id FROM production_input i JOIN production_run r ON r.id = i.run_id WHERE i.lot_id = :l AND r.status = 'COMPLETED'""", "l", current))
                settleRun(Vals.lng(r.get("id")), date);
            for (var m : db.list("SELECT DISTINCT source_id FROM stock_movement WHERE lot_id = :l AND type = 'MIX_OUT'", "l", current)) {
                long mixLot = Vals.lng(m.get("sourceId"));
                recalcMix(mixLot);
                queue.add(mixLot);
            }
        }
    }

    /** NONE (no price yet) is worse than PROVISIONAL, which is worse than FINAL. */
    private static String worst(List<String> statuses) {
        if (statuses.contains("NONE")) return "NONE";
        if (statuses.contains("PROVISIONAL")) return "PROVISIONAL";
        return "FINAL";
    }
}
