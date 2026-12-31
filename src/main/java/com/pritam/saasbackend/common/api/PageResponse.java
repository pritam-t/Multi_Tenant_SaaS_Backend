package com.pritam.saasbackend.common.api;

import org.springframework.data.domain.Page;

import java.util.List;

/** One page of a list endpoint. Our own shape, so the API does not depend on Spring Data's JSON. */
public record PageResponse<T>(
        List<T> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    /** Upper bound for {@code size}, so one request cannot read a whole table. */
    public static final int MAX_SIZE = 100;

    public static <T> PageResponse<T> of(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
