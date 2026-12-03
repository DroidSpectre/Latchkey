package io.latchkey.bridge;

class LanException extends Exception {
    LanException(String message) {
        super(message);
    }

    LanException(String message, Throwable cause) {
        super(message, cause);
    }
}
