package com.budgetowl.bank.service;

import com.budgetowl.common.DeclinedBankRows;
import com.budgetowl.imports.service.ImportedAsNew;
import com.budgetowl.transaction.domain.Transaction;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.persister.entity.EntityPersister;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.event.EventListener;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Sees every ledger row a transaction writes, by whatever path, and hands the recorded ones to
 * {@link ReverseMatcher} just before it commits. Watching the flush, as the net worth history does,
 * cannot miss a path that is added later.
 *
 * <p>It runs before the other before-commit work ({@code HIGHEST_PRECEDENCE}): it may lock an
 * account, which must not come after the net worth history's shared row.
 */
@Component
public class RecordedRowWatch implements SmartInitializingSingleton, PostInsertEventListener {

    private static final long serialVersionUID = 1L;

    private final transient EntityManagerFactory entityManagerFactory;
    private final transient ReverseMatcher matcher;

    public RecordedRowWatch(EntityManagerFactory entityManagerFactory, ReverseMatcher matcher) {
        this.entityManagerFactory = entityManagerFactory;
        this.matcher = matcher;
    }

    @Override
    public void afterSingletonsInstantiated() {
        Objects.requireNonNull(
                        entityManagerFactory
                                .unwrap(SessionFactoryImplementor.class)
                                .getServiceRegistry()
                                .getService(EventListenerRegistry.class),
                        "Hibernate's event listener registry")
                .appendListeners(EventType.POST_INSERT, this);
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        if (event.getEntity() instanceof Transaction row && !row.isFromBank()) {
            Recorded recorded = recorded();
            if (recorded != null) {
                recorded.rows
                        .computeIfAbsent(row.householdId(), k -> new ArrayList<>())
                        .add(row.id());
            }
        }
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    @EventListener
    public void on(ImportedAsNew answered) {
        Recorded recorded = recorded();
        if (recorded != null) {
            recorded.saidNew.addAll(answered.externalIds());
        }
    }

    /** This transaction's rows, or null outside one. A flush at commit still reaches them. */
    private Recorded recorded() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return null;
        }
        for (TransactionSynchronization synchronization :
                TransactionSynchronizationManager.getSynchronizations()) {
            if (synchronization instanceof Recorded recorded) {
                return recorded;
            }
        }
        Recorded recorded = new Recorded();
        TransactionSynchronizationManager.registerSynchronization(recorded);
        return recorded;
    }

    private final class Recorded implements TransactionSynchronization {

        private final Map<UUID, List<UUID>> rows = new LinkedHashMap<>();
        private final Set<String> saidNew = new HashSet<>();

        @Override
        public void beforeCommit(boolean readOnly) {
            if (readOnly || DeclinedBankRows.declared()) {
                return;
            }
            flushSession();
            rows.forEach((household, ids) -> matcher.ask(household, List.copyOf(ids), saidNew));
            flushSession();
        }

        private void flushSession() {
            EntityManager session =
                    EntityManagerFactoryUtils.getTransactionalEntityManager(entityManagerFactory);
            if (session != null) {
                session.flush();
            }
        }

        @Override
        public int getOrder() {
            return HIGHEST_PRECEDENCE;
        }
    }
}
