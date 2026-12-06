package org.apolenkov.application.service.settings;

import com.vaadin.flow.spring.annotation.VaadinSessionScope;
import java.io.Serializable;
import org.apolenkov.application.model.PracticeDirection;
import org.springframework.stereotype.Service;

/**
 * Holds the practice defaults of one browser session.
 *
 * <p>Default number of cards per session, randomization and practice direction. The bean has the
 * Vaadin session scope, so one user's choice never changes what another user sees. The values live
 * as long as the session: after sign-out they return to the defaults below.</p>
 */
@Service
@VaadinSessionScope
public class PracticeSettingsService implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Default number of cards to include in practice session.
     *
     * <p>Used when no specific count is provided for practice session.
     * Value is clamped to ensure it remains within valid bounds (minimum 1).</p>
     */
    private int defaultCount = 10;

    /**
     * Default setting for randomizing card order in practice sessions.
     *
     * <p>When true, cards are presented in random order during practice.
     * When false, cards are presented in their original order.</p>
     */
    private boolean defaultRandomOrder = true;

    /**
     * Default practice direction for card sessions.
     *
     * <p>Determines whether practice sessions start with front side (question)
     * or back side (answer) of cards by default.</p>
     */
    private PracticeDirection defaultDirection = PracticeDirection.FRONT_TO_BACK;

    /**
     * Gets default number of cards for practice sessions.
     *
     * @return default card count for practice sessions
     */
    public int getDefaultCount() {
        return defaultCount;
    }

    /**
     * Sets default number of cards for practice sessions.
     *
     * <p>Value is automatically clamped to ensure it remains at least 1.
     * Prevents invalid practice session configurations.</p>
     *
     * @param defaultCountValue new default card count (minimum 1)
     */
    public void setDefaultCount(final int defaultCountValue) {
        this.defaultCount = Math.clamp(defaultCountValue, 1, Integer.MAX_VALUE);
    }

    /**
     * Gets default setting for randomizing card order.
     *
     * @return true if cards are randomized by default
     */
    public boolean isDefaultRandomOrder() {
        return defaultRandomOrder;
    }

    /**
     * Sets default setting for randomizing card order.
     *
     * @param defaultRandomOrderValue true to randomize cards by default, false to maintain order
     */
    public void setDefaultRandomOrder(final boolean defaultRandomOrderValue) {
        this.defaultRandomOrder = defaultRandomOrderValue;
    }

    /**
     * Gets default practice direction for card sessions.
     *
     * @return default practice direction
     */
    public PracticeDirection getDefaultDirection() {
        return defaultDirection;
    }

    /**
     * Sets default practice direction for card sessions.
     *
     * @param defaultDirectionValue new default practice direction
     */
    public void setDefaultDirection(final PracticeDirection defaultDirectionValue) {
        this.defaultDirection = defaultDirectionValue;
    }
}
