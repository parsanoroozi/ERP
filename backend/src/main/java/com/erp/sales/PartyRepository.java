package com.erp.sales;

import com.erp.common.Db;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Map;

@Repository
@RequiredArgsConstructor
public class PartyRepository {
    private final Db db;

    public Map<String, Object> lockParty(long id) {
        return db.one("""
                SELECT full_name, is_customer, is_supplier, commodity_id, variety_id
                FROM party WHERE id = :id FOR UPDATE
                """, "id", id);
    }

    public boolean matchesCommodity(long variety, long commodity) {
        return db.find("""
                SELECT id FROM variety WHERE id = :v AND commodity_id = :c FOR SHARE
                """, "v", variety, "c", commodity).isPresent();
    }

    public Map<String, Object> insert(Map<String, Object> values) {
        String serial = String.valueOf(1000 + db.next("party"));
        values.put("serial", serial);
        return Map.of("id", db.insert("party", values), "serial", serial);
    }

    public void update(long id, Map<String, Object> changes) {
        db.update("party", id, changes);
    }
}
