package com.pritam.saasbackend.common.validation;

import java.util.Locale;

public final class Emails {

    private Emails() {
    }

    /** Emails are stored trimmed and lower-cased; unique indexes are on {@code lower(email)}. */
    public static String normalize(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }
}
