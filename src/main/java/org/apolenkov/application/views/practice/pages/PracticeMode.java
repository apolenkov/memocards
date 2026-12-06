package org.apolenkov.application.views.practice.pages;

import com.vaadin.flow.router.QueryParameters;

/**
 * How the practice screen starts a session, chosen by the query parameter {@code mode} of the route.
 */
public enum PracticeMode {

    /** The ordinary session: not-known cards, shuffled and cut to the default size. */
    DEFAULT,

    /** The due session: cards due for review, then new cards, in the order of the schedule. */
    DUE;

    /** Name of the query parameter that carries the mode. */
    public static final String QUERY_PARAMETER = "mode";

    /** Value of the query parameter that selects {@link #DUE}. */
    public static final String DUE_VALUE = "due";

    /**
     * Chooses the mode from the query parameters of the route.
     *
     * @param parameters the query parameters of the location
     * @return {@link #DUE} when {@code mode=due}; {@link #DEFAULT} otherwise
     */
    public static PracticeMode fromQuery(final QueryParameters parameters) {
        return fromParameter(parameters.getSingleParameter(QUERY_PARAMETER).orElse(null));
    }

    /**
     * Chooses the mode from the value of the query parameter.
     *
     * @param value the value of {@code mode}, may be null or empty
     * @return {@link #DUE} for {@code due}; {@link #DEFAULT} for anything else
     */
    public static PracticeMode fromParameter(final String value) {
        return DUE_VALUE.equals(value) ? DUE : DEFAULT;
    }
}
