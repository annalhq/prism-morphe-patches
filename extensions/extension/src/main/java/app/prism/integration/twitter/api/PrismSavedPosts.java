package app.prism.integration.twitter.api;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Posts saved in this session, observed by the native Compose icon for each post. */
public final class PrismSavedPosts {
    private static final int MAX_SAVED = 512;
    private static final Set<String> saved = new LinkedHashSet<>();
    /** Filled on tap, before Prism has confirmed them. A failed save clears only these. */
    private static final Set<String> unconfirmed = new HashSet<>();
    private static final Map<String, PostState> states = new HashMap<>();
    private static final ReferenceQueue<Object> released = new ReferenceQueue<>();
    private static long generation;

    private PrismSavedPosts() {}

    public static synchronized Object stateFor(String postId) {
        if (!PrismPostCapture.validPostId(postId)) return null;
        forgetReleasedStates();
        PostState existing = states.get(postId);
        Object value = existing == null ? null : existing.get();
        if (value == null) {
            value = newState(saved.contains(postId));
            states.put(postId, new PostState(postId, value));
        }
        return value;
    }

    public static boolean isSaved(Object state) {
        return state != null && readState(state);
    }

    static synchronized long generation() {
        return generation;
    }

    /** Fills the icon as soon as the user taps. Main thread only. */
    static synchronized void markTapped(String postId) {
        if (!PrismPostCapture.validPostId(postId) || saved.contains(postId)) return;
        unconfirmed.add(postId);
        fill(postId);
    }

    static synchronized void confirm(String postId, long submittedGeneration) {
        if (generation != submittedGeneration) return;
        unconfirmed.remove(postId);
        fill(postId);
    }

    /** Clears the icon after a failed save, unless an earlier save of the post was confirmed. */
    static synchronized void revert(String postId) {
        if (!unconfirmed.remove(postId)) return;
        saved.remove(postId);
        updateState(postId, false);
    }

    private static void fill(String postId) {
        if (!saved.add(postId)) return;
        forgetReleasedStates();
        if (saved.size() > MAX_SAVED) {
            var entries = saved.iterator();
            String oldest = entries.next();
            entries.remove();
            unconfirmed.remove(oldest);
            updateState(oldest, false);
        }
        updateState(postId, true);
    }

    static synchronized void clear() {
        generation++;
        saved.clear();
        unconfirmed.clear();
    }

    static synchronized void refreshStates() {
        forgetReleasedStates();
        for (String postId : states.keySet()) updateState(postId, saved.contains(postId));
    }

    private static void updateState(String postId, boolean saved) {
        PostState reference = states.get(postId);
        Object state = reference == null ? null : reference.get();
        if (state != null) writeState(state, saved);
    }

    private static void forgetReleasedStates() {
        PostState reference;
        while ((reference = (PostState) released.poll()) != null) {
            states.remove(reference.postId, reference);
        }
    }

    // The inline-icon patch binds these methods to NewX's existing Compose runtime.
    private static Object newState(boolean saved) {
        throw new IllegalStateException("NewX snapshot state bridge is unavailable.");
    }

    private static boolean readState(Object state) {
        throw new IllegalStateException("NewX snapshot state bridge is unavailable.");
    }

    private static void writeState(Object state, boolean saved) {
        throw new IllegalStateException("NewX snapshot state bridge is unavailable.");
    }

    private static final class PostState extends WeakReference<Object> {
        final String postId;

        PostState(String postId, Object state) {
            super(state, released);
            this.postId = postId;
        }
    }
}
