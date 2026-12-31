package com.pritam.saasbackend.tenant.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Registry entry of a tenant. Its data lives in the schema named {@code schemaName}. */
@Entity
@Table(name = "tenants", schema = "public")
public class Tenant {

    private static final int MAX_ERROR_LENGTH = 500;

    @Id
    private UUID id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, unique = true, length = 100)
    private String slug;

    /** Generated from the id; never derived from user input and never changed. */
    @Column(name = "schema_name", nullable = false, unique = true, updatable = false, length = 100)
    private String schemaName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private TenantStatus status;

    /** For operators only; may contain SQL details, so it is never returned by the API. */
    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected Tenant() {
    }

    /** A new tenant, whose schema does not exist yet. */
    public Tenant(String name, String slug) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.slug = slug;
        this.schemaName = SchemaName.forTenant(id);
        this.status = TenantStatus.PROVISIONING;
        this.createdAt = OffsetDateTime.now();
        this.updatedAt = createdAt;
    }

    public void rename(String newName) {
        this.name = newName;
        touch();
    }

    public void changeStatus(TenantStatus newStatus) {
        this.status = newStatus;
        this.lastError = null;
        touch();
    }

    public void failProvisioning(String error) {
        this.status = TenantStatus.PROVISIONING_FAILED;
        this.lastError = error != null && error.length() > MAX_ERROR_LENGTH
                ? error.substring(0, MAX_ERROR_LENGTH) : error;
        touch();
    }

    private void touch() {
        this.updatedAt = OffsetDateTime.now();
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public String getSchemaName() {
        return schemaName;
    }

    public TenantStatus getStatus() {
        return status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
