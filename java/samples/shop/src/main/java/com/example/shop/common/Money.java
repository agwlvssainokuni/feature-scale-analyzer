package com.example.shop.common;

/* 金額。円だけを扱う。 */
public record Money(long yen) {

    public static Money of(long yen) {
        return new Money(yen);
    }

    public Money times(int count) {
        return new Money(yen * count);
    }
}
