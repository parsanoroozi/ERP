package com.erp.core;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** In production the built React app is served by this server. Browser routes such as /warehouse fall back to index.html. */
@Controller
public class SpaController {
    @GetMapping({"/", "/{path:[^.]*}", "/{a:[^.]*}/{b:[^.]*}"})
    public String index(jakarta.servlet.http.HttpServletRequest req) {
        if (req.getRequestURI().startsWith("/api")) return "forward:/error";
        return "forward:/index.html";
    }
}
