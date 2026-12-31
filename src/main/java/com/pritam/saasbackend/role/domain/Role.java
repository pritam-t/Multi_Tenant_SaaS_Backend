package com.pritam.saasbackend.role.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A role of one tenant. No schema in {@code @Table}: the tenant's {@code search_path} decides.
 * Permissions are stored by code, with a foreign key to the platform's definitions.
 */
@Entity
@Table(name = "roles")
public class Role {

    public static final String TENANT_ADMIN = "TENANT_ADMIN";
    public static final String TENANT_USER = "TENANT_USER";

    @Id
    private UUID id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 255)
    private String description;

    /** Defined by the platform in R__default_roles.sql; the tenant cannot change or delete it. */
    @Column(name = "system_role", nullable = false)
    private boolean systemRole;

    @ElementCollection
    @CollectionTable(name = "role_permissions", joinColumns = @JoinColumn(name = "role_id"))
    @Column(name = "permission_code", nullable = false, length = 100)
    private Set<String> permissions = new HashSet<>();

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected Role() {
    }

    /** A custom role. System roles are only ever created by the tenant migration. */
    public Role(String name, String description, Set<String> permissions) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.description = description;
        this.systemRole = false;
        this.permissions = new HashSet<>(permissions);
        this.createdAt = OffsetDateTime.now();
        this.updatedAt = createdAt;
    }

    public void change(String newName, String newDescription, Set<String> newPermissions) {
        this.name = newName;
        this.description = newDescription;
        this.permissions.retainAll(newPermissions);
        this.permissions.addAll(newPermissions);
        this.updatedAt = OffsetDateTime.now();
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public boolean isSystemRole() {
        return systemRole;
    }

    public Set<String> getPermissions() {
        return Set.copyOf(permissions);
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
