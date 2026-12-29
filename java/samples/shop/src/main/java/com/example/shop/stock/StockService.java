package com.example.shop.stock;

import com.example.shop.common.Clock;
import java.util.HashMap;
import java.util.Map;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class StockService {

    private static final int INITIAL = 1000;

    private final Map<String, Integer> stock = new HashMap<>();

    public void reserve(String item, int quantity) {
        stock.merge(item, INITIAL - quantity, (before, ignored) -> before - quantity);
        log("reserve " + item);
    }

    /** 毎晩、在庫を元に戻す。 */
    @Scheduled(cron = "0 0 3 * * *")
    public void replenish() {
        stock.replaceAll((item, count) -> INITIAL);
        log("replenish");
    }

    private void log(String message) {
        System.out.println(Clock.now() + " " + message);
    }
}
