package com.pritam.saasbackend.tenantuser.application;

import com.pritam.saasbackend.common.validation.Emails;
import com.pritam.saasbackend.role.domain.Role;
import com.pritam.saasbackend.role.persistence.RoleRepository;
import com.pritam.saasbackend.tenantuser.domain.TenantUser;
import com.pritam.saasbackend.tenantuser.persistence.TenantUserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Creates the first TENANT_ADMIN of a new tenant, inside the provisioning transaction. */
@Component
public class TenantAdminFactory {

    private final TenantUserRepository tenantUserRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    public TenantAdminFactory(
            TenantUserRepository tenantUserRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.tenantUserRepository = tenantUserRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID createFirstAdmin(String email, String password) {
        Role adminRole = roleRepository.findByName(Role.TENANT_ADMIN)
                .orElseThrow(() -> new IllegalStateException("Tenant migration did not create TENANT_ADMIN"));
        return tenantUserRepository.save(new TenantUser(
                Emails.normalize(email), null, passwordEncoder.encode(password), adminRole)).getId();
    }
}
