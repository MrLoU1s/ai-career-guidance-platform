package com.careerguidance.backend.conversation;

/** Every generation slot and queue place is taken (NFR-11): refused at once rather than left waiting. */
public class ServiceBusyException extends RuntimeException {

    public ServiceBusyException() {
        super("the generation queue is full");
    }
}
