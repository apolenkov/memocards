package org.apolenkov.application.views.auth.pages;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.EmailField;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.validator.EmailValidator;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import jakarta.annotation.PostConstruct;
import org.apolenkov.application.config.constants.RouteConstants;
import org.apolenkov.application.domain.constants.BusinessConstants;
import org.apolenkov.application.domain.usecase.RegistrationUseCase;
import org.apolenkov.application.views.auth.constants.AuthConstants;
import org.apolenkov.application.views.auth.utils.PasswordValidator;
import org.apolenkov.application.views.core.layout.PublicLayout;
import org.apolenkov.application.views.shared.base.BaseView;
import org.apolenkov.application.views.shared.utils.ButtonHelper;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.apolenkov.application.views.shared.utils.NotificationHelper;
import org.apolenkov.application.views.shared.utils.ValidationHelper;

/**
 * User registration view with form validation and user creation.
 */
@Route(value = RouteConstants.REGISTER_ROUTE, layout = PublicLayout.class)
@AnonymousAllowed
public class RegisterView extends BaseView {

    /**
     * Registration service for handling user registration operations.
     */
    private final transient RegistrationUseCase registrationUseCase;

    /**
     * Text field for user's full name input.
     */
    private TextField name;

    /**
     * Email field for user's email address input with built-in validation.
     */
    private EmailField email;

    /**
     * Password field for user's password input with masking.
     */
    private PasswordField password;

    /**
     * Password confirmation field to ensure password accuracy.
     */
    private PasswordField confirm;

    /**
     * Creates a new RegisterView with registration service dependency.
     *
     * @param registrationUseCaseParam service for handling user registration
     */
    public RegisterView(final RegistrationUseCase registrationUseCaseParam) {
        this.registrationUseCase = registrationUseCaseParam;
    }

    /**
     * Initializes the view components after dependency injection is complete.
     * This method is called after the constructor and ensures that all
     * dependencies are properly injected before UI initialization.
     */
    @PostConstruct
    private void init() {
        final VerticalLayout wrapper = createCenteredVerticalLayout();

        final Div formContainer = new Div();
        formContainer.addClassName(AuthConstants.REGISTER_FORM_CLASS);
        formContainer.addClassName(AuthConstants.AUTH_FORM_CLASS);
        formContainer.addClassName(AuthConstants.SURFACE_PANEL_CLASS);

        final Div titleDiv = new Div();
        titleDiv.addClassName(AuthConstants.REGISTER_FORM_TITLE_CONTAINER_CLASS);

        final Div title = new Div();
        title.setText(getTranslation(AuthConstants.AUTH_REGISTER_TITLE_KEY));
        title.addClassName(AuthConstants.REGISTER_FORM_TITLE_CLASS);
        titleDiv.add(title);

        final FormLayout form = createForm();
        final Button submit = createSubmitButton();
        final Button backToHome = createBackToHomeButton();

        // Add spacing between form and submit button
        final Div spacing = new Div();
        spacing.addClassName(AuthConstants.FORM_SPACING_CLASS);

        formContainer.add(titleDiv, form, spacing, submit, backToHome);
        wrapper.add(formContainer);
        add(wrapper);
    }

