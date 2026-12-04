package com.budgetowl.debt.service;

import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtAnchorRepository;
import jakarta.persistence.EntityManagerFactory;
import java.util.Objects;
import java.util.Set;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.persister.entity.EntityPersister;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * Keeps every anchor a debt has had (V47, docs/features/net-worth-history.md): appends a {@code
 * debt_anchors} row whenever a debt is created or its anchor balance, date or source changes.
 *
 * <p>Watched where the debt is flushed rather than in each writer, so no path that sets an anchor
 * ({@code Debt.anchorAt}: creating a debt, confirming a statement, any later one) can forget. The
 * row is written on the same connection, so it is part of the same transaction. The debts table
 * stays the source of truth for today; nothing here changes what a debt's balance is now.
 */
@Component
public class DebtAnchorLog
        implements SmartInitializingSingleton, PostInsertEventListener, PostUpdateEventListener {

    private static final long serialVersionUID = 1L;

    private static final Set<String> ANCHOR =
            Set.of("anchorBalance", "anchorDate", "balanceSource");

    private final transient EntityManagerFactory entityManagerFactory;
    private final transient DebtAnchorRepository anchors;

    public DebtAnchorLog(EntityManagerFactory entityManagerFactory, DebtAnchorRepository anchors) {
        this.entityManagerFactory = entityManagerFactory;
        this.anchors = anchors;
    }

    @Override
    public void afterSingletonsInstantiated() {
        EventListenerRegistry registry =
                Objects.requireNonNull(
                        entityManagerFactory
                                .unwrap(SessionFactoryImplementor.class)
                                .getServiceRegistry()
                                .getService(EventListenerRegistry.class),
                        "Hibernate's event listener registry");
        registry.appendListeners(EventType.POST_INSERT, this);
        registry.appendListeners(EventType.POST_UPDATE, this);
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        if (event.getEntity() instanceof Debt debt) {
            append(debt);
        }
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        if (!(event.getEntity() instanceof Debt debt)) {
            return;
        }
        String[] names = event.getPersister().getPropertyNames();
        int[] dirty = event.getDirtyProperties();
        boolean moved = dirty == null;
        if (dirty != null) {
            for (int index : dirty) {
                moved |= ANCHOR.contains(names[index]);
            }
        }
        if (moved) {
            append(debt);
        }
    }

    private void append(Debt debt) {
        anchors.append(
                debt.householdId(),
                debt.id(),
                debt.anchorDate(),
                debt.anchorBalance().amount(),
                debt.balanceSource().name());
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }
}
