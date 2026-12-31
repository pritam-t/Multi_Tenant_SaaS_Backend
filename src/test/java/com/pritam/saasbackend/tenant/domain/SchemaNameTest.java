package com.pritam.saasbackend.tenant.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class SchemaNameTest {

    @Test
    void isBuiltFromTheTenantIdOnly() {
        assertThat(SchemaName.forTenant(UUID.fromString("3f9a1c07-b2de-4a11-8000-000000000001")))
                .isEqualTo("t_3f9a1c07b2de");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "", "public", "pg_catalog", "t_", "t_abc", "T_3F9A1C07B2DE", "tenant_3f9a1c07b2de",
            "t_3f9a1c07b2de, public", "t_3f9a1c07b2de\"; DROP SCHEMA public CASCADE; --",
            "t_3f9a1c07b2de\n", "t_3f9a1c07b2dé", "t_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    })
    void rejectsEverythingThatIsNotATenantSchema(String name) {
        assertThatIllegalArgumentException().isThrownBy(() -> SchemaName.requireTenantSchema(name));
    }

    @Test
    void errorNeverRepeatsTheRejectedValue() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> SchemaName.requireTenantSchema("evil; DROP"))
                .withMessageNotContaining("evil");
    }

    @Test
    void onlyTenantSchemasAndPublicAreRoutable() {
        assertThat(SchemaName.requireRoutable("public")).isEqualTo("public");
        assertThat(SchemaName.requireRoutable(SchemaName.TEMPLATE)).isEqualTo(SchemaName.TEMPLATE);
        assertThatIllegalArgumentException().isThrownBy(() -> SchemaName.requireRoutable("pg_catalog"));
    }
}
