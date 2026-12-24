package org.apolenkov.application.testsupport;

import java.io.Serial;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListenerFactory;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A small Spring context for tests of event listeners that are tied to a transaction.
 *
 * <p>It registers the given objects as singleton beans, so their {@code @EventListener} and
 * {@code @TransactionalEventListener} methods are wired as Spring wires them, and offers a transaction that needs no
 * database. Spring runs the after-commit callbacks of that transaction as it does for a real one.</p>
 */
public final class AfterCommitHarness implements AutoCloseable {

    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private final TransactionTemplate transaction = new TransactionTemplate(new NoDatabaseTransactionManager());

    /**
     * Creates the context with the given listener objects as beans.
     *
     * @param listeners objects with event listener methods
     */
    @SuppressWarnings("unchecked") // Listener classes are known only at runtime
    public AfterCommitHarness(final Object... listeners) {
        context.registerBean(TransactionalEventListenerFactory.class);
        for (int i = 0; i < listeners.length; i++) {
            final Object listener = listeners[i];
            context.registerBean(
                    "listener" + i,
                    (Class<Object>) listener.getClass(),
                    () -> listener,
                    definition -> definition.setScope(BeanDefinition.SCOPE_SINGLETON));
        }
        context.refresh();
    }

    /**
     * Publishes an event the way a service does.
     *
     * @param event the event
     */
    public void publish(final ApplicationEvent event) {
        context.publishEvent(event);
    }

    /**
     * Runs the action in a transaction that commits.
     *
     * @param action the action
     */
    public void inTransaction(final Runnable action) {
        transaction.executeWithoutResult(status -> action.run());
    }

    /**
     * Runs the action in a transaction that rolls back.
     *
     * @param action the action
     */
    public void inTransactionThatRollsBack(final Runnable action) {
        transaction.executeWithoutResult(status -> {
            action.run();
            status.setRollbackOnly();
        });
    }

    @Override
    public void close() {
        context.close();
    }

    /** A transaction manager that starts, commits and rolls back nothing but keeps Spring's synchronization. */
    private static final class NoDatabaseTransactionManager extends AbstractPlatformTransactionManager {

        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(final Object transactionObject, final TransactionDefinition definition) {
            // Nothing to begin: there is no resource behind this transaction.
        }

        @Override
        protected void doCommit(final DefaultTransactionStatus status) {
            // Nothing to commit.
        }

        @Override
        protected void doRollback(final DefaultTransactionStatus status) {
            // Nothing to roll back.
        }
    }
}
