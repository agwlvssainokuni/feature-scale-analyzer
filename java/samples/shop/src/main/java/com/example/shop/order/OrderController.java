package com.example.shop.order;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    /** 注文を受け付ける。 */
    @PostMapping
    public Order place(@RequestBody OrderForm form) {
        return orders.place(form.item(), form.quantity());
    }

    /** 注文を 1 件返す。 */
    @GetMapping("/{id}")
    public Order find(@PathVariable long id) {
        return orders.find(id);
    }
}
