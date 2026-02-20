package com.partnr.property.exception;

import com.partnr.property.dto.PropertyResponse;
import lombok.Getter;

public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
