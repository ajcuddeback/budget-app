package com.budgetowl.notify.service;

import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.bank.service.UnsealException;
import com.budgetowl.notify.domain.NotificationSettings;
import com.budgetowl.notify.persistence.NotificationRecords;
import com.budgetowl.notify.persistence.NotificationSettingsRepository;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Re-encrypts each member's destination under the current key at start-up, as {@code
 * BankKeyRotation} does for bank credentials (ADR-0066 rule 3c): one row per transaction, running
 * it twice changes nothing, and a row whose key is missing is left exactly as it is.
 */
@Service
public class NotificationKeyRotation implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(NotificationKeyRotation.class);

    private final NotificationRecords records;
    private final NotificationSettingsRepository settings;
    private final SecretSealer sealer;
    private final TransactionTemplate transaction;

    public NotificationKeyRotation(
            NotificationRecords records,
            NotificationSettingsRepository settings,
            SecretSealer sealer,
            PlatformTransactionManager transactions) {
        this.records = records;
        this.settings = settings;
        this.sealer = sealer;
        this.transaction = new TransactionTemplate(transactions);
    }

    @Override
    public void run(ApplicationArguments arguments) {
        rotate();
    }

    /**
     * @return how many members' destinations were re-encrypted
     */
    public int rotate() {
        if (!sealer.isConfigured()) {
            return 0;
        }
        int rotated = 0;
        for (NotificationRecords.Target target : records.everyDestination()) {
            Boolean done = transaction.execute(status -> rotate(target));
            if (Objects.requireNonNull(done)) {
                rotated++;
            }
        }
        if (rotated > 0) {
            log.info(
                    "notification destinations re-encrypted under the current key count={}",
                    rotated);
        }
        return rotated;
    }

    private boolean rotate(NotificationRecords.Target target) {
        Optional<NotificationSettings> found =
                settings.findByUserIdAndHouseholdIdForUpdate(target.userId(), target.householdId());
        if (found.isEmpty() || found.get().sealedTarget().isEmpty()) {
            return false;
        }
        NotificationSettings row = found.get();
        try {
            Optional<SealedSecret> url =
                    sealer.reseal(row.sealedTarget().get(), row.targetBinding());
            Optional<SealedSecret> token =
                    row.sealedToken().isEmpty()
                            ? Optional.empty()
                            : sealer.reseal(row.sealedToken().get(), row.tokenBinding());
            if (url.isEmpty() && token.isEmpty()) {
                return false;
            }
            url.ifPresent(row::resealTarget);
            token.ifPresent(row::resealToken);
            settings.saveAndFlush(row);
            return true;
        } catch (UnsealException unreadable) {
            log.warn(
                    "notification destination not rotated userId={} reason={}",
                    target.userId(),
                    unreadable.reason());
            return false;
        }
    }
}
