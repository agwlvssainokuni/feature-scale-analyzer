package com.example.shop.order;

public interface OrderRepository {

    Order save(Order order);

    Order find(long id);

    void delete(long id);
}
