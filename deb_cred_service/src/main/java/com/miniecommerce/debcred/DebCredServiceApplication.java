package com.miniecommerce.debcred;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication
@EnableFeignClients(basePackages = "com.miniecommerce.debcred.adapter.outbound.client")
public class DebCredServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DebCredServiceApplication.class, args);
    }
}
