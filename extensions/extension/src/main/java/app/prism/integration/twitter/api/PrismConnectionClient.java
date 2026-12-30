package app.prism.integration.twitter.api;

import java.io.IOException;
import java.net.ProtocolException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONException;
import org.json.JSONObject;

public final class PrismConnectionClient {
    private static final String PAIR_PATH = "/api/v1/extension/pair";
    private static final String CATALOG_PATH = "/api/v1/extension/catalog";
    private static final String INVALID_CODE = "Enter a valid Prism pairing code.";
    private static final String CONNECTION_NAME = "Prism for NewX";
    private static final int PAIR_RESPONSE_LIMIT = 4096;
    private static final int CATALOG_RESPONSE_LIMIT = 4 * 1_048_576;
    private static final Pattern PAIRING_CODE = Pattern.compile("prism1\\.([A-Za-z0-9_-]+)\\.[A-Za-z0-9_-]{20,128}");

    private final OkHttpClient http;

    public PrismConnectionClient() {
        this(new OkHttpClient.Builder());
    }

    PrismConnectionClient(OkHttpClient.Builder builder) {
        http = PrismHttp.client(builder);
    }

    /** Reads the instance address for display before sending the pairing code. */
    public static URI pairingOrigin(String code) {
        if (code == null) {
            throw new IllegalArgumentException(INVALID_CODE);
        }
        String trimmed = code.trim();
        Matcher match = PAIRING_CODE.matcher(trimmed);
        if (trimmed.length() > 1024 || !match.matches()) {
            throw new IllegalArgumentException(INVALID_CODE);
        }
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(match.group(1));
            String value = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            URI origin = PrismHttp.origin(value);
            if (!HttpUrl.get(value).toString().equals(value + "/")) {
                throw new IllegalArgumentException(INVALID_CODE);
            }
            return origin;
        } catch (IllegalArgumentException | CharacterCodingException error) {
            throw new IllegalArgumentException(INVALID_CODE);
        }
    }

    /** Redeems the code against its embedded origin. Call on a background thread. */
    public PrismConnection pair(String code) throws IOException {
        URI origin = pairingOrigin(code);
        String trimmed = code.trim();
        String json;
        try {
            json = new JSONObject().put("code", trimmed).put("name", CONNECTION_NAME).toString();
        } catch (JSONException error) {
            throw new ProtocolException("Could not encode the Prism pairing request.");
        }
        Request request = PrismHttp.request(origin, PAIR_PATH)
                .post(RequestBody.create(json, PrismHttp.JSON))
                .build();
        try (Response response = http.newCall(request).execute()) {
            if (response.code() != 200) {
                throw PrismHttp.httpError(response, trimmed);
            }
            try {
                JSONObject result = PrismHttp.readJson(response, PAIR_RESPONSE_LIMIT);
                String id = PrismHttp.requiredString(result, "connectionId");
                UUID connectionId = UUID.fromString(id);
                String token = PrismHttp.requiredString(result, "token");
                if (!connectionId.toString().equals(id) || !PrismHttp.validToken(token)
                        || !token.startsWith("prismext." + id + ".")) {
                    throw new JSONException("The token and connection ID do not match.");
                }
                return new PrismConnection(origin, connectionId, token);
            } catch (JSONException | IllegalArgumentException error) {
                throw new ProtocolException("Prism returned an invalid pairing response.");
            }
        }
    }

    /** Confirms that the paired connection can read its catalog. Call on a background thread. */
    public void testConnection(PrismConnection connection) throws IOException {
        Request request = PrismHttp.authenticatedRequest(connection.origin(), CATALOG_PATH, connection.token())
                .get()
                .build();
        try (Response response = http.newCall(request).execute()) {
            if (response.code() != 200) {
                throw PrismHttp.httpError(response, connection.token());
            }
            try {
                JSONObject catalog = PrismHttp.readJson(response, CATALOG_RESPONSE_LIMIT);
                catalog.getJSONArray("tags");
                catalog.getJSONArray("people");
            } catch (JSONException error) {
                throw new ProtocolException("Prism returned an invalid catalog response.");
            }
        }
    }
}
