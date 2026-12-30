package app.prism.integration.twitter.api;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ProtocolException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import okhttp3.Authenticator;
import okhttp3.CookieJar;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class PrismCaptureClient {
    private static final String BOOKMARKS_PATH = "/api/v1/extension/bookmarks";
    private static final String INVALID_ORIGIN = "Use a Prism HTTPS origin or an HTTP loopback origin.";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final int MAX_RESPONSE_BYTES = 1_048_576;
    private static final Pattern TOKEN = Pattern.compile("prismext\\.[0-9a-f-]{36}\\.[A-Za-z0-9_-]{40,64}");

    private final String endpoint;
    private final OkHttpClient http;

    public PrismCaptureClient(String origin) {
        this(origin, new OkHttpClient.Builder());
    }

    PrismCaptureClient(String origin, OkHttpClient.Builder builder) {
        endpoint = endpoint(origin);
        http = builder
                .cookieJar(CookieJar.NO_COOKIES)
                .authenticator(Authenticator.NONE)
                .proxyAuthenticator(Authenticator.NONE)
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .connectTimeout(10, TimeUnit.SECONDS)
                .callTimeout(20, TimeUnit.SECONDS)
                .build();
    }

    /** Submits one save and waits for Prism's reply. Call on a background thread. */
    public PrismCaptureResult capture(String token, PrismCaptureRequest capture) throws IOException {
        if (token == null || !TOKEN.matcher(token).matches()) {
            throw new IllegalArgumentException("A paired Prism extension token is required.");
        }
        String json;
        try {
            json = capture.json();
        } catch (JSONException error) {
            throw new ProtocolException("Could not encode the Prism capture request.");
        }
        Request request = new Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-store")
                .post(RequestBody.create(json, JSON))
                .build();
        try (Response response = http.newCall(request).execute()) {
            int code = response.code();
            if (code != 200 && code != 409) {
                throw httpError(response);
            }
            try {
                return commandResult(code, readJson(response), capture);
            } catch (JSONException | IllegalArgumentException error) {
                throw new ProtocolException("Prism returned an invalid capture response.");
            }
        }
    }

    private static String endpoint(String value) {
        if (value == null) {
            throw new IllegalArgumentException(INVALID_ORIGIN);
        }
        URI origin;
        try {
            origin = new URI(value);
        } catch (URISyntaxException error) {
            throw new IllegalArgumentException(INVALID_ORIGIN);
        }
        String host = origin.getHost();
        boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
        if (host == null || origin.getRawUserInfo() != null || origin.getRawQuery() != null
                || origin.getRawFragment() != null || origin.getPort() == 0 || origin.getPort() > 65535
                || !(origin.getRawPath().isEmpty() || "/".equals(origin.getRawPath()))
                || !("https".equalsIgnoreCase(origin.getScheme())
                        || (loopback && "http".equalsIgnoreCase(origin.getScheme())))) {
            throw new IllegalArgumentException(INVALID_ORIGIN);
        }
        return origin.resolve(BOOKMARKS_PATH).toASCIIString();
    }

    private static PrismCaptureResult commandResult(int code, JSONObject json, PrismCaptureRequest request)
            throws JSONException {
        UUID operationId = request.operationId();
        if (!matchesEnvelope(json, operationId)) {
            throw new JSONException("Unexpected protocol version or operation ID.");
        }
        String status = requiredString(json, "status");
        if (code == 200 && "accepted".equals(status)) {
            JSONObject frame = json.getJSONObject("frame");
            if (!matchesEnvelope(frame, operationId)) {
                throw new JSONException("Unexpected change frame.");
            }
            JSONArray changes = frame.getJSONArray("changes");
            for (int i = 0; i < changes.length(); i++) {
                JSONObject change = changes.getJSONObject(i);
                if ("bookmark.upsert".equals(change.opt("type"))
                        && request.bookmarkId().toString().equals(change.getJSONObject("bookmark").opt("id"))) {
                    return new PrismCaptureResult(PrismCaptureResult.Status.ACCEPTED, operationId,
                            request.bookmarkId(), null);
                }
            }
            throw new JSONException("The change frame did not contain the saved bookmark.");
        }
        if (code == 200 && "already_exists".equals(status)) {
            String id = requiredString(json.getJSONObject("bookmark"), "id");
            UUID duplicate = UUID.fromString(id);
            if (!duplicate.toString().equals(id)) {
                throw new JSONException("Invalid existing bookmark ID.");
            }
            return new PrismCaptureResult(PrismCaptureResult.Status.ALREADY_EXISTS, operationId, duplicate, null);
        }
        if (code == 409 && "rejected".equals(status)) {
            JSONObject error = json.getJSONObject("error");
            return new PrismCaptureResult(PrismCaptureResult.Status.REJECTED, operationId, null,
                    new PrismCaptureResult.Rejection(requiredString(error, "code"), requiredString(error, "message")));
        }
        throw new JSONException("Unexpected capture result status.");
    }

    private static boolean matchesEnvelope(JSONObject json, UUID operationId) {
        return Integer.valueOf(1).equals(json.opt("protocolVersion"))
                && operationId.toString().equals(json.opt("operationId"));
    }

    private static String requiredString(JSONObject json, String key) throws JSONException {
        Object value = json.get(key);
        if (!(value instanceof String) || ((String) value).isEmpty()) {
            throw new JSONException("Expected a nonempty string.");
        }
        return (String) value;
    }

    private static JSONObject readJson(Response response) throws IOException, JSONException {
        ResponseBody body = response.body();
        if (body == null) {
            throw new ProtocolException("Prism returned an empty response.");
        }
        InputStream input = body.byteStream();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int count; (count = input.read(buffer)) != -1; ) {
            if (output.size() + count > MAX_RESPONSE_BYTES) {
                throw new ProtocolException("Prism's response exceeds 1 MiB.");
            }
            output.write(buffer, 0, count);
        }
        return new JSONObject(new String(output.toByteArray(), StandardCharsets.UTF_8));
    }

    private static HttpError httpError(Response response) throws IOException {
        try {
            JSONObject json = readJson(response);
            return new HttpError(response.code(), requiredString(json, "code"), requiredString(json, "message"),
                    json.opt("requestId") instanceof String ? (String) json.opt("requestId") : null);
        } catch (JSONException | ProtocolException error) {
            return new HttpError(response.code(), null, "Prism returned HTTP " + response.code() + ".", null);
        }
    }

    public static final class HttpError extends IOException {
        private final int statusCode;
        private final String errorCode;
        private final String requestId;

        private HttpError(int statusCode, String errorCode, String message, String requestId) {
            super(message);
            this.statusCode = statusCode;
            this.errorCode = errorCode;
            this.requestId = requestId;
        }

        public int statusCode() {
            return statusCode;
        }

        public String errorCode() {
            return errorCode;
        }

        public String requestId() {
            return requestId;
        }
    }
}
