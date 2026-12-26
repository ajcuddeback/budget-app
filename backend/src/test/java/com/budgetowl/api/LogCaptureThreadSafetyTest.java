package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Every log capture in an integration test collects into a thread-safe list.
 *
 * <p>{@code ListAppender.list} is a plain {@code ArrayList}. Logback's {@code doAppend} locks the
 * appender, not the list, so a test reading the list while a request thread, the connection pool or
 * a scheduled job logs can throw {@code ConcurrentModificationException} or read a half-grown list.
 * Locking the list does not help. {@link LogCapture} and the disclosure tests therefore swap in a
 * {@code CopyOnWriteArrayList} before starting the appender; this keeps a new capture from
 * forgetting to.
 */
class LogCaptureThreadSafetyTest {

    private static final Pattern DECLARED =
            Pattern.compile("ListAppender<ILoggingEvent>\\s+(\\w+)\\s*=\\s*new ListAppender");

    @Test
    void everyIntegrationTestLogCaptureIsCopyOnWrite() throws IOException {
        List<String> unsafe = new ArrayList<>();
        int captures = 0;
        try (Stream<Path> files = Files.walk(Path.of("src/test/java"))) {
            for (Path file : files.filter(p -> p.toString().endsWith("IT.java")).toList()) {
                String source = Files.readString(file);
                Matcher declared = DECLARED.matcher(source);
                while (declared.find()) {
                    captures++;
                    String name = declared.group(1);
                    Pattern safe =
                            Pattern.compile(
                                    "\\b"
                                            + name
                                            + "\\.list\\s*=\\s*new\\s+(java\\.util\\.concurrent\\.)?"
                                            + "CopyOnWriteArrayList");
                    if (!safe.matcher(source).find()) {
                        unsafe.add(file.getFileName() + ": " + name);
                    }
                }
            }
        }
        assertThat(captures).as("the scan found the log captures it guards").isGreaterThan(10);
        assertThat(unsafe).as("log captures reading a plain ArrayList").isEmpty();
    }
}
