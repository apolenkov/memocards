package org.apolenkov.application.views.deck.components.grid;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.shared.Registration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.apolenkov.application.domain.constants.BusinessConstants;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.domain.usecase.StatsUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.FilterOption;
import org.springframework.data.domain.PageRequest;

/**
 * Component for displaying cards with explicit pagination controls.
 * Uses page-based loading to efficiently handle large collections (500+ cards).
 * Each card is rendered as a card with front text, example, status, and actions.
 */
public final class DeckCardList extends VerticalLayout {

    // Dependencies
    private final transient StatsUseCase statsUseCase;
    private final transient CardUseCase cardUseCase;

    // Configuration
    private final int pageSize;

    // Refresh debouncing to prevent triple refresh
    private final AtomicBoolean refreshPending = new AtomicBoolean(false);
    private transient Registration refreshTimer;

    // UI Components
    private Div cardsContainer;
    private Span topPaginationInfo;
    private Span bottomPaginationInfo;
    private DeckPaginationBar topPagination;
    private DeckPaginationBar bottomPagination;

    // Callbacks (stored for rendering)
    private transient Consumer<Card> editCardCallback;
    private transient Consumer<Card> deleteCardCallback;
    private transient Consumer<Card> toggleKnownCallback;

    // State
    private transient Long currentDeckId;
    private transient CardFilter currentFilter;
    private int currentPage = 0;
    private int totalPages = 0;
    private long totalItems = 0;

    // Lifecycle
    private boolean hasBeenInitialized = false;

    /**
     * Creates a new DeckCardList component with lazy loading.
     *
     * @param statsUseCaseParam service for statistics tracking
     * @param cardUseCaseParam use case for card operations
     * @param pageSizeParam number of items per page
     */
    public DeckCardList(
            final StatsUseCase statsUseCaseParam, final CardUseCase cardUseCaseParam, final int pageSizeParam) {
        this.statsUseCase = statsUseCaseParam;
        this.cardUseCase = cardUseCaseParam;
        this.pageSize = pageSizeParam;
        this.currentFilter = new CardFilter(null, FilterOption.UNKNOWN_ONLY);

        setWidthFull();
        setPadding(false);
        setSpacing(true);
        addClassName("deck-card-list");
    }

    /**
     * Initializes the component when attached to the UI.
     * Creates card container with explicit pagination controls.
     *
     * @param attachEvent the attachment event
     */
    @Override
    protected void onAttach(final AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        if (!hasBeenInitialized) {
            hasBeenInitialized = true;
            initializeLayout();

            // Load data if deck ID was set before initialization
            if (currentDeckId != null) {
                loadCurrentPage();
            }
        }
    }

    /**
     * Initializes the layout with pagination controls and cards container.
     */
    private void initializeLayout() {
        // Top pagination info
        topPaginationInfo = new Span();
        topPaginationInfo.addClassName("deck-pagination-info");

        // Top pagination controls
        topPagination = new DeckPaginationBar(this::goToPreviousPage, this::goToNextPage);
        topPagination.addClassName("deck-pagination-top");

        // Cards container
        cardsContainer = new Div();
        cardsContainer.addClassName("deck-card-list");
        cardsContainer.setWidthFull();

        // Bottom pagination controls
        bottomPagination = new DeckPaginationBar(this::goToPreviousPage, this::goToNextPage);
        bottomPagination.addClassName("deck-pagination-bottom");

        // Bottom pagination info
        bottomPaginationInfo = new Span();
        bottomPaginationInfo.addClassName("deck-pagination-info");

        // Add all components
        add(topPaginationInfo, topPagination, cardsContainer, bottomPagination, bottomPaginationInfo);

        // Data will be loaded in onAttach() if deckId is set
        // OR when setCurrentDeckId() is called
    }

    /**
     * Navigates to the previous page.
     */
    private void goToPreviousPage() {
        if (currentPage > 0) {
            currentPage--;
            loadCurrentPage();
        }
    }

