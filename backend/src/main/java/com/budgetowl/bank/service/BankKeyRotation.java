package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankRecords;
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
 * Re-encrypts each credential under the current key at start-up (rule 3c, control C13): one row per
 * transaction, only if the row still holds what was read. Running it twice changes nothing, and a
 * row whose key is missing is left exactly as it is.
 */
@Service
public class BankKeyRotation implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BankKeyRotation.class);

    private final BankRecords records;
    private final BankConnectionRepository connections;
    private final SecretSealer sealer;
    private final TransactionTemplate transaction;

    public BankKeyRotation(
            BankRecords records,
            BankConnectionRepository connections,
            SecretSealer sealer,
            PlatformTransactionManager transactions) {
        this.records = records;
        this.connections = connections;
        this.sealer = sealer;
        this.transaction = new TransactionTemplate(transactions);
    }

    @Override
    public void run(ApplicationArguments arguments) {
        rotate();
    }

    /**
     * @return how many rows were re-encrypted
     */
    public int rotate() {
        if (!sealer.isConfigured()) {
            return 0;
        }
        int rotated = 0;
        for (BankRecords.Target target : records.everyConnection()) {
            Boolean done = transaction.execute(s -> rotate(target));
            if (Objects.requireNonNull(done)) {
                rotated++;
            }
        }
        if (rotated > 0) {
            log.info("bank credentials re-encrypted under the current key count={}", rotated);
        }
        return rotated;
    }

    private boolean rotate(BankRecords.Target target) {
        BankConnection connection =
                connections
                        .findByIdAndHouseholdIdForUpdate(
                                target.connectionId(), target.householdId())
                        .orElse(null);
        if (connection == null) {
            return false;
        }
        SealedSecret old = connection.sealed();
        Optional<SealedSecret> fresh;
        try {
            fresh = sealer.reseal(old, connection.secretContext());
        } catch (UnsealException unreadable) {
            log.warn(
                    "bank credential not rotated connectionId={} reason={}",
                    target.connectionId(),
                    unreadable.reason());
            return false;
        }
        return fresh.filter(replacement -> store(target, old.keyId(), replacement)).isPresent();
    }

    private boolean store(BankRecords.Target target, String oldKeyId, SealedSecret replacement) {
        return records.reseal(
                target.householdId(),
                target.connectionId(),
                oldKeyId,
                replacement.ciphertext(),
                replacement.nonce(),
                replacement.keyId());
    }
}
