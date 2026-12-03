package com.caroclub.model;

import java.util.UUID;

/** Short-lived, in-memory challenge invitation between two users. */
public class Invitation {
    public String id = UUID.randomUUID().toString();
    public User from;
    public User to;
    public long expiresAt;
}
