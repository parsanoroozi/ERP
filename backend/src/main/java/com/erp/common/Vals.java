package com.erp.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Reading loosely typed values out of maps and request bodies. */
public final class Vals {
    private Vals() {}

    public static BigDecimal dec(Object v) {
        if (v == null || (v instanceof String s && s.isBlank())) return BigDecimal.ZERO;
        return v instanceof BigDecimal b ? b : new BigDecimal(v.toString());
    }

    public static Long lng(Object v) {
        if (v == null || (v instanceof String s && s.isBlank())) return null;
        return v instanceof Number n ? n.longValue() : Long.valueOf(v.toString());
    }

    public static int intv(Object v) {
        if (v == null || (v instanceof String s && s.isBlank())) return 0;
        return v instanceof Number n ? n.intValue() : new BigDecimal(v.toString()).intValue();
    }

    /** An optional amount that may be zero but never negative, such as a discount or a transport cost. */
    public static BigDecimal nonNeg(Object v, String label) {
        BigDecimal d = dec(v);
        if (d.signum() < 0) throw ApiException.bad(label + " نمی‌تواند منفی باشد");
        return d;
    }

    public static String str(Object v) {
        return v == null ? null : v.toString();
    }

    public static boolean bool(Object v) {
        return v instanceof Boolean b ? b : v != null && Boolean.parseBoolean(v.toString());
    }

    public static LocalDate date(Object v) {
        if (v == null || (v instanceof String s && s.isBlank())) return null;
        return v instanceof LocalDate d ? d : LocalDate.parse(v.toString().substring(0, 10));
    }

    public static LocalDate reqDate(Map<String, ?> m, String key) {
        LocalDate d = date(m.get(key));
        if (d == null) throw ApiException.bad("تاریخ الزامی است");
        return d;
    }

    /** Whole Rials. */
    public static BigDecimal rial(BigDecimal v) {
        return v.setScale(0, RoundingMode.HALF_UP);
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> rows(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? List.of() : (List<Map<String, Object>>) v;
    }

    public static boolean pos(BigDecimal v) { return v.signum() > 0; }
}
