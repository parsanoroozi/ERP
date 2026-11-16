package com.erp.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.ResultSetMetaData;
import java.sql.Time;
import java.sql.Timestamp;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Thin SQL layer. Reads return camelCase maps that serialize straight to JSON; every insert and update
 * on a business table also writes an audit_log row, which is how "every section has a log" is met.
 * Table and column names passed here always come from code, never from request input.
 */
@Component
@RequiredArgsConstructor
public class Db {
    private static final Set<String> NOT_AUDITED = Set.of("audit_log", "doc_counter", "voucher_line", "invoice_line",
            "waybill_line", "check_history", "production_input", "production_output", "stock_movement", "payroll_item", "attendance_shadow");

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;

    private static final RowMapper<Map<String, Object>> CAMEL = (rs, n) -> {
        ResultSetMetaData md = rs.getMetaData();
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 1; i <= md.getColumnCount(); i++) {
            Object v = rs.getObject(i);
            if (v instanceof java.sql.Date d) v = d.toLocalDate();
            else if (v instanceof Timestamp t) v = t.toLocalDateTime();
            else if (v instanceof Time t) v = t.toLocalTime().toString();
            row.put(camel(md.getColumnLabel(i)), v);
        }
        return row;
    };

    public static String camel(String s) {
        StringBuilder b = new StringBuilder();
        boolean up = false;
        for (char c : s.toCharArray()) {
            if (c == '_') { up = true; continue; }
            b.append(up ? Character.toUpperCase(c) : c);
            up = false;
        }
        return b.toString();
    }

    public static String snake(String s) {
        return s.replaceAll("([A-Z])", "_$1").toLowerCase();
    }

    public static Map<String, Object> params(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    public List<Map<String, Object>> list(String sql, Object... kv) {
        return jdbc.query(sql, params(kv), CAMEL);
    }

    public List<Map<String, Object>> listMap(String sql, Map<String, Object> p) {
        return jdbc.query(sql, p, CAMEL);
    }

    public Optional<Map<String, Object>> find(String sql, Object... kv) {
        List<Map<String, Object>> r = list(sql, kv);
        return r.isEmpty() ? Optional.empty() : Optional.of(r.get(0));
    }

    public Map<String, Object> one(String sql, Object... kv) {
        return find(sql, kv).orElseThrow(() -> ApiException.notFound("رکورد پیدا نشد"));
    }

    public Map<String, Object> byId(String table, Object id) {
        return one("SELECT * FROM " + table + " WHERE id = :id", "id", id);
    }

    public <T> T scalar(Class<T> type, String sql, Object... kv) {
        List<T> r = jdbc.queryForList(sql, params(kv), type);
        return r.isEmpty() ? null : r.get(0);
    }

    public BigDecimal dec(String sql, Object... kv) {
        BigDecimal v = scalar(BigDecimal.class, sql, kv);
        return v == null ? BigDecimal.ZERO : v;
    }

    public int exec(String sql, Object... kv) {
        return jdbc.update(sql, params(kv));
    }

    /** Insert values (keys are snake_case column names) and return the new id. */
    public long insert(String table, Map<String, Object> values) {
        Map<String, Object> clean = clean(values);
        String cols = String.join(",", clean.keySet());
        String binds = clean.keySet().stream().map(k -> ":" + k).collect(Collectors.joining(","));
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update("INSERT INTO " + table + "(" + cols + ") VALUES (" + binds + ")", new MapSqlParameterSource(clean), key, new String[]{"id"});
        long id = key.getKey().longValue();
        audit("CREATE", table, id, clean);
        return id;
    }

    public long insert(String table, Object... kv) {
        return insert(table, params(kv));
    }

    /**
     * Update the given columns and log what changed. A "version" among the values is the one the user's screen was showing:
     * if someone else saved in between, nothing is written and the user is told to reload.
     */
    public void update(String table, Object id, Map<String, Object> values) {
        Map<String, Object> clean = clean(values);
        Object expected = clean.remove("version");
        if (clean.isEmpty()) {
            if (scalar(Long.class, "SELECT count(*) FROM " + table + " WHERE id = :id", "id", id) == 0) throw ApiException.notFound("رکورد پیدا نشد");
            return;
        }
        Map<String, Object> before = NOT_AUDITED.contains(table) ? Map.of() : list("SELECT * FROM " + table + " WHERE id = :id", "id", id)
                .stream().findFirst().orElse(Map.of());
        String set = clean.keySet().stream().map(k -> k + " = :" + k).collect(Collectors.joining(", "));
        Map<String, Object> p = new HashMap<>(clean);
        p.put("__id", id);
        if (expected == null) {
            if (jdbc.update("UPDATE " + table + " SET " + set + " WHERE id = :__id", p) == 0) throw ApiException.notFound("رکورد پیدا نشد");
        } else {
            p.put("__version", ((Number) expected).intValue());
            if (jdbc.update("UPDATE " + table + " SET " + set + ", version = version + 1 WHERE id = :__id AND version = :__version", p) == 0) {
                if (scalar(Long.class, "SELECT count(*) FROM " + table + " WHERE id = :id", "id", id) == 0) throw ApiException.notFound("رکورد پیدا نشد");
                throw ApiException.conflict("این رکورد را هم‌زمان کاربر دیگری تغییر داده است؛ صفحه را به‌روز کنید و دوباره انجام دهید");
            }
        }
        Map<String, Object> diff = new LinkedHashMap<>();
        for (var e : clean.entrySet()) {
            Object old = before.get(camel(e.getKey()));
            if (!sameValue(old, e.getValue())) diff.put(e.getKey(), Arrays.asList(old, e.getValue()));
        }
        if (!diff.isEmpty()) audit("UPDATE", table, id, diff);
    }

    public void update(String table, Object id, Object... kv) {
        update(table, id, params(kv));
    }

    public void audit(String action, String entity, Object id, Object details) {
        if (NOT_AUDITED.contains(entity)) return;
        String text;
        try {
            Object safe = details instanceof Map<?, ?> m ? withoutSecrets(m) : details;
            text = json.writeValueAsString(safe);
        } catch (Exception e) {
            text = String.valueOf(details);
        }
        jdbc.update("INSERT INTO audit_log(username, action, entity, entity_id, details) VALUES (:u, :a, :e, :i, :d)",
                params("u", currentUser(), "a", action, "e", entity, "i", String.valueOf(id), "d", text));
    }

    private static Map<Object, Object> withoutSecrets(Map<?, ?> m) {
        Map<Object, Object> copy = new LinkedHashMap<>(m);
        copy.remove("password_hash");
        return copy;
    }

    public static String currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? "system" : auth.getName();
    }

    /** Next value of a named document counter; safe under concurrent transactions. */
    public long next(String counter) {
        return Objects.requireNonNull(scalar(Long.class,
                "INSERT INTO doc_counter(name, value) VALUES (:n, 1) ON CONFLICT (name) DO UPDATE SET value = doc_counter.value + 1 RETURNING value",
                "n", counter));
    }

    private static Map<String, Object> clean(Map<String, Object> values) {
        Map<String, Object> out = new LinkedHashMap<>();
        values.forEach((k, v) -> out.put(k, v instanceof String s && s.isBlank() ? null : v));
        return out;
    }

    private static boolean sameValue(Object a, Object b) {
        if (a == null || b == null) return a == b;
        if (a instanceof BigDecimal x) {
            try { return x.compareTo(new BigDecimal(b.toString())) == 0; } catch (NumberFormatException e) { return false; }
        }
        return a.toString().equals(b.toString());
    }
}
