package org.apolenkov.application.views.practice.pages;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.Composite;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.BeforeEvent;
import com.vaadin.flow.router.HasDynamicTitle;
import com.vaadin.flow.router.HasUrlParameter;
import com.vaadin.flow.router.Route;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.security.RolesAllowed;
import java.util.List;
import java.util.Optional;
import org.apolenkov.application.config.constants.RouteConstants;
import org.apolenkov.application.config.security.SecurityConstants;
import org.apolenkov.application.domain.dto.SessionStatsDto;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.model.PracticeDirection;
import org.apolenkov.application.service.practice.DueSessionService;
import org.apolenkov.application.service.practice.PracticeSession;
import org.apolenkov.application.service.practice.PracticeSessionManager;
import org.apolenkov.application.service.practice.PracticeSessionService;
import org.apolenkov.application.views.core.exception.EntityNotFoundException;
import org.apolenkov.application.views.core.layout.PublicLayout;
import org.apolenkov.application.views.practice.components.PracticeActions;
import org.apolenkov.application.views.practice.components.PracticeCard;
import org.apolenkov.application.views.practice.components.PracticeCompletion;
import org.apolenkov.application.views.practice.components.PracticeCongratulations;
import org.apolenkov.application.views.practice.components.PracticeDisplay;
import org.apolenkov.application.views.practice.components.PracticeUIStateManager;
import org.apolenkov.application.views.practice.constants.PracticeConstants;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;

/**
 * Interactive card practice session view.
 * Provides a complete practice interface for studying cards with
 * configurable settings, progress tracking, and session statistics.
 */
@Route(value = RouteConstants.PRACTICE_ROUTE, layout = PublicLayout.class)
@RolesAllowed(SecurityConstants.ROLE_USER)
public class PracticeView extends Composite<VerticalLayout> implements HasUrlParameter<String>, HasDynamicTitle {

    private static final Logger LOGGER = LoggerFactory.getLogger(PracticeView.class);

    // Dependencies
    private final transient PracticeSessionService sessionService;
    private final transient PracticeSessionManager sessionManager;
    private final transient PracticeUIStateManager uiStateManager;
    private final transient DueSessionService dueSessionService;
    private final transient ApplicationContext applicationContext;

    // Data
    private transient Deck currentDeck;
    private transient PracticeSession session;
    private transient PracticeDirection sessionDirection;
    private transient SessionStatsDto pendingSave;
    private boolean congratulationsAfterSave;
    private PracticeMode practiceMode = PracticeMode.DEFAULT;

    // UI Components
    private PracticeDisplay practiceDisplay;
    private PracticeCard practiceCard;
    private PracticeActions practiceActions;
    private PracticeCongratulations practiceCongratulations;
    private VerticalLayout saveFailure;
    private Button retrySave;

    // Reactive updates
    private final transient ProgressChangeWatcher progressWatcher = new ProgressChangeWatcher();

    /**
     * Creates a new PracticeView with required dependencies.
     *
     * @param sessionServiceParam service for session preparation and configuration
     * @param sessionManagerParam manager for active session operations
     * @param uiStateManagerParam manager for UI state management
     * @param dueSessionServiceParam builder of the due session
     * @param applicationContextParam Spring context for event subscription
     */
    public PracticeView(
            final PracticeSessionService sessionServiceParam,
            final PracticeSessionManager sessionManagerParam,
            final PracticeUIStateManager uiStateManagerParam,
            final DueSessionService dueSessionServiceParam,
            final ApplicationContext applicationContextParam) {
        this.sessionService = sessionServiceParam;
        this.sessionManager = sessionManagerParam;
        this.uiStateManager = uiStateManagerParam;
        this.dueSessionService = dueSessionServiceParam;
        this.applicationContext = applicationContextParam;
    }

