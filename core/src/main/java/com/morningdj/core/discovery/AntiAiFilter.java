package com.morningdj.core.discovery;

import com.morningdj.core.domain.PreviewReference;
import com.morningdj.core.domain.TrackCandidate;
import com.morningdj.core.port.MusicDiscoveryProvider.DiscoveryCandidate;
import com.morningdj.core.port.PreviewResolver;

import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Anti-AI-generated song and playback-readiness verification gate.
 * Accepts a discovered candidate only if it avoids AI-slop signatures, meets human listener thresholds,
 * resolves an official HTTPS 30-second preview, and optionally verifies an independent release record.
 */
public final class AntiAiFilter {

    /**
     * Default minimum Last.fm unique human listeners required to trust organic track legitimacy.
     */
    public static final long DEFAULT_MIN_LISTENERS = 1_000L;

    /**
     * Word-bounded AI-slop detection pattern (avoids false positives on unrelated words like "Studio" or "Main").
     */
    private static final Pattern AI_SLOP_PATTERN = Pattern.compile(
            "(?i)(?:\\bai[- ]?(?:generated|cover|song|music|artist|version)\\b|\\b(?:suno|udio|boomy|aiva)\\b|made\\s+with\\s+ai|prompted\\s+by)"
    );

    private final PreviewResolver previewResolver;
    private final ReleaseVerifier releaseVerifier;
    private final long minListeners;
    private final boolean requireReleaseVerification;

    /**
     * Creates a strict production filter requiring verified official preview, {@link #DEFAULT_MIN_LISTENERS},
     * and release catalog verification.
     */
    public AntiAiFilter(PreviewResolver previewResolver, ReleaseVerifier releaseVerifier) {
        this(previewResolver, releaseVerifier, DEFAULT_MIN_LISTENERS, true);
    }

    /**
     * Creates a configurable verification filter.
     */
    public AntiAiFilter(
            PreviewResolver previewResolver,
            ReleaseVerifier releaseVerifier,
            long minListeners,
            boolean requireReleaseVerification
    ) {
        this.previewResolver = Objects.requireNonNull(previewResolver, "previewResolver must not be null");
        this.releaseVerifier = Objects.requireNonNull(releaseVerifier, "releaseVerifier must not be null");
        if (minListeners < 0) {
            throw new IllegalArgumentException("minListeners must be >= 0");
        }
        this.minListeners = minListeners;
        this.requireReleaseVerification = requireReleaseVerification;
    }

    /**
     * Evaluates a discovered candidate and promotes it to a playable {@link TrackCandidate}
     * if and only if all anti-AI and preview verification gates pass.
     */
    public Optional<TrackCandidate> verifyAndBuild(DiscoveryCandidate candidate) {
        if (candidate == null || containsAiSlopSignal(candidate)) {
            return Optional.empty();
        }
        if (candidate.listenerCount() < minListeners) {
            return Optional.empty();
        }

        Optional<PreviewReference> preview = previewResolver.resolvePreview(candidate.artist(), candidate.title());
        if (preview.isEmpty()) {
            return Optional.empty();
        }

        if (requireReleaseVerification && !releaseVerifier.hasVerifiedRelease(candidate.artist(), candidate.title())) {
            return Optional.empty();
        }

        return Optional.of(TrackCandidate.of(
                candidate.title(),
                candidate.artist(),
                candidate.album(),
                candidate.genreCluster(),
                candidate.reasonSummary(),
                preview.get(),
                null
        ));
    }

    /**
     * Inspects candidate metadata for known AI music generator brands or AI-generated labels.
     */
    public static boolean containsAiSlopSignal(DiscoveryCandidate candidate) {
        return matchesAiPattern(candidate.title())
                || matchesAiPattern(candidate.artist())
                || matchesAiPattern(candidate.album())
                || matchesAiPattern(candidate.genreCluster())
                || matchesAiPattern(candidate.reasonSummary());
    }

    private static boolean matchesAiPattern(String field) {
        return field != null && !field.isBlank() && AI_SLOP_PATTERN.matcher(field).find();
    }
}
