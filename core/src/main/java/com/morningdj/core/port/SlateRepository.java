package com.morningdj.core.port;

import com.morningdj.core.domain.DailySlate;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Persistence boundary for daily morning slates and the {@code SLATE#LATEST} cold-start pointer.
 */
public interface SlateRepository {

    /**
     * Loads the slate keyed by {@code date}, if present.
     */
    Optional<DailySlate> findByDate(LocalDate date);

    /**
     * Loads the most recently saved playable slate (used when today's slate is absent at wake-up time).
     */
    Optional<DailySlate> findLatestSlate();

    /**
     * Saves a newly generated slate only when no slate exists yet for {@link DailySlate#date()}.
     * Ensures repeated EventBridge triggers do not overwrite already-played user interactions.
     *
     * @return {@code true} if saved, {@code false} if a slate for that date already existed
     */
    boolean saveIfAbsent(DailySlate slate);

    /**
     * Persists updated slot feedback, active slot pointer, or refreshed preview URLs on an existing slate.
     */
    void update(DailySlate slate);
}
