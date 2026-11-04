package com.erp.inventory;

import com.erp.common.Db;
import com.erp.common.Vals;
import com.erp.core.Settings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Production cost. The client's formula document is still pending, so the split between outputs is a setting:
 * cost.method = WEIGHT (default) or COEFFICIENT (weight x product_type.cost_weight). Only this class needs to change for a new formula.
 */
@Service
@RequiredArgsConstructor
public class CostingService {
    private final Db db;
    private final Settings settings;
    private final StockService stock;

    public record Outcome(BigDecimal inputCost, BigDecimal supplyCost, String priceStatus) {}

    /** Recomputes one completed run from the current cost of its input lots and writes the unit cost on each output lot. */
    public Outcome recalcRun(long runId) {
        var run = db.byId("production_run", runId);
        var inputs = db.list("SELECT i.quantity, l.unit_cost, l.price_status FROM production_input i JOIN lot l ON l.id = i.lot_id WHERE i.run_id = :r", "r", runId);
        BigDecimal inputCost = inputs.stream().map(i -> Vals.dec(i.get("quantity")).multiply(Vals.dec(i.get("unitCost")))).reduce(BigDecimal.ZERO, BigDecimal::add);
        String status = worst(inputs.stream().map(i -> String.valueOf(i.get("priceStatus"))).toList());

        var outputs = db.list("""
                SELECT o.*, pt.cost_weight, pt.bears_cost FROM production_output o JOIN product p ON p.id = o.product_id LEFT JOIN product_type pt ON pt.id = p.product_type_id WHERE o.run_id = :r""", "r", runId);
        BigDecimal supplyCost = BigDecimal.ZERO;
        for (var o : outputs)
            if (o.get("packSupplyId") != null)
                supplyCost = supplyCost.add(stock.supplyAverageCost(o.get("packSupplyId")).multiply(BigDecimal.valueOf(Vals.intv(o.get("packs")))));

        BigDecimal total = inputCost.add(Vals.dec(run.get("sideCosts"))).add(supplyCost);
        boolean byCoefficient = "COEFFICIENT".equals(settings.get("cost.method"));
        BigDecimal shares = BigDecimal.ZERO;
        for (var o : outputs) shares = shares.add(share(o, byCoefficient));

        for (var o : outputs) {
            BigDecimal qty = Vals.dec(o.get("quantity"));
            BigDecimal outTotal = shares.signum() == 0 ? BigDecimal.ZERO : total.multiply(share(o, byCoefficient)).divide(shares, 2, RoundingMode.HALF_UP);
            BigDecimal unit = qty.signum() == 0 ? BigDecimal.ZERO : outTotal.divide(qty, 4, RoundingMode.HALF_UP);
            db.exec("UPDATE production_output SET unit_cost = :u, total_cost = :t WHERE id = :i", "u", unit, "t", outTotal, "i", o.get("id"));
            if (o.get("lotId") != null) setLotCost(Vals.lng(o.get("lotId")), unit, Vals.bool(o.get("bearsCost")) ? status : "FINAL");
        }
        db.exec("UPDATE production_run SET input_cost = :c WHERE id = :r", "c", inputCost, "r", runId);
        return new Outcome(inputCost, supplyCost, status);
    }

    private BigDecimal share(Map<String, Object> o, boolean byCoefficient) {
        if (!Vals.bool(o.get("bearsCost"))) return BigDecimal.ZERO;
        BigDecimal qty = Vals.dec(o.get("quantity"));
        return byCoefficient ? qty.multiply(Vals.dec(o.get("costWeight"))) : qty;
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
        setLotCost(mixLotId, unit, worst(sources.stream().map(s -> String.valueOf(s.get("priceStatus"))).toList()));
    }

    private void setLotCost(long lotId, BigDecimal unit, String status) {
        db.exec("UPDATE lot SET unit_cost = :u, price_status = :s WHERE id = :l", "u", unit, "s", status, "l", lotId);
    }

    /** A lot's cost changed: follow it into every run and mix that consumed it, however deep the chain goes. */
    public void recalcDownstream(long lotId) {
        Deque<Long> queue = new ArrayDeque<>(List.of(lotId));
        Set<Long> seen = new HashSet<>();
        while (!queue.isEmpty()) {
            long current = queue.poll();
            if (!seen.add(current)) continue;
            for (var r : db.list("""
                    SELECT DISTINCT r.id FROM production_input i JOIN production_run r ON r.id = i.run_id WHERE i.lot_id = :l AND r.status = 'COMPLETED'""", "l", current)) {
                long runId = Vals.lng(r.get("id"));
                recalcRun(runId);
                db.list("SELECT lot_id FROM production_output WHERE run_id = :r AND lot_id IS NOT NULL", "r", runId).forEach(o -> queue.add(Vals.lng(o.get("lotId"))));
            }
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
