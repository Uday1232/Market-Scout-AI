package com.marketscout;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class MarketScoutApplication {

    public static void main(String[] args) {
        SpringApplication.run(MarketScoutApplication.class, args);
    }
}
