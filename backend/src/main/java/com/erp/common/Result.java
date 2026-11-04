package com.erp.common;

import java.util.ArrayList;
import java.util.List;

/** Response of an operation that succeeded but may carry warnings (low stock, over credit limit, weight imbalance). */
public record Result(Object id, Object data, List<String> warnings) {
    public static Result of(Object id, List<String> warnings) { return new Result(id, null, warnings); }
    public static Result of(Object id, Object data, List<String> warnings) { return new Result(id, data, warnings); }
    public static Result ok(Object id) { return new Result(id, null, new ArrayList<>()); }
}
