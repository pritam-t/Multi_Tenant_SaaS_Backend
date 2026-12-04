package com.pritam.saasbackend.security.jwt;

/** Value of the {@code typ} claim: which realm an access token belongs to. */
public enum TokenType {
    PLATFORM,
    TENANT
}
