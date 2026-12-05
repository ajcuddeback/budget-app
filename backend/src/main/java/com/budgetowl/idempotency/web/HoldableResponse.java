package com.budgetowl.idempotency.web;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * A response that can hold its body back until a transaction has committed (ADR-0063).
 *
 * <p><b>Pass-through until told otherwise.</b> {@link #hold()} is called by the interceptor for a
 * handler marked {@link Idempotent} that was sent a key, and by nothing else. Until then every call
 * goes straight to the container, so a route that is not marked pays for a wrapper object and
 * nothing more: no buffering, no copying.
 *
 * <p>Held, only the <em>body</em> is kept back. The status and the headers go to the container as
 * usual, which is what lets {@link #reset()} clear them again when the commit fails after the
 * handler built a success response: the container has not committed the response, because nothing
 * has been written to it, and {@link #flushBuffer()} is a no-op while held.
 */
final class HoldableResponse extends HttpServletResponseWrapper {

    private ByteArrayOutputStream held;
    private ServletOutputStream heldStream;
    private PrintWriter heldWriter;

    HoldableResponse(HttpServletResponse response) {
        super(response);
    }

    /** From now on the body is kept here. Must be called before the handler writes. */
    void hold() {
        if (held == null) {
            held = new ByteArrayOutputStream();
        }
    }

    boolean isHolding() {
        return held != null;
    }

    /** The body written so far while held. */
    byte[] heldBody() {
        if (heldWriter != null) {
            heldWriter.flush();
        }
        return held == null ? new byte[0] : held.toByteArray();
    }

    /** Sends what was held to the client, once the transaction is over. Safe to call twice. */
    void release() throws IOException {
        if (held == null) {
            return;
        }
        byte[] body = heldBody();
        held = null;
        heldStream = null;
        heldWriter = null;
        if (body.length > 0 && !super.isCommitted()) {
            super.setContentLength(body.length);
            super.getOutputStream().write(body);
        }
    }

    @Override
    public ServletOutputStream getOutputStream() throws IOException {
        if (held == null) {
            return super.getOutputStream();
        }
        if (heldStream == null) {
            heldStream =
                    new ServletOutputStream() {
                        @Override
                        public void write(int value) {
                            held.write(value);
                        }

                        @Override
                        public void write(byte[] buffer, int offset, int length) {
                            held.write(buffer, offset, length);
                        }

                        @Override
                        public boolean isReady() {
                            return true;
                        }

                        @Override
                        public void setWriteListener(WriteListener listener) {
                            throw new UnsupportedOperationException(
                                    "asynchronous writes are not supported");
                        }
                    };
        }
        return heldStream;
    }

    @Override
    public PrintWriter getWriter() throws IOException {
        if (held == null) {
            return super.getWriter();
        }
        if (heldWriter == null) {
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            heldWriter = new PrintWriter(new OutputStreamWriter(getOutputStream(), charset));
        }
        return heldWriter;
    }

    @Override
    public void flushBuffer() throws IOException {
        if (held == null) {
            super.flushBuffer();
        }
    }

    @Override
    public void resetBuffer() {
        if (held != null) {
            heldBody();
            held.reset();
        }
        super.resetBuffer();
    }

    /** Clears the status and the headers the handler set as well as the body. */
    @Override
    public void reset() {
        if (held != null) {
            heldBody();
            held.reset();
        }
        super.reset();
    }
}
