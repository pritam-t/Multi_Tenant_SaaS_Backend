package com.pritam.saasbackend.permission.api;

import com.pritam.saasbackend.permission.persistence.PermissionRepository;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The global permission definitions. Read-only for everyone: they change by migration only. */
@RestController
public class PermissionController {

    private final PermissionRepository permissionRepository;

    public PermissionController(PermissionRepository permissionRepository) {
        this.permissionRepository = permissionRepository;
    }

    @GetMapping("/t/permissions")
    @PreAuthorize("hasAuthority('ROLE_READ')")
    public List<PermissionResponse> listForTenant() {
        return list();
    }

    @GetMapping("/platform/permissions")
    public List<PermissionResponse> listForPlatform() {
        return list();
    }

    private List<PermissionResponse> list() {
        return permissionRepository.findAll(Sort.by("code")).stream().map(PermissionResponse::of).toList();
    }
}
