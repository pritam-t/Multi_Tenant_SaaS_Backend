package com.pritam.saasbackend.tenantuser.domain;

import com.pritam.saasbackend.role.domain.Role;
import com.pritam.saasbackend.security.jwt.TokenCutoff;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * A user of one tenant. No schema in {@code @Table} and no tenant id: the tenant's
 * {@code search_path} decides which {@code users} table this is.
 */
@Entity
@Table(name = "users")
public class TenantUser {

    @Id
    private UUID id;

    // Unique per tenant, ignoring case: uk_users_email_lower.
    @Column(nullable = false, length = 255)
    private String email;

    @Column(name = "display_name", length = 100)
    private String displayName;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private TenantUserStatus status;

    // Access tokens issued before this are rejected; null means none were ever revoked.
    @Column(name = "tokens_valid_after")
    private OffsetDateTime tokensValidAfter;

    @ManyToMany
    @JoinTable(name = "user_roles",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id"))
    private Set<Role> roles = new HashSet<>();

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected TenantUser() {
    }

    public TenantUser(String email, String displayName, String passwordHash, Role role) {
        this.id = UUID.randomUUID();
        this.email = email;
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.status = TenantUserStatus.ACTIVE;
        this.roles.add(role);
        this.createdAt = OffsetDateTime.now();
        this.updatedAt = createdAt;
    }

    public void rename(String newDisplayName) {
        this.displayName = newDisplayName;
        touch();
    }

    /** Also rejects every access token issued so far. */
    public void changePassword(String newPasswordHash) {
        this.passwordHash = newPasswordHash;
        invalidateAccessTokens();
    }

    /** Also rejects every access token issued so far. */
    public void changeStatus(TenantUserStatus newStatus) {
        this.status = newStatus;
        invalidateAccessTokens();
    }

    /** Also rejects every access token issued so far. */
    public void changeRoles(Set<Role> newRoles) {
        this.roles.retainAll(newRoles);
        this.roles.addAll(newRoles);
        invalidateAccessTokens();
    }

    public void invalidateAccessTokens() {
        this.tokensValidAfter = TokenCutoff.next(tokensValidAfter);
        touch();
    }

    private void touch() {
        this.updatedAt = OffsetDateTime.now();
    }

    public boolean isActive() {
        return status == TenantUserStatus.ACTIVE;
    }

    public boolean hasRole(String roleName) {
        return roles.stream().anyMatch(role -> role.getName().equals(roleName));
    }

    /** Union of the permissions of all roles. */
    public Set<String> permissions() {
        Set<String> all = new TreeSet<>();
        roles.forEach(role -> all.addAll(role.getPermissions()));
        return all;
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public TenantUserStatus getStatus() {
        return status;
    }

    public OffsetDateTime getTokensValidAfter() {
        return tokensValidAfter;
    }

    public Set<Role> getRoles() {
        return Set.copyOf(roles);
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
