package com.erp.core;

import com.erp.common.ApiException;
import com.erp.common.Db;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Settings, audit log and file attachments. */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class SystemController {
    private static final Set<String> OWNER_TYPES = Set.of("waybill", "invoice", "check", "voucher", "employee", "company");
    private static final Set<String> ALLOWED_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "application/pdf");

    private final Db db;
    private final Settings settings;
    private final Access access;

    @Value("${erp.upload-dir}")
    private String uploadDir;

    @GetMapping("/settings")
    public List<Map<String, Object>> settings() {
        return db.list("SELECT * FROM setting ORDER BY key");
    }

    @PutMapping("/settings/{key}")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public void setSetting(@PathVariable String key, @RequestBody Map<String, Object> in) {
        settings.get(key);
        db.exec("UPDATE setting SET value = :v, provisional = FALSE WHERE key = :k", "v", in.get("value") == null ? "" : String.valueOf(in.get("value")).trim(), "k", key);
        db.audit("UPDATE", "setting", key, in);
    }

    @GetMapping("/audit")
    @PreAuthorize(Access.FINANCE)
    public List<Map<String, Object>> audit(@RequestParam(required = false) String entity, @RequestParam(required = false) String entityId,
                                           @RequestParam(required = false) String username, @RequestParam(defaultValue = "300") int limit) {
        return db.list("""
                SELECT * FROM audit_log
                WHERE (CAST(:e AS text) IS NULL OR entity = :e) AND (CAST(:i AS text) IS NULL OR entity_id = :i) AND (CAST(:u AS text) IS NULL OR username = :u)
                ORDER BY id DESC LIMIT :l""", "e", entity, "i", entityId, "u", username, "l", Math.min(limit, 2000));
    }

    @GetMapping("/attachments/{ownerType}/{ownerId}")
    public List<Map<String, Object>> attachments(@PathVariable String ownerType, @PathVariable long ownerId) {
        return db.list("SELECT id, filename, content_type, size_bytes, uploaded_by, uploaded_at FROM attachment WHERE owner_type = :t AND owner_id = :o ORDER BY id",
                "t", ownerType, "o", ownerId);
    }

    @PostMapping("/attachments/{ownerType}/{ownerId}")
    @Transactional
    public Map<String, Object> upload(@PathVariable String ownerType, @PathVariable long ownerId, @RequestParam("file") MultipartFile file) throws IOException {
        if (!OWNER_TYPES.contains(ownerType)) throw ApiException.bad("نوع سند معتبر نیست");
        // The company logo appears on every printed document, so only a super admin may change it.
        if ("company".equals(ownerType) && !access.hasRole("SUPER_ADMIN")) throw ApiException.forbidden("فقط سوپر ادمین می‌تواند لوگو را تغییر دهد");
        if (!ALLOWED_TYPES.contains(String.valueOf(file.getContentType()))) throw ApiException.bad("فقط عکس (JPG، PNG، WEBP) و PDF مجاز است");
        Long n = db.scalar(Long.class, "SELECT count(*) FROM attachment WHERE owner_type = :t AND owner_id = :o", "t", ownerType, "o", ownerId);
        if (n != null && n >= settings.integer("attachment.max_per_owner")) throw ApiException.bad("تعداد پیوست‌ها به حداکثر رسیده است");
        Path dir = Path.of(uploadDir).toAbsolutePath();
        Files.createDirectories(dir);
        String stored = UUID.randomUUID().toString();
        file.transferTo(dir.resolve(stored));
        long id = db.insert("attachment", "owner_type", ownerType, "owner_id", ownerId, "filename", Path.of(String.valueOf(file.getOriginalFilename())).getFileName().toString(),
                "content_type", file.getContentType(), "size_bytes", file.getSize(), "stored_name", stored, "uploaded_by", Db.currentUser());
        return Map.of("id", id);
    }

    @GetMapping("/attachments/file/{id}")
    public ResponseEntity<FileSystemResource> download(@PathVariable long id) {
        var a = db.byId("attachment", id);
        Path p = Path.of(uploadDir).toAbsolutePath().resolve((String) a.get("storedName"));
        if (!Files.exists(p)) throw ApiException.notFound("فایل پیدا نشد");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType((String) a.get("contentType")))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename((String) a.get("filename"), StandardCharsets.UTF_8).build().toString())
                .body(new FileSystemResource(p));
    }

    @DeleteMapping("/attachments/{id}")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public void deleteAttachment(@PathVariable long id) throws IOException {
        var a = db.byId("attachment", id);
        db.audit("DELETE", "attachment", id, a);
        db.exec("DELETE FROM attachment WHERE id = :id", "id", id);
        Files.deleteIfExists(Path.of(uploadDir).toAbsolutePath().resolve((String) a.get("storedName")));
    }
}
