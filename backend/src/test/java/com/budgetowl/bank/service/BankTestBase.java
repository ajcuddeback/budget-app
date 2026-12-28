package com.budgetowl.bank.service;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.ApiTestBase;
import com.budgetowl.bank.domain.BankKeys;
import com.budgetowl.transaction.service.TransactionsCreated;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.test.context.TestPropertySource;

/**
 * The application over real HTTP, with the SimpleFIN client pointed at the in-process fake bridge.
 * Nothing here touches the network.
 */
@Import(BankTestBase.FakeBridge.class)
@TestPropertySource(
        properties = {
            "budgetowl.connections.key=" + BankTestBase.KEY,
            // One more cached context in a suite that shares one PostgreSQL: keep its pool small.
            "spring.datasource.hikari.maximum-pool-size=8",
            "spring.datasource.hikari.minimum-idle=1"
        })
abstract class BankTestBase extends ApiTestBase {

    static final String KEY = "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVowMTIzNDU=";

    /** The variables the server started with; a test changes them as a restart would. */
    static final class Keys {
        volatile String current = KEY;
        volatile String previous = "";
    }

    static final Keys KEYS = new Keys();

    static final String PAYEE_SENTINEL = "SENTINELPAYEE";
    static final String ACCESS_URL =
            "https://SENTINELUSER:SENTINELPASS@" + FakeSimpleFin.HOST + "/simplefin";
    static final String TOKEN =
            FakeSimpleFin.token("https://" + FakeSimpleFin.HOST + "/simplefin/claim/SENTINELTOKEN");

    static final FakeSimpleFin FAKE = startFake();

    /** While set, the bridge's name does not resolve (rule 15b). */
    static final java.util.concurrent.atomic.AtomicBoolean NO_SUCH_HOST =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** Every {@code TransactionsCreated} the application published. */
    static final List<TransactionsCreated> PUBLISHED = new CopyOnWriteArrayList<>();

    @TestConfiguration
    static class FakeBridge {

        @Bean
        @Primary
        BankDataProvider fakeBankDataProvider(Clock clock) {
            return FAKE.provider(
                    FAKE.client(
                            new ProviderDnsResolver(
                                    host -> {
                                        if (NO_SUCH_HOST.get()) {
                                            // A name that does not resolve: nothing is sent.
                                            throw new java.net.UnknownHostException("test");
                                        }
                                        return new java.net.InetAddress[] {
                                            java.net.InetAddress.getLoopbackAddress()
                                        };
                                    },
                                    address -> true),
                            Duration.ofSeconds(20)),
                    clock);
        }

        /** The real sealer, built from {@link #KEYS} at each call. */
        @Bean
        @Primary
        SecretSealer testSealer() {
            return org.mockito.Mockito.mock(
                    SecretSealer.class,
                    invocation -> {
                        try {
                            return invocation
                                    .getMethod()
                                    .invoke(
                                            SecretSealer.fromBase64(KEYS.current, KEYS.previous),
                                            invocation.getArguments());
                        } catch (java.lang.reflect.InvocationTargetException thrown) {
                            throw thrown.getCause();
                        }
                    });
        }

        @Bean
        Recorder recorder() {
            return new Recorder();
        }
    }

    static class Recorder {
        @EventListener
        void on(TransactionsCreated created) {
            PUBLISHED.add(created);
        }
    }

    /** One account at the fake bank. */
    static final class Bank {
        final String id;
        String name;
        String currency = "GBP";
        String balance = "100.00";
        Instant balanceAt;

        /** A brokerage's {@code holdings}, as raw JSON; null sends no key at all (#99). */
        String holdings;

        final List<String> rows = new ArrayList<>();

        Bank(String id, String name) {
            this.id = id;
            this.name = name;
        }

        Bank row(String txnId, Instant posted, String amount, String payee) {
            rows.add(
                    """
                    {"id":"%s","posted":%d,"amount":"%s","payee":"%s","description":"desc %s"}
                    """
                            .formatted(txnId, posted.getEpochSecond(), amount, payee, txnId));
            return this;
        }

        /**
         * A row the bank still marks pending: no posted date yet, as SimpleFIN often sends (#184).
         */
        Bank pending(String txnId, Instant transacted, String amount, String payee) {
            rows.add(
                    """
                    {"id":"%s","posted":0,"transacted_at":%d,"amount":"%s","payee":"%s",
                     "description":"desc %s","pending":true}
                    """
                            .formatted(txnId, transacted.getEpochSecond(), amount, payee, txnId));
            return this;
        }

        /** A row exactly as given, for what a bank should never send. */
        Bank raw(String json) {
            rows.add(json);
            return this;
        }
    }

    final Map<String, Bank> banks = new LinkedHashMap<>();
    final List<String> messages = new ArrayList<>();
    volatile int accountsStatus = 200;
    volatile int claimStatus = 200;
    volatile CountDownLatch arrived;
    volatile CountDownLatch release;

