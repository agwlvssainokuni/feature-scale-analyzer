package com.example.shop.order;

import com.example.shop.common.Money;
import com.example.shop.stock.StockService;
import org.springframework.stereotype.Service;

@Service
public class OrderService {

    private final OrderRepository repository;
    private final StockService stock;

    public OrderService(OrderRepository repository, StockService stock) {
        this.repository = repository;
        this.stock = stock;
    }

    public Order place(String item, int quantity) {
        stock.reserve(item, quantity);

        Money price = Money.of(100).times(quantity);
        return repository.save(new Order(0, item, quantity, price));
    }

    public Order find(long id) {
        return repository.find(id);
    }

    /** どこからも呼ばれていない。 */
    public void cancel(long id) {
        repository.delete(id);
    }
}
