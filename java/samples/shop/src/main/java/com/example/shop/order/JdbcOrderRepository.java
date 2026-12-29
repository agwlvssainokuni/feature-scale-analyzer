package com.example.shop.order;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcOrderRepository implements OrderRepository {

    private final JdbcClient jdbc;

    public JdbcOrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Order save(Order order) {
        jdbc.sql("insert into orders (item, quantity) values (?, ?)")
                .param(order.item())
                .param(order.quantity())
                .update();
        return order;
    }

    @Override
    public Order find(long id) {
        return jdbc.sql("select * from orders where id = ?")
                .param(id)
                .query(Order.class)
                .single();
    }

    @Override
    public void delete(long id) {
        jdbc.sql("delete from orders where id = ?").param(id).update();
    }
}