    @BeforeEach
    void resetBank() {
        // The administrator's switch (ADR-0077), on for the bank tests; BankSwitchIT turns it off.
        jdbc.update("UPDATE instance_settings SET bank_connections_enabled = true WHERE id = 1");
        KEYS.current = KEY;
        KEYS.previous = "";
        banks.clear();
        messages.clear();
        PUBLISHED.clear();
        FAKE.requests.clear();
        accountsStatus = 200;
        claimStatus = 200;
        NO_SUCH_HOST.set(false);
        arrived = null;
        release = null;
        FAKE.answer(
                exchange -> {
                    if ("POST".equals(exchange.getRequestMethod())) {
                        FakeSimpleFin.respond(exchange, claimStatus, ACCESS_URL);
                        return;
                    }
                    CountDownLatch held = release;
                    String body = accountsJson();
                    int status = accountsStatus;
                    if (held != null) {
                        arrived.countDown();
                        try {
                            if (!held.await(20, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("never released");
                            }
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    FakeSimpleFin.respond(exchange, status, body);
                });
    }

    private static FakeSimpleFin startFake() {
        try {
            Path directory = Files.createTempDirectory("fake-simplefin");
            return FakeSimpleFin.start(directory);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    /** Holds the next account request at the bank until {@link #letTheBankAnswer}. */
    void holdTheBank() {
        arrived = new CountDownLatch(1);
        release = new CountDownLatch(1);
    }

    void awaitTheBank() throws InterruptedException {
        if (!arrived.await(20, TimeUnit.SECONDS)) {
            throw new AssertionError("the bank was never asked");
        }
    }

    void letTheBankAnswer() {
        CountDownLatch held = release;
        release = null;
        held.countDown();
    }

    private synchronized String accountsJson() {
        List<String> accounts = new ArrayList<>();
        for (Bank bank : banks.values()) {
            Instant at = bank.balanceAt == null ? Instant.now() : bank.balanceAt;
            accounts.add(
                    """
                    {"org":{"name":"Fake Bank"},"id":"%s","name":"%s","currency":"%s",
                     "balance":"%s","balance-date":%d,"transactions":[%s]%s}
                    """
                            .formatted(
                                    bank.id,
                                    bank.name,
                                    bank.currency,
                                    bank.balance,
                                    at.getEpochSecond(),
                                    String.join(",", bank.rows),
                                    bank.holdings == null ? "" : ",\"holdings\":" + bank.holdings));
        }
        String errors =
                messages.stream()
                        .map(m -> "\"" + m + "\"")
                        .reduce((a, b) -> a + "," + b)
                        .orElse("");
        return "{\"errors\":[" + errors + "],\"accounts\":[" + String.join(",", accounts) + "]}";
    }

    Bank bank(String id, String name) {
        return banks.computeIfAbsent(id, key -> new Bank(key, name));
    }

    // ----------------------------------------------------------------------------- actions

    static Instant daysAgo(int days) {
        return LocalDate.now(ZoneOffset.UTC)
                .minusDays(days)
                .atTime(12, 0)
                .toInstant(ZoneOffset.UTC);
    }

    static String day(int daysAgo) {
        return LocalDate.now(ZoneOffset.UTC).minusDays(daysAgo).toString();
    }

    static String key(String bankAccountId) {
        return BankKeys.accountHash(bankAccountId);
    }

    static ApiResponse ok(ApiResponse response) {
        if (response.status() >= 300) {
            throw new AssertionError(response.status() + " " + response.body());
        }
        return response;
    }

    void acknowledge(ApiClient owner) {
        ok(owner.post("/api/bank-connections/acknowledgement", "{\"textVersion\":1}"));
    }

    UUID connect(ApiClient owner) {
        acknowledge(owner);
        ApiResponse made =
                ok(owner.post("/api/bank-connections", "{\"setupToken\":\"" + TOKEN + "\"}"));
        return UUID.fromString(made.stringField("id"));
    }

    /** Asks SimpleFIN for the list, never the one kept from the last 15 minutes (rule 15c). */
    ApiResponse listBankAccounts(ApiClient owner, UUID connection) {
        return ok(
                owner.post(
                        "/api/bank-connections/" + connection + "/provider-accounts?refresh=true",
                        "{}"));
    }

    /** Past the first day, so the setup leeway (rule 15a) no longer applies. */
    void settleIn() {
        jdbc.update("UPDATE bank_connections SET created_at = created_at - interval '2 days'");
    }

    static String link(String bankAccountId, UUID account, String syncFrom) {
        return """
                {"accountKey":"%s","action":"LINK","accountId":"%s","syncFrom":%s}
                """
                .formatted(
                        key(bankAccountId),
                        account,
                        syncFrom == null ? "null" : "\"" + syncFrom + "\"");
    }

    static String skip(String bankAccountId) {
        return "{\"accountKey\":\"" + key(bankAccountId) + "\",\"action\":\"SKIP\"}";
    }

    ApiResponse save(ApiClient owner, UUID connection, String... choices) {
        return owner.put(
                "/api/bank-connections/" + connection + "/links",
                "{\"links\":[" + String.join(",", choices) + "]}");
    }

    /** Connects and links one bank account to one of ours, which runs the first sync. */
    UUID connectAndLink(ApiClient owner, String bankAccountId, UUID account) {
        UUID connection = connect(owner);
        listBankAccounts(owner, connection);
        ok(save(owner, connection, link(bankAccountId, account, day(30))));
        return connection;
    }

    ApiResponse syncNow(ApiClient client, UUID connection) {
        return client.post("/api/bank-connections/" + connection + "/sync", "{}");
    }

    /** Ages every counted call, so a test may ask again. */
    void forgetQuota() {
        jdbc.update("UPDATE bank_provider_calls SET called_at = called_at - interval '2 days'");
    }

    UUID linkOf(UUID account) {
        return jdbc.queryForObject(
                "SELECT id FROM bank_account_links WHERE account_id = ?", UUID.class, account);
    }

    long rows(UUID account) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM transactions WHERE account_id = ?", Long.class, account);
    }

    long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
