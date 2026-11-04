package com.erp.core;

import com.erp.common.ApiException;
import com.erp.common.Db;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@RequiredArgsConstructor
public class Settings {
    private final Db db;

    public String get(String key) {
        String v = db.scalar(String.class, "SELECT value FROM setting WHERE key = :k", "k", key);
        if (v == null) throw ApiException.bad("تنظیم " + key + " پیدا نشد");
        return v;
    }

    public BigDecimal num(String key) { return new BigDecimal(get(key)); }
    public int integer(String key) { return Integer.parseInt(get(key)); }
    public boolean flag(String key) { return Boolean.parseBoolean(get(key)); }

    /** Account id behind an acc.* setting. */
    public long account(String key) {
        String code = get("acc." + key);
        Long id = db.scalar(Long.class, "SELECT id FROM account WHERE code = :c", "c", code);
        if (id == null) throw ApiException.bad("حساب " + code + " در سرفصل‌ها پیدا نشد");
        return id;
    }
}