    /**
     * Creates and configures the registration form with all input fields.
     *
     * @return configured FormLayout with all registration input fields
     */
    private FormLayout createForm() {
        final FormLayout form = new FormLayout();
        form.setResponsiveSteps(new FormLayout.ResponsiveStep("0", 1), new FormLayout.ResponsiveStep("600px", 2));

        name = new TextField(getTranslation(AuthConstants.AUTH_NAME_KEY));
        name.setPlaceholder(getTranslation(AuthConstants.AUTH_NAME_PLACEHOLDER_KEY));
        name.setWidthFull();
        name.setRequiredIndicatorVisible(true);

        email = new EmailField(getTranslation(AuthConstants.AUTH_EMAIL_KEY));
        email.setPlaceholder(getTranslation(AuthConstants.AUTH_EMAIL_PLACEHOLDER_KEY));
        email.setWidthFull();
        email.setRequiredIndicatorVisible(true);

        password = new PasswordField(getTranslation(AuthConstants.AUTH_PASSWORD_KEY));
        password.setPlaceholder(getTranslation(AuthConstants.AUTH_PASSWORD_PLACEHOLDER_KEY));
        password.setWidthFull();
        password.setRequiredIndicatorVisible(true);

        confirm = new PasswordField(getTranslation(AuthConstants.AUTH_PASSWORD_CONFIRM_KEY));
        confirm.setPlaceholder(getTranslation(AuthConstants.AUTH_PASSWORD_CONFIRM_PLACEHOLDER_KEY));
        confirm.setWidthFull();
        confirm.setRequiredIndicatorVisible(true);

        form.add(name, email, password, confirm);
        return form;
    }

    /**
     * Creates the primary submit button for the registration form.
     * Configures a full-width primary button that triggers the registration
     * process when clicked. The button text is localized and styled using
     * the application's button helper utilities.
     *
     * @return configured submit Button with registration event handler
     */
    private Button createSubmitButton() {
        final Button submit = ButtonHelper.createPrimaryButton(
                getTranslation(AuthConstants.AUTH_REGISTER_KEY), e -> handleRegistration());
        submit.setWidthFull();
        return submit;
    }

    /**
     * Creates the "Back to Home" navigation button.
     * Provides users with a way to return to the home page without
     * completing the registration. The button is styled as tertiary to
     * indicate it's a secondary action.
     *
     * @return configured tertiary Button that navigates to home page
     */
    private Button createBackToHomeButton() {
        final Button backToHome = ButtonHelper.createTertiaryButton(
                getTranslation(AuthConstants.COMMON_BACK_TO_HOME_KEY), e -> NavigationHelper.navigateToHome());
        backToHome.setWidthFull();
        return backToHome;
    }

    /**
     * Handles the registration form submission process.
     * Orchestrates the complete registration workflow including form
     * validation, error handling, and successful registration processing.
     * Shows appropriate error messages if validation fails.
     */
    private void handleRegistration() {
        clearValidationErrors();

        if (!validateForm()) {
            NotificationHelper.showError(getTranslation(AuthConstants.VALIDATION_FIX_ERRORS_KEY));
            return;
        }

        performRegistration();
    }

    /**
     * Clears all validation error states from form fields.
     * Resets the invalid state of all form fields to provide a clean
     * slate before performing new validation. This ensures that previous
     * validation errors don't persist inappropriately.
     */
    private void clearValidationErrors() {
        ValidationHelper.clearValidationErrors(name, email, password, confirm);
    }

    /**
     * Validates all form fields and returns overall validation status.
     * Performs comprehensive validation of all registration form fields
     * including name, email, password, and password confirmation. Each
     * field is validated independently to show specific error messages.
     *
     * @return true if all form fields are valid, false otherwise
     */
    private boolean validateForm() {
        final boolean nameValid = validateName();
        final boolean emailValid = validateEmail();
        final boolean passwordValid = validatePassword();
        final boolean confirmValid = validatePasswordConfirmation();

        return nameValid && emailValid && passwordValid && confirmValid;
    }

    /**
     * Validates the name field according to business rules.
     * Ensures the name field is not empty and meets the length
     * requirements. Sets appropriate error messages and invalid state
     * if validation fails.
     *
     * @return true if name is valid, false otherwise
     */
    private boolean validateName() {
        final String vName = ValidationHelper.getTrimmedValue(name);

        if (vName.isEmpty()) {
            ValidationHelper.setFieldError(name, AuthConstants.VALIDATION_NAME_REQUIRED_KEY, this::getTranslation);
            return false;
        }

        if (vName.length() < BusinessConstants.NAME_MIN_LENGTH) {
            ValidationHelper.setFieldError(name, AuthConstants.VALIDATION_NAME_MIN2_KEY, this::getTranslation);
            return false;
        }

        if (vName.length() > BusinessConstants.NAME_MAX_LENGTH) {
            ValidationHelper.setFieldError(name, AuthConstants.VALIDATION_NAME_MAX120_KEY, this::getTranslation);
            return false;
        }

        return true;
    }

