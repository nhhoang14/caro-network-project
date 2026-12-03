package com.caroclub.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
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

    @Transient @JsonIgnore public String token, roomId, role, accountUserId;
    @Transient @JsonIgnore public String guestId = id;
    @Transient @JsonIgnore public final Map<String, Connection> connections = new LinkedHashMap<>();
    @Transient @JsonIgnore public long lastSeen, lastChat = -1, lastDrawOffer = -1;

    public User() {}

    public User(String id, String username, String passwordHash, String name) {
        this.id = id;
        this.username = username;
        this.passwordHash = passwordHash;
        this.name = name;
        this.guestId = id;
    }

    public boolean online() {
        return !connections.isEmpty();
    }

    /** Transport callbacks associated with one socket connection. */
    public record Connection(Consumer<Object> send, Runnable close) {}
}
