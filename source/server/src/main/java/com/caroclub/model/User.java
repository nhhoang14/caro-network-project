package com.caroclub.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Persistent login identity with transient connection and room state. */
@Document("users")
public class User {
    @Id public String id = UUID.randomUUID().toString();
    @Indexed(unique = true) public String username;
    @JsonIgnore public String passwordHash;
    public String name = "Người chơi";

    @Transient @JsonIgnore public String token, roomId, accountUserId;
    @Transient @JsonIgnore public final Set<String> connections = new LinkedHashSet<>();
    @Transient @JsonIgnore public long lastSeen, lastChat = -1, lastDrawOffer = -1;

    public User() {}

    public User(String id, String username, String passwordHash, String name) {
        this.id = id;
        this.username = username;
        this.passwordHash = passwordHash;
        this.name = name;
    }

    public boolean online() {
        return !connections.isEmpty();
    }
}
