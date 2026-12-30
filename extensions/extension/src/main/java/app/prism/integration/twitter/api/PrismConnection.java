package app.prism.integration.twitter.api;

import java.net.URI;
import java.util.UUID;

/** Credentials returned by pairing, bound to the Prism origin that issued them. */
public final class PrismConnection {
    private final URI origin;
    private final UUID connectionId;
    private final String token;

    PrismConnection(URI origin, UUID connectionId, String token) {
        this.origin = origin;
        this.connectionId = connectionId;
        this.token = token;
    }

    public URI origin() {
        return origin;
    }

    public UUID connectionId() {
        return connectionId;
    }

    public String token() {
        return token;
    }
}