    /**
     * Navigates to the next page.
     */
    private void goToNextPage() {
        if (currentPage < totalPages - 1) {
            currentPage++;
            loadCurrentPage();
        }
    }

    /**
     * Sets the current deck ID and loads first page.
     *
     * @param deckId the deck ID
     */
    public void setCurrentDeckId(final Long deckId) {
        this.currentDeckId = deckId;
        this.currentPage = 0;
        // Load data if container is already initialized
        if (cardsContainer != null) {
            loadCurrentPage();
        }
        // If cardsContainer is null, onAttach will call loadCurrentPage later
    }

    /**
     * Loads the current page of cards from the database.
     * If current page is empty but items exist, automatically navigates to the last valid page.
     */
    private void loadCurrentPage() {
        if (currentDeckId == null || cardsContainer == null) {
            return;
        }

        // Calculate total items and pages based on current filter
        calculatePagination();

        // Load cards for current page
        PageRequest pageRequest = PageRequest.of(currentPage, pageSize);
        List<Card> cards = loadCardsForPage(pageRequest);

        // If current page is empty but we have items (page became empty after deletion),
        // fall back to last valid page
        // Note: This should rarely happen since updateFilter() resets to page 0
        if (cards.isEmpty() && totalItems > 0 && currentPage > 0) {
            currentPage = Math.max(0, totalPages - 1);
            calculatePagination();
            pageRequest = PageRequest.of(currentPage, pageSize);
            cards = loadCardsForPage(pageRequest);
        }

        // Load known card IDs once for all cards (prevents N+50 cache hits)
        // currentDeckId is null-checked at the top of this method, so no second check here
        final Set<Long> knownCardIds = statsUseCase.getKnownCardIds(currentDeckId);

        // Clear existing cards and render mnew ones
        cardsContainer.removeAll();
        final DeckCardItemFactory cardFactory = new DeckCardItemFactory(
                this::getTranslation,
                card -> accept(editCardCallback, card),
                card -> accept(toggleKnownCallback, card),
                card -> accept(deleteCardCallback, card));
        cards.forEach(card -> cardsContainer.add(cardFactory.create(card, knownCardIds)));

        // Update pagination info
        updatePaginationInfo();
    }

    /**
     * Calculates total items and pages based on current filter.
     * Handles combinations of search query and known/unknown status.
     */
    private void calculatePagination() {
        final boolean hasSearch = currentFilter != null
                && currentFilter.searchQuery() != null
                && !currentFilter.searchQuery().isBlank();

        final FilterOption filterOption = currentFilter != null ? currentFilter.filterOption() : FilterOption.ALL;

        // ✅ Use dynamic SQL query builder - ONE method handles ALL combinations!
        final String searchQuery = hasSearch ? currentFilter.searchQuery() : null;
        totalItems = cardUseCase.countCardsWithFilter(currentDeckId, searchQuery, filterOption);

        totalPages = (int) Math.ceil((double) totalItems / pageSize);

        // Ensure current page is valid
        if (currentPage >= totalPages && totalPages > 0) {
            currentPage = totalPages - 1;
        }
        if (currentPage < 0) {
            currentPage = 0;
        }
    }

    /**
     * Loads cards for the specified page with current filter applied.
     * Handles combinations of search query and known/unknown status filtering.
     *
     * @param pageRequest the page request
     * @return list of cards matching current filter
     */
    private List<Card> loadCardsForPage(final PageRequest pageRequest) {
        final boolean hasSearch = currentFilter != null
                && currentFilter.searchQuery() != null
                && !currentFilter.searchQuery().isBlank();

        final FilterOption filterOption = currentFilter != null ? currentFilter.filterOption() : FilterOption.ALL;

        // ✅ Use dynamic SQL query builder - ONE method handles ALL combinations!
        final String searchQuery = hasSearch ? currentFilter.searchQuery() : null;
        return cardUseCase.getCardsWithFilter(currentDeckId, searchQuery, filterOption, pageRequest);
    }

