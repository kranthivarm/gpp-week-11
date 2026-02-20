package com.partnr.property.exception;

import com.partnr.property.dto.PropertyResponse;
import lombok.Getter;

@Getter
public class DuplicateRequestException extends RuntimeException {
    private final PropertyResponse cachedResponse;

    public DuplicateRequestException(String message, PropertyResponse cachedResponse) {
        super(message);
        this.cachedResponse = cachedResponse;
    }
}
