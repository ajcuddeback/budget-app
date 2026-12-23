package com.budgetowl.bank.domain;

/**
 * A bank-data provider. {@link #code()} is written into what a sealed credential is bound to, so a
 * code is never reused or changed.
 */
public enum ProviderId {
    SIMPLEFIN((byte) 1);

    private final byte code;

    ProviderId(byte code) {
        this.code = code;
    }

    public byte code() {
        return code;
    }
}