    /**
     * Initializes the view components after dependency injection is complete.
     * This method is called after the constructor and ensures that all
     * dependencies are properly injected before UI initialization.
     */
    @PostConstruct
    private void init() {
        // Main layout setup
        getContent().setWidthFull();
        getContent().setPadding(true);
        getContent().setSpacing(true);
        getContent().setAlignItems(FlexComponent.Alignment.CENTER);

        // Content container
        final VerticalLayout contentContainer = new VerticalLayout();
        contentContainer.setSpacing(true);
        contentContainer.setWidthFull();
        contentContainer.addClassName(PracticeConstants.CONTAINER_MD_CLASS);
        contentContainer.setAlignItems(FlexComponent.Alignment.CENTER);

        // Page section
        final VerticalLayout pageSection = new VerticalLayout();
        pageSection.setSpacing(true);
        pageSection.setPadding(true);
        pageSection.setWidthFull();
        pageSection.addClassName(PracticeConstants.PRACTICE_VIEW_SECTION_CLASS);
        pageSection.addClassName(PracticeConstants.SURFACE_PANEL_CLASS);
        pageSection.addClassName(PracticeConstants.CONTAINER_MD_CLASS);

        // Initialize components
        initializeComponents();
        pageSection.add(practiceDisplay, practiceCard, practiceActions, practiceCongratulations, saveFailure);
        setupActionHandlers();

        contentContainer.add(pageSection);
        getContent().add(contentContainer);
    }

    /**
     * Initializes all practice components.
     */
    private void initializeComponents() {
        practiceDisplay = new PracticeDisplay();
        practiceCard = new PracticeCard();
        practiceActions = new PracticeActions();
        practiceCongratulations = new PracticeCongratulations("", () -> {});
        final Span message = new Span(getTranslation("practice.saveFailed"));
        message.getElement().setAttribute("role", "alert");
        retrySave = new Button(getTranslation("practice.retrySave"), event -> savePendingAnswers());
        saveFailure = new VerticalLayout(message, retrySave);
        saveFailure.setPadding(false);
        saveFailure.setAlignItems(FlexComponent.Alignment.CENTER);
        saveFailure.setVisible(false);

        // Initially hide congratulations component
        practiceCongratulations.setVisible(false);

        // Load practice direction from user settings
        sessionDirection = sessionService.defaultDirection();
    }

    /**
     * Sets up action component handlers.
     */
    private void setupActionHandlers() {
        practiceDisplay.setBackButtonHandler(this::handleBackToDeck);
        practiceActions.setShowAnswerHandler(this::showAnswer);
        practiceActions.setKnowHandler(() -> markLabeled(PracticeConstants.KNOW_LABEL));
        practiceActions.setHardHandler(() -> markLabeled(PracticeConstants.HARD_LABEL));
    }

    /**
     * Handles back navigation to the deck view.
     * Resets the current session and navigates to the deck.
     */
    private void handleBackToDeck() {
        if (currentDeck != null && retrySave.isEnabled()) {
            // Leaving explicitly discards any answers whose save failed.
            pendingSave = null;
            saveFailure.setVisible(false);
            session = null;

            // Navigate to deck
            NavigationHelper.navigateToDeck(currentDeck.getId());
        }
    }

    /**
     * Sets the deck ID parameter from the URL and initializes practice session.
     *
     * @param event the navigation event containing URL parameters
     * @param parameter the deck ID as a string from the URL
     */
    @Override
    public void setParameter(final BeforeEvent event, final String parameter) {
        try {
            final long deckId = Long.parseLong(parameter);
            LOGGER.debug("Initializing practice session for deck ID: {}", deckId);

            practiceMode = PracticeMode.fromQuery(event.getLocation().getQueryParameters());

            loadDeck(deckId);
            if (currentDeck != null) {
                LOGGER.debug("Starting {} practice session for deck {}", practiceMode, currentDeck.getId());
                if (practiceMode == PracticeMode.DUE) {
                    startDuePractice();
                } else {
                    startDefaultPractice();
                }
            }
        } catch (NumberFormatException e) {
            LOGGER.error("Invalid deck ID format in practice route");
            // A label instead of the URL text: the error handler logs the entity id
            throw new EntityNotFoundException(
                    "invalid-deck-id",
                    RouteConstants.DECKS_ROUTE,
                    getTranslation(PracticeConstants.PRACTICE_INVALID_ID_KEY));
        }
    }

    /**
     * Registers all practice components with the UI state manager.
     * This ensures proper lifecycle management and state control.
     */
    private void registerComponentsWithStateManager() {
        uiStateManager.registerComponents(practiceActions, practiceCard, practiceDisplay, practiceCongratulations);
    }

    /**
     * Resets UI components to their default visible state.
     * This ensures proper state when returning to practice after adding cards.
     * Uses @UIScope state manager for proper lifecycle management.
     */
    private void resetUIState() {
        registerComponentsWithStateManager();
        uiStateManager.resetToPracticeState();

        LOGGER.debug("UI state reset for practice view");
    }

