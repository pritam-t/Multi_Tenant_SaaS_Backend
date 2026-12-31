package com.pritam.saasbackend.tenantuser.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

/** The complete new set of roles; an empty set removes them all. */
public record SetRolesRequest(@NotNull @Size(max = 50) Set<@NotNull UUID> roleIds) {
}
