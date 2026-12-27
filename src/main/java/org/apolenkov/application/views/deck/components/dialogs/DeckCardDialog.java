package org.apolenkov.application.views.deck.components.dialogs;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import java.util.function.Consumer;
import org.apolenkov.application.domain.usecase.CardUseCase;
import org.apolenkov.application.model.Card;
import org.apolenkov.application.model.Deck;
import org.apolenkov.application.views.deck.constants.DeckConstants;
import org.apolenkov.application.views.shared.utils.ButtonHelper;
import org.apolenkov.application.views.shared.utils.DialogHelper;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.apolenkov.application.views.shared.utils.ValidationHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dialog component for creating and editing cards.
 * Handles form validation, data binding, and user interactions.
 *
 * <p>Features:
 * <ul>
 *   <li>Form validation with BeanValidationBinder</li>
 *   <li>Support for both create and edit modes</li>
 *   <li>Callback-based communication with parent components</li>
 *   <li>Proper cleanup of event listeners</li>
 * </ul>
 */
public final class DeckCardDialog extends Dialog {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeckCardDialog.class);

    // Dependencies
    private final transient CardUseCase cardUseCase;
    private final transient Deck currentDeck;

    // Callbacks
    private final transient Consumer<Card> onCardSaved;

    // State
    private transient Card editingCard;

    // UI Components
    private FormLayout formLayout;
    private TextField frontTextField;
    private TextField backTextField;
    private TextArea exampleArea;
    private TextField imageUrlField;

    /**
     * Creates a new DeckCardDialog with required dependencies.
     *
     * @param cardUseCaseParam use case for card operations
     * @param currentDeckParam the deck this card belongs to
     * @param onCardSavedParam callback executed when card is saved
     */
    public DeckCardDialog(
            final CardUseCase cardUseCaseParam, final Deck currentDeckParam, final Consumer<Card> onCardSavedParam) {
        super();
        this.cardUseCase = cardUseCaseParam;
        this.currentDeck = currentDeckParam;
        this.onCardSaved = onCardSavedParam;
        addClassName(DeckConstants.DIALOG_MD_CLASS);
    }

    /**
     * Opens the dialog for creating a new card.
     */
    public void openForCreate() {
        openDialog(null);
    }

    /**
     * Opens the dialog for editing an existing card.
     *
     * @param card the card to edit
     */
    public void openForEdit(final Card card) {
        openDialog(card);
    }

    /**
     * Creates the form layout with input fields.
     */
    private void createForm() {
        formLayout = new FormLayout();

        frontTextField = new TextField(getTranslation(DeckConstants.DECK_COL_FRONT));
        frontTextField.setWidthFull();
        frontTextField.setMaxLength(300);
        frontTextField.setRequired(true);

        backTextField = new TextField(getTranslation(DeckConstants.DECK_COL_BACK));
        backTextField.setWidthFull();
        backTextField.setMaxLength(300);
        backTextField.setRequired(true);

        exampleArea = new TextArea(getTranslation(DeckConstants.DECK_EXAMPLE_OPTIONAL));
        exampleArea.setWidthFull();
        exampleArea.setMaxLength(500);
        exampleArea.addClassName(DeckConstants.TEXT_AREA_SM_CLASS);

        imageUrlField = new TextField(getTranslation(DeckConstants.DECK_IMAGE_URL_OPTIONAL));
        imageUrlField.setWidthFull();
        imageUrlField.setMaxLength(2048);

        formLayout.add(frontTextField, backTextField, exampleArea, imageUrlField);
    }

    /**
     * Opens the dialog with the specified card data.
     * Creates fresh form components each time to avoid component reuse issues.
     *
     * @param card the card to edit, or null for creating new
     */
    private void openDialog(final Card card) {
        // Store the editing card
        this.editingCard = card;

        // Create fresh form components each time
        createForm();

        // Set dialog title
        final H3 title = new H3(
                getTranslation(card == null ? DeckConstants.DECK_CARD_ADD_TITLE : DeckConstants.DECK_CARD_EDIT_TITLE));

        // Populate form with card data
        populateForm(card);

        // Create dialog layout
        final VerticalLayout dialogLayout = new VerticalLayout();
        dialogLayout.add(title, formLayout, createButtonsLayout());

        // No removeAll() needed - dialog is fresh from constructor
        add(dialogLayout);
        open();
    }

    /**
     * Populates the form with card data.
     *
     * @param card the card to populate form with, or null for new card
     */
    private void populateForm(final Card card) {
        // Ensure form components are initialized
        if (frontTextField == null || backTextField == null || exampleArea == null || imageUrlField == null) {
            LOGGER.warn("Form components not initialized yet, skipping populateForm");
            return;
        }

        if (card != null) {
            frontTextField.setValue(card.getFrontText() != null ? card.getFrontText() : "");
            backTextField.setValue(card.getBackText() != null ? card.getBackText() : "");
            exampleArea.setValue(card.getExample() != null ? card.getExample() : "");
            imageUrlField.setValue(card.getImageUrl() != null ? card.getImageUrl() : "");
        } else {
            // Clear form for new card
            frontTextField.setValue("");
            backTextField.setValue("");
            exampleArea.setValue("");
            imageUrlField.setValue("");
        }
    }

    /**
     * Handles saving the card after form validation.
     */
    private void handleSave() {
        final String frontText = ValidationHelper.safeTrimToEmpty(frontTextField.getValue());
        final String backText = ValidationHelper.safeTrimToEmpty(backTextField.getValue());

        if (ValidationHelper.validateRequiredSimple(
                frontTextField, frontText, getTranslation(DeckConstants.FILL_REQUIRED_KEY))) {
            return;
        }
        if (ValidationHelper.validateRequiredSimple(
                backTextField, backText, getTranslation(DeckConstants.FILL_REQUIRED_KEY))) {
            return;
        }

        if (ValidationHelper.tooLong(frontTextField, frontTextField.getMaxLength())
                || ValidationHelper.tooLong(backTextField, backTextField.getMaxLength())
                || ValidationHelper.tooLong(exampleArea, exampleArea.getMaxLength())
                || ValidationHelper.tooLong(imageUrlField, imageUrlField.getMaxLength())) {
            return;
        }

        final Card card;
        try {
            card = new Card(
                    editingCard == null ? null : editingCard.getId(),
                    editingCard == null ? currentDeck.getId() : editingCard.getDeckId(),
                    frontText,
                    backText);
            card.setExample(ValidationHelper.safeTrim(exampleArea.getValue()));
            card.setImageUrl(ValidationHelper.safeTrim(imageUrlField.getValue()));
            if (editingCard != null) {
                card.setCreatedAt(editingCard.getCreatedAt());
            }
            cardUseCase.saveCard(card);
        } catch (RuntimeException ex) {
            LOGGER.error("Card save failed: {}", DialogHelper.describeFailure(ex));
            NotificationHelper.showErrorLong(getTranslation("common.saveFailed"));
            return;
        }

        close();
        try {
            if (editingCard != null) {
                editingCard.setFrontText(card.getFrontText());
                editingCard.setBackText(card.getBackText());
                editingCard.setExample(card.getExample());
                editingCard.setImageUrl(card.getImageUrl());
                editingCard.setUpdatedAt(card.getUpdatedAt());
            }
            if (onCardSaved != null) {
                onCardSaved.accept(card);
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("Card refresh failed: {}", DialogHelper.describeFailure(ex));
            NotificationHelper.showInfo(getTranslation("common.savedReload"));
            return;
        }
        showSuccessMessage();
    }

    /**
     * Shows success message based on action type.
     */
    private void showSuccessMessage() {
        final boolean isEditing = editingCard != null;
        final String message =
                getTranslation(isEditing ? DeckConstants.DECK_CARD_UPDATED : DeckConstants.DECK_CARD_ADDED);
        NotificationHelper.showSuccessBottom(message);
    }

    /**
     * Creates the buttons layout for the dialog.
     *
     * @return the horizontal layout containing buttons
     */
    private HorizontalLayout createButtonsLayout() {
        final HorizontalLayout buttonsLayout = DialogHelper.createButtonLayout();

        final Button saveButton = ButtonHelper.createButton(
                getTranslation(DeckConstants.DIALOG_SAVE),
                VaadinIcon.CHECK,
                DialogHelper.whileOpen(this, e -> handleSave()),
                ButtonVariant.LUMO_PRIMARY);

        final Button cancelButton = ButtonHelper.createButton(
                getTranslation(DeckConstants.COMMON_CANCEL), e -> close(), ButtonVariant.LUMO_TERTIARY);

        buttonsLayout.add(saveButton, cancelButton);
        return buttonsLayout;
    }
}