    /**
     * Starts default practice session.
     * Optimized to avoid redundant database queries by reusing fetched cards.
     */
    private void startDefaultPractice() {
        // Reset UI state first to ensure clean state
        resetUIState();

        // Fetch not-known cards once
        final List<Card> notKnownCards = sessionService.getNotKnownCards(currentDeck.getId());
        if (notKnownCards.isEmpty()) {
            showAllKnownDialogAndRedirect();
            return;
        }

        // Use preloaded cards to avoid redundant SQL query and ensure consistency
        final int defaultCount = sessionService.resolveDefaultCount(notKnownCards);
        final boolean random = sessionService.isRandom();
        session = sessionService.startSessionWithCards(currentDeck.getId(), notKnownCards, defaultCount, random);
        showCurrentCard();
    }

    /**
     * Starts the due session: the cards that are due, then the new cards allowed for today.
     * The known flag does not matter here; with nothing to practice a message replaces the practice panels.
     */
    private void startDuePractice() {
        resetUIState();

        final List<Card> dueCards = dueSessionService.prepareDueCards(currentDeck.getId());
        if (dueCards.isEmpty()) {
            session = null;
            registerComponentsWithStateManager();
            practiceCongratulations.showNothingDue(
                    currentDeck.getTitle(), () -> NavigationHelper.navigateToDeck(currentDeck.getId()));
            uiStateManager.setToCongratulationsState();
            return;
        }

        session = sessionService.startSessionWithCards(currentDeck.getId(), dueCards, dueCards.size(), false);
        showCurrentCard();
    }

    /**
     * Shows congratulations component when all cards are already studied.
     * Uses @UIScope state manager for proper UI state management.
     */
    private void showAllKnownDialogAndRedirect() {
        registerComponentsWithStateManager();

        if (practiceCongratulations != null) {
            practiceCongratulations.updateContent(
                    currentDeck.getTitle(), () -> NavigationHelper.navigateToDeck(currentDeck.getId()));
        }

        uiStateManager.setToCongratulationsState();

        LOGGER.debug("All cards known for deck {}, showing congratulations component", currentDeck.getId());
    }

    /**
     * Loads the deck by ID.
     *
     * @param deckId the deck ID to load
     */
    private void loadDeck(final long deckId) {
        final Optional<Deck> deckOpt = sessionService.loadDeck(deckId);
        if (deckOpt.isPresent()) {
            currentDeck = deckOpt.get();
            practiceDisplay.setDeckTitle(getTranslation(PracticeConstants.PRACTICE_TITLE_KEY, currentDeck.getTitle()));
            LOGGER.debug("Deck loaded: id={}", currentDeck.getId());
        } else {
            LOGGER.warn("Deck not found for ID: {}", deckId);
            throw new EntityNotFoundException(
                    String.valueOf(deckId),
                    RouteConstants.DECKS_ROUTE,
                    getTranslation(PracticeConstants.DECK_NOT_FOUND_KEY));
        }
    }

    /**
     * Shows the current card in question state.
     */
    private void showCurrentCard() {
        if (session == null || sessionManager.isComplete(session)) {
            return;
        }

        updateProgress();
        final Card currentCard = sessionManager.currentCard(session);
        session = sessionManager.startQuestion(session);

        practiceCard.displayQuestionCard(currentCard, sessionDirection);
        practiceActions.showQuestionState();
    }

    /**
     * Shows the answer for the current card.
     */
    private void showAnswer() {
        if (session == null || sessionManager.isComplete(session)) {
            return;
        }

        final Card currentCard = sessionManager.currentCard(session);
        session = sessionManager.reveal(session);

        practiceCard.displayAnswerCard(currentCard, sessionDirection);
        practiceActions.showAnswerState();
    }

    /**
     * Marks the current card with the specified label.
     *
     * @param label the label to apply (know or hard)
     */
    private void markLabeled(final String label) {
        if (session == null || pendingSave != null || !session.isShowingAnswer()) {
            return;
        }

        session = processCardLabel(label);
        updateProgress();
        practiceActions.hideActionButtons();
        nextCard();

        if (sessionManager.isComplete(session)) {
            handlePracticeComplete();
        }
    }

