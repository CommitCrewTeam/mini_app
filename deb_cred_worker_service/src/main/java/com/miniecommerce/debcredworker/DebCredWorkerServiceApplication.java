package com.miniecommerce.debcredworker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableFeignClients(basePackages = "com.miniecommerce.debcredworker.adapter.outbound.client")
@EnableScheduling
public class DebCredWorkerServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DebCredWorkerServiceApplication.class, args);
    }
}
