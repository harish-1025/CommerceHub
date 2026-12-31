package com.commercehub.order.exception;

public class DependencyException extends RuntimeException {
    public DependencyException(String service) {
        super(service + " returned an invalid response");
    }

    public DependencyException(String service, Throwable cause) {
        super(service + " is unavailable", cause);
    }
}