    /**
     * Processes the card label.
     *
     * @param label the label to process
     * @return updated session
     */
    private PracticeSession processCardLabel(final String label) {
        if (PracticeConstants.KNOW_LABEL.equals(label)) {
            return sessionManager.markKnow(session);
        } else {
            return sessionManager.markHard(session);
        }
    }

    /**
     * Moves to the next card or completes the session.
     */
    private void nextCard() {
        if (sessionManager.isComplete(session)) {
            return;
        }
        showCurrentCard();
    }

    /**
     * Updates the progress display.
     */
    private void updateProgress() {
        if (session == null || session.getCards() == null || session.getCards().isEmpty()) {
            return;
        }
        final PracticeSessionManager.Progress progress = sessionManager.progress(session);
        practiceDisplay.updateProgress(progress);
    }

    /**
     * Handles practice session completion.
     */
    private void handlePracticeComplete() {
        LOGGER.debug("Completing practice session for deck {}", currentDeck.getId());

        prepareSave(false);
    }

    private void prepareSave(final boolean congratulations) {
        congratulationsAfterSave = congratulations;
        pendingSave = sessionManager.completionStats(session);
        practiceActions.hideActionButtons();
        savePendingAnswers();
    }

    private void savePendingAnswers() {
        if (pendingSave == null || !retrySave.isEnabled()) {
            return;
        }
        retrySave.setEnabled(false);
        practiceDisplay.setBackEnabled(false);
        try {
            sessionService.recordSession(pendingSave);
        } catch (DataAccessException | TransactionException failure) {
            LOGGER.warn("Could not save practice answers: {}", failure.getClass().getSimpleName());
            saveFailure.setVisible(true);
            return;
        } finally {
            retrySave.setEnabled(true);
            practiceDisplay.setBackEnabled(true);
        }
        pendingSave = null;
        saveFailure.setVisible(false);
        if (congratulationsAfterSave) {
            showAllKnownDialogAndRedirect();
        } else {
            new PracticeCompletion(sessionService, practiceCard, practiceActions)
                    .show(currentDeck, session, this::handleRepeatPractice);
        }
        session = null;
    }

    /**
     * Handles repeat practice with new session.
     *
     * @param failedCards list of failed cards to practice
     */
    private void handleRepeatPractice(final List<Card> failedCards) {
        // Reset UI state for repeat practice
        resetUIState();
        practiceActions.resetToPracticeButtons();
        session = sessionService.startRepeatSession(currentDeck.getId(), failedCards);
        showCurrentCard();
    }

    /**
     * Subscribes to progress change events when view is attached.
     * Enables reactive UI updates when user marks all cards as known.
     *
     * @param attachEvent the attach event
     */
    @Override
    protected void onAttach(final AttachEvent attachEvent) {
        super.onAttach(attachEvent);

        progressWatcher.attach(
                applicationContext,
                attachEvent.getUI(),
                () -> currentDeck == null ? -1L : currentDeck.getId(),
                this::checkIfAllKnownAndShowCongratulations);
    }

    /**
     * Unsubscribes from progress change events when view is detached.
     * Prevents memory leaks by cleaning up event listeners.
     *
     * @param detachEvent the detach event
     */
    @Override
    protected void onDetach(final DetachEvent detachEvent) {
        super.onDetach(detachEvent);

        progressWatcher.detach();
    }

    /**
     * Checks if all cards in current deck are known and shows congratulations if true.
     * Called reactively when ProgressChangedEvent is received.
     * Uses session service to check current deck state.
     */
    private void checkIfAllKnownAndShowCongratulations() {
        // A due session takes its cards from the schedule, not from the known flag
        if (currentDeck == null || practiceMode == PracticeMode.DUE || pendingSave != null) {
            return;
        }

        // Check if all cards are now known
        final List<Card> notKnownCards = sessionService.getNotKnownCards(currentDeck.getId());

        if (notKnownCards.isEmpty() && session != null) {
            LOGGER.debug(
                    "All cards now known for deck {}, showing congratulations (reactive update)", currentDeck.getId());

            if (!sessionManager.isComplete(session) && session.getTotalViewed() > 0) {
                prepareSave(true);
                return;
            }
            showAllKnownDialogAndRedirect();
            session = null;
        }
    }

    /**
     * Gets the page title for the practice view.
     *
     * @return the localized practice title
     */
    @Override
    public String getPageTitle() {
        return getTranslation(PracticeConstants.PRACTICE_TITLE_KEY);
    }
}