    /**
     * Gets contextual empty message based on current filter and search state.
     * Provides helpful guidance to users about why no items are shown.
     *
     * @return localized message explaining the empty state
     */
    private String getContextualEmptyMessage() {
        // Check if there's an active search query
        final boolean hasSearch = currentFilter != null
                && currentFilter.searchQuery() != null
                && !currentFilter.searchQuery().isBlank();

        // If searching, show generic "no results" message
        if (hasSearch) {
            return getTranslation("deck.pagination.no-items");
        }

        // Check if deck is completely empty (no cards at all)
        final long totalCardsInDeck = cardUseCase.countByDeckId(currentDeckId);
        if (totalCardsInDeck == 0) {
            return getTranslation("deck.pagination.no-items.all");
        }

        // Deck has cards, but filter hides them all
        final FilterOption filterOption = currentFilter != null ? currentFilter.filterOption() : FilterOption.ALL;
        return switch (filterOption) {
            case ALL -> getTranslation("deck.pagination.no-items"); // Should not happen if deck has cards
            case KNOWN_ONLY -> getTranslation("deck.pagination.no-items.known");
            case UNKNOWN_ONLY -> getTranslation("deck.pagination.no-items.unknown");
        };
    }

    /**
     * Updates pagination info displays.
     * Critical logic for avoiding duplicate messages:
     * - No items: Show message ONLY at top (prevents duplicate visible text)
     * - One page: Hide all messages (items visible, no explanation needed)
     * - Multiple pages: Show pagination at top AND bottom (for navigation convenience)
     */
    private void updatePaginationInfo() {
        // Case 1: No items after filtering
        if (totalItems == 0) {
            final String noItemsText = getContextualEmptyMessage();

            // ✅ Show message ONLY at top (prevents duplicate visible text)
            topPaginationInfo.setText(noItemsText);
            topPaginationInfo.setVisible(true);

            // ✅ Hide bottom message (no need to show same message twice)
            bottomPaginationInfo.setText("");
            bottomPaginationInfo.setVisible(false);

            // Hide pagination controls when no items
            hidePaginationControls();
            return;
        }

        // Case 2: Items exist but all fit on one page (no pagination needed)
        if (totalPages <= BusinessConstants.SINGLE_PAGE_THRESHOLD) {
            // Clear pagination info text - items are visible, no explanation needed
            topPaginationInfo.setText("");
            bottomPaginationInfo.setText("");
            topPaginationInfo.setVisible(false);
            bottomPaginationInfo.setVisible(false);

            // Hide pagination controls
            hidePaginationControls();
            return;
        }

        // Case 3: Multiple pages - show pagination controls and info
        showPaginationControls();

        // Show pagination info at top AND bottom for navigation convenience
        topPaginationInfo.setVisible(true);
        bottomPaginationInfo.setVisible(true);

        final int startItem = currentPage * pageSize + 1;
        final int endItem = Math.min((currentPage + 1) * pageSize, (int) totalItems);

        // Use mobile-friendly text for all screens (CSS will handle responsive display)
        final String paginationText = getTranslation(
                "deck.pagination.info.mobile",
                startItem,
                endItem,
                totalItems,
                currentPage + 1,
                Math.max(1, totalPages));

        topPaginationInfo.setText(paginationText);
        bottomPaginationInfo.setText(paginationText);

        // Add data attribute for mobile CSS to show only page numbers
        final String pageInfoText = (currentPage + 1) + " / " + Math.max(1, totalPages);
        topPaginationInfo.getElement().setAttribute("data-page-info", pageInfoText);
        bottomPaginationInfo.getElement().setAttribute("data-page-info", pageInfoText);
    }

    /**
     * Hides pagination controls when no items are available.
     */
    private void hidePaginationControls() {
        topPagination.setVisible(false);
        bottomPagination.setVisible(false);
    }

    /**
     * Shows pagination controls with the current button states and page number.
     */
    private void showPaginationControls() {
        final String pageInfoText = (currentPage + 1) + " / " + Math.max(1, totalPages);
        for (final DeckPaginationBar bar : List.of(topPagination, bottomPagination)) {
            bar.setVisible(true);
            bar.update(currentPage > 0, currentPage < totalPages - 1, pageInfoText);
        }
    }

