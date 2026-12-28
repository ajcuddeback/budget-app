package com.budgetowl.logs.service.capture;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.Appender;
import com.budgetowl.bank.service.HttpClientLogSilencer;
import com.budgetowl.logs.persistence.AppLogRepository;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;

/**
 * Attaches the {@link DatabaseLogAppender} to the root logger once the application is up, and
 * detaches it on shutdown after writing what is queued (docs/features/logs.md rule 3).
 *
 * <p>Events before that moment (the first seconds of start-up, Flyway's lines) are in the console
 * log only: there is no database to write them to until the context has one.
 *
 * <p>One per JVM: attaching replaces an appender of the same name, so a second application context
 * (the test suite caches several) never doubles every row.
 */
public final class LogCaptureInstaller implements SmartInitializingSingleton, DisposableBean {

    private final DatabaseLogAppender appender;

    public LogCaptureInstaller(AppLogRepository logs) {
        this.appender = new DatabaseLogAppender(logs::insertBatch);
    }

    /** Events dropped since this server started. */
    public long droppedSinceStart() {
        return appender.droppedSinceStart();
    }

    @Override
    public void afterSingletonsInstantiated() {
        install();
    }

    /** Idempotent: this server's appender on the root logger, and no other of its name. */
    public synchronized void install() {
        if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
            return;
        }
        // The HTTP client's DEBUG output carries credentials (control C10). Installed here, before
        // any event is stored, rather than at the first bank call.
        HttpClientLogSilencer.install();
        Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        Appender<?> existing = root.getAppender(appender.getName());
        if (existing == appender) {
            return;
        }
        if (existing != null) {
            root.detachAppender(existing.getName());
            existing.stop();
        }
        appender.setContext(context);
        appender.start();
        root.addAppender(appender);
    }

    @Override
    public synchronized void destroy() {
        if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
            Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
            if (root.getAppender(appender.getName()) == appender) {
                root.detachAppender(appender);
            }
        }
        appender.stop();
    }
}
