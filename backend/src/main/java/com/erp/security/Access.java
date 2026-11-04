package com.erp.security;

import com.erp.common.ApiException;
import com.erp.common.Db;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.List;

/** Role names for @PreAuthorize, and warehouse-level scope: a keeper only sees and touches their assigned warehouses. */
@Component
@RequiredArgsConstructor
public class Access {
    public static final String ADMIN = "hasRole('SUPER_ADMIN')";
    public static final String FINANCE = "hasAnyRole('SUPER_ADMIN','ACCOUNTANT')";
    public static final String STOCK_WRITE = "hasAnyRole('SUPER_ADMIN','WAREHOUSE')";

    private final Db db;

    public boolean hasRole(String role) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(("ROLE_" + role)::equals);
    }

    public boolean isKeeper() { return hasRole("WAREHOUSE"); }

    /** Warehouses the current keeper may use, or null when the user is not limited. */
    public List<Long> scope() {
        if (!isKeeper()) return null;
        List<Long> ids = db.list("SELECT uw.warehouse_id FROM user_warehouse uw JOIN app_user u ON u.id = uw.user_id WHERE u.username = :u", "u", Db.currentUser())
                .stream().map(r -> ((Number) r.get("warehouseId")).longValue()).toList();
        return ids.isEmpty() ? List.of(-1L) : ids;
    }

    public void requireWarehouse(Long warehouseId) {
        List<Long> s = scope();
        if (s != null && !s.contains(warehouseId)) throw ApiException.forbidden("به این انبار دسترسی ندارید");
    }
}
