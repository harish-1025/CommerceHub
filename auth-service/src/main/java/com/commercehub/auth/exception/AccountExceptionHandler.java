package com.commercehub.auth.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class AccountExceptionHandler {

    @ExceptionHandler(DuplicateEmailException.class)
    public ProblemDetail duplicateEmail() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "An account with this email already exists.");
    }

    @ExceptionHandler(InvalidPasswordException.class)
    public ProblemDetail invalidPassword() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Password must fit within 72 UTF-8 bytes.");
    }
}
