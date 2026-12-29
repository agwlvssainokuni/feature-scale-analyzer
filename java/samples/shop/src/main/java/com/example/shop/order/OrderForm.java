package com.example.shop.order;

/** 注文の入力。 */
public record OrderForm(String item, int quantity) {

    public OrderForm {
        // 数は 1 以上
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity");
        }
    }
}
