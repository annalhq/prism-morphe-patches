package app.prism.integration.twitter.api;

import java.util.UUID;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One logical save. Reuse this request after an uncertain outcome to replay the same operation. */
public final class PrismCaptureRequest {
    private static final Pattern PERMALINK = Pattern.compile(
            "https://x\\.com/(?:[A-Za-z0-9_]{1,15}|i/web)/status/[0-9]{1,25}");

    private final UUID operationId = UUID.randomUUID();
    private final UUID bookmarkId = UUID.randomUUID();
    private final String title;
    private final String permalink;

    public PrismCaptureRequest(String title, String permalink) {
        if (!validTitle(title)) {
            throw new IllegalArgumentException("Prism requires a nonempty title of at most 500 characters.");
        }
        if (permalink == null || !PERMALINK.matcher(permalink).matches()) {
            throw new IllegalArgumentException("Enter a canonical X post permalink.");
        }
        this.title = title;
        this.permalink = permalink;
    }

    private static boolean validTitle(String title) {
        if (title == null) {
            return false;
        }
        boolean hasText = false;
        int characters = 0;
        for (int i = 0; i < title.length(); ) {
            int codePoint = title.codePointAt(i);
            characters++;
            if (codePoint == 0 || (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE)
                    || characters > 500) {
                return false;
            }
            hasText |= codePoint != 0xfeff && !Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint);
            i += Character.charCount(codePoint);
        }
        return hasText;
    }

    public UUID operationId() {
        return operationId;
    }

    public UUID bookmarkId() {
        return bookmarkId;
    }

    String json() throws JSONException {
        JSONObject command = new JSONObject()
                .put("type", "extension.bookmark.create")
                .put("id", bookmarkId.toString())
                .put("kind", "social")
                .put("title", title)
                .put("url", permalink)
                .put("tagIds", new JSONArray());
        return new JSONObject()
                .put("protocolVersion", 1)
                .put("operationId", operationId.toString())
                .put("command", command)
                .toString();
    }
}
