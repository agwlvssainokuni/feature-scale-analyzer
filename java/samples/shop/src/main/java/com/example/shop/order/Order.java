package com.example.shop.order;

import com.example.shop.common.Money;

public record Order(long id, String item, int quantity, Money price) {}
