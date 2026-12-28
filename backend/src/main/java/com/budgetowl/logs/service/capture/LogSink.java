package com.budgetowl.logs.service.capture;

import com.budgetowl.logs.domain.LogRow;
import java.util.List;

/** Where the capture writes a batch. A failure is thrown; the capture counts it and moves on. */
@FunctionalInterface
public interface LogSink {

    void write(List<LogRow> rows);
}