    /**
     * Validates the email field for required value and format.
     * Checks that the email field is not empty and contains a valid
     * email format using email validator. Sets appropriate
     * error messages for different validation failures.
     *
     * @return true if email is valid, false otherwise
     */
    private boolean validateEmail() {
        final String vEmail = ValidationHelper.getTrimmedValue(email);

        if (vEmail.isEmpty()) {
            ValidationHelper.setFieldError(email, AuthConstants.VALIDATION_EMAIL_REQUIRED_KEY, this::getTranslation);
            return false;
        }

        final EmailValidator validator = new EmailValidator(getTranslation(AuthConstants.VALIDATION_EMAIL_INVALID_KEY));
        if (validator.apply(vEmail, null).isError()) {
            ValidationHelper.setFieldError(email, AuthConstants.VALIDATION_EMAIL_INVALID_KEY, this::getTranslation);
            return false;
        }

        return true;
    }

    /**
     * Validates the password field according to security policy.
     * Ensures the password meets the application's security requirements
     * including minimum length, character type requirements, etc.
     *
     * @return true if password is valid, false otherwise
     */
    private boolean validatePassword() {
        final String vPwd = password.getValue() == null ? "" : password.getValue();

        if (PasswordValidator.isInvalid(vPwd)) {
            ValidationHelper.setFieldError(
                    password, AuthConstants.VALIDATION_PASSWORD_POLICY_KEY, this::getTranslation);
            return false;
        }

        return true;
    }

    /**
     * Validates that password confirmation matches the original password.
     * Ensures that the user has correctly re-entered their password
     * by comparing the password and confirmation fields. Sets an error
     * message on the confirmation field if they don't match.
     *
     * @return true if passwords match, false otherwise
     */
    private boolean validatePasswordConfirmation() {
        final String vPwd = password.getValue() == null ? "" : password.getValue();
        final String vConfirm = confirm.getValue() == null ? "" : confirm.getValue();

        if (!vPwd.equals(vConfirm)) {
            ValidationHelper.setFieldError(
                    confirm, AuthConstants.VALIDATION_PASSWORDS_MISMATCH_KEY, this::getTranslation);
            return false;
        }

        return true;
    }

    /**
     * Creates the account and opens the login page.
     * After a failure the form stays open with one general message:
     * it does not tell whether the email is already registered.
     */
    private void performRegistration() {
        final String vName = ValidationHelper.getTrimmedValue(name);
        final String vEmail = email.getValue().trim();
        final String vPwd = password.getValue();

        try {
            registerUser(vEmail, vName, vPwd);
            NotificationHelper.showSuccess(getTranslation(AuthConstants.AUTH_REGISTER_SUCCESS_KEY));
            NavigationHelper.navigateToLogin();
        } catch (RuntimeException ex) {
            NotificationHelper.showError(getTranslation(AuthConstants.AUTH_REGISTER_ERROR_KEY));
        }
    }

    /**
     * Returns the page title for the registration view.
     * Provides a localized page title that appears in the browser tab
     * and navigation history.
     *
     * @return the localized page title for the registration page
     */
    @Override
    public String getPageTitle() {
        return getTranslation(AuthConstants.AUTH_REGISTER_KEY);
    }

    /**
     * Registers new user with specified credentials.
     * Validates password against security requirements and creates new user account.
     * Password must be at least 8 characters and contain letters and digits.
     *
     * @param username email address to use as username
     * @param displayName name to greet the user with
     * @param rawPassword plain text password to validate and hash
     * @throws IllegalArgumentException if password does not meet security requirements
     */
    private void registerUser(final String username, final String displayName, final String rawPassword) {
        PasswordValidator.validateOrThrow(rawPassword);
        registrationUseCase.register(username, displayName, rawPassword);
    }
}
