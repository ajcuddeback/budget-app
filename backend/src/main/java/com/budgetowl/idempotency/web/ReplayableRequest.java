package com.budgetowl.idempotency.web;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * A request whose body can be read twice: once to fingerprint it, once by the handler (ADR-0063).
 *
 * <p><b>Lazy.</b> Nothing is buffered until {@link #body()} is called, which the interceptor does
 * only for a handler marked {@link Idempotent}. A request that carries the header to any other
 * route is read straight from the connection as it always was, so the header cannot make the server
 * hold a body it would not otherwise hold.
 *
 * <p><b>Bounded.</b> A body over {@link #MAXIMUM_BODY_BYTES} is refused with {@code 413} rather
 * than buffered, and a money-recording body is a few hundred bytes. Refused rather than passed
 * through unprotected: a retry-safe write that silently is not, is worse than one that says so.
 */
final class ReplayableRequest extends HttpServletRequestWrapper {

    static final int MAXIMUM_BODY_BYTES = 256 * 1024;

    private byte[] body;

    ReplayableRequest(HttpServletRequest request) {
        super(request);
    }

    /** The whole body, read once and kept. */
    byte[] body() throws IOException {
        if (body == null) {
            byte[] read = super.getInputStream().readNBytes(MAXIMUM_BODY_BYTES + 1);
            if (read.length > MAXIMUM_BODY_BYTES) {
                throw new InvalidRequestException(
                        ErrorCode.IDEMPOTENCY_BODY_TOO_LARGE,
                        "the body is over the limit for a retry-safe request",
                        Map.of("maximumBytes", MAXIMUM_BODY_BYTES));
            }
            body = read;
        }
        return body;
    }

    @Override
    public ServletInputStream getInputStream() throws IOException {
        if (body == null) {
            return super.getInputStream();
        }
        ByteArrayInputStream source = new ByteArrayInputStream(body);
        return new ServletInputStream() {
            @Override
            public int read() {
                return source.read();
            }

            @Override
            public int read(byte[] buffer, int offset, int length) {
                return source.read(buffer, offset, length);
            }

            @Override
            public boolean isFinished() {
                return source.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener listener) {
                throw new UnsupportedOperationException("asynchronous reads are not supported");
            }
        };
    }

    @Override
    public BufferedReader getReader() throws IOException {
        if (body == null) {
            return super.getReader();
        }
        String encoding = getCharacterEncoding();
        Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
        return new BufferedReader(new InputStreamReader(getInputStream(), charset));
    }
}
