package com.caroclub.model;

import java.util.UUID;

public class Invitation {
    public String id = UUID.randomUUID().toString();
    public User from;
    public User to;
    public long expiresAt;
}
