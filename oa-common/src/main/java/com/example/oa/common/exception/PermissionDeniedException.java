package com.example.oa.common.exception;

public class PermissionDeniedException extends RuntimeException {

    public PermissionDeniedException() {
        super("无访问权限");
    }

    public PermissionDeniedException(String msg) {
        super(msg);
    }
}
