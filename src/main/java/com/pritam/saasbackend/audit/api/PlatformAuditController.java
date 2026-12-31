package com.pritam.saasbackend.audit.api;

import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.audit.domain.AuditLogEntry;
import com.pritam.saasbackend.audit.persistence.AuditLogRepository;
import com.pritam.saasbackend.common.api.PageResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The global audit log, newest first. Read-only by design; the table rejects changes anyway. */
@RestController
public class PlatformAuditController {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));

    private final AuditLogRepository auditLogRepository;

    public PlatformAuditController(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    /** @param from inclusive; @param to exclusive, so consecutive ranges never overlap */
    @GetMapping("/platform/audit")
    public PageResponse<AuditEntryResponse> list(
            @RequestParam(required = false) UUID tenantId,
            @RequestParam(required = false) AuditAction action,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(PageResponse.MAX_SIZE) int size
    ) {
        List<Specification<AuditLogEntry>> filters = new ArrayList<>();
        if (tenantId != null) {
            filters.add((entry, query, builder) -> builder.equal(entry.get("tenantId"), tenantId));
        }
        if (action != null) {
            filters.add((entry, query, builder) -> builder.equal(entry.get("action"), action));
        }
        if (from != null) {
            filters.add((entry, query, builder) -> builder.greaterThanOrEqualTo(entry.get("createdAt"), from));
        }
        if (to != null) {
            filters.add((entry, query, builder) -> builder.lessThan(entry.get("createdAt"), to));
        }
        return PageResponse.of(auditLogRepository
                .findAll(Specification.allOf(filters), PageRequest.of(page, size, NEWEST_FIRST))
                .map(AuditEntryResponse::of));
    }
}
