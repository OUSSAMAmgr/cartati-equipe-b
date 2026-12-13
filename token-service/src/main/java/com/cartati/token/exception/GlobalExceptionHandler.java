package com.cartati.token.exception;

import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.cartati.commons.error.CartatiExceptionHandler;

/**
 * Toutes les erreurs deviennent un ProblemDetail avec un {@code code} stable (voir CartatiExceptionHandler) :
 * sous-classes de BusinessException, VALIDATION_ERROR, MALFORMED_REQUEST, INTERNAL_ERROR.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends CartatiExceptionHandler {
}
