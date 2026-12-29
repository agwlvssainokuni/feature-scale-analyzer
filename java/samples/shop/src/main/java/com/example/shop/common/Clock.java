package com.example.shop.common;

import java.time.Instant;

/** 時刻。 */
public final class Clock {

    private Clock() {}

    public static Instant now() {
        return Instant.now();
    }
}