    /**
     * Sets the edit card callback.
     *
     * @param callback the callback to execute when editing a card
     */
    public void setEditCardCallback(final Consumer<Card> callback) {
        this.editCardCallback = callback;
    }

    /**
     * Sets the delete card callback.
     *
     * @param callback the callback to execute when deleting a card
     */
    public void setDeleteCardCallback(final Consumer<Card> callback) {
        this.deleteCardCallback = callback;
    }

    /**
     * Sets the toggle known callback.
     *
     * @param callback the callback to execute when toggling known status
     */
    public void setToggleKnownCallback(final Consumer<Card> callback) {
        this.toggleKnownCallback = callback;
    }

    /**
     * Updates the filter and reloads from first page.
     * Resets to page 0 to avoid edge cases where current page becomes invalid after filtering.
     *
     * @param searchQuery search query (can be null or empty)
     * @param filterOption filter option for known/unknown status
     */
    public void updateFilter(final String searchQuery, final FilterOption filterOption) {
        this.currentFilter = new CardFilter(searchQuery, filterOption);
        // Reset to first page to avoid retry loop when filter reduces total items
        this.currentPage = 0;
        loadCurrentPage();
    }

    private static void accept(final Consumer<Card> callback, final Card card) {
        if (callback != null) {
            callback.accept(card);
        }
    }

    /**
     * Refreshes the current page to reload all visible items.
     * Call this after status changes (known/unknown toggle).
     * Preserves current page position.
     *
     * <p>Uses UI.access() for immediate server push updates to ensure user sees changes instantly.
     * AtomicBoolean flag prevents multiple redundant refreshes during rapid interactions.
     * This pattern ensures thread-safe UI updates and immediate feedback in Practice Mode.
     *
     * <p>Pattern: AtomicBoolean flag + UI.access() for server push
     * Reference: Vaadin Flow Server Push documentation
     *
     * @see <a href="https://vaadin.com/docs/latest/flow/advanced/server-push">Vaadin Server Push</a>
     */
    public void refreshStatusForCards() {
        // Skip if not initialized yet
        if (cardsContainer == null) {
            return;
        }

        if (refreshPending.compareAndSet(false, true)) {
            // Cancel previous timer if exists
            if (refreshTimer != null) {
                refreshTimer.remove();
            }

            // Use UI.access() for immediate push updates (thread-safe)
            // This ensures UI updates happen immediately, not on next client request
            getElement()
                    .getNode()
                    .runWhenAttached(ui -> ui.access(() -> {
                        if (refreshPending.compareAndSet(true, false)) {
                            loadCurrentPage();
                            // No need for ui.push() - @Push annotation enables automatic push mode
                        }
                    }));
        }
    }

    /**
     * Refreshes the data and resets to first page.
     * Call this after adding or removing cards to ensure proper pagination.
     * Resets to page 0 to show newly added cards.
     * Uses UI.access() for immediate server push updates.
     */
    public void refreshDataAndResetPage() {
        // Skip if not initialized yet
        if (cardsContainer == null) {
            return;
        }

        if (refreshPending.compareAndSet(false, true)) {
            // Cancel previous timer if exists
            if (refreshTimer != null) {
                refreshTimer.remove();
            }

            // Use UI.access() for immediate push updates (thread-safe)
            getElement()
                    .getNode()
                    .runWhenAttached(ui -> ui.access(() -> {
                        if (refreshPending.compareAndSet(true, false)) {
                            // Reset to first page to show newly added cards
                            currentPage = 0;
                            loadCurrentPage();
                        }
                    }));
        }
    }

    @Override
    protected void onDetach(final DetachEvent detachEvent) {
        super.onDetach(detachEvent);
        // Cancel pending timer to prevent memory leak
        if (refreshTimer != null) {
            refreshTimer.remove();
            refreshTimer = null;
        }
    }
}
