package com.docshare.guard.rebac;

public class RebacUnavailableException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public RebacUnavailableException(String message) {
        super(message);
    }
}
