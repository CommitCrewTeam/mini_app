package com.miniecommerce.flashsale;

import com.miniecommerce.common.aspect.DistributedLockAspect;
import com.miniecommerce.common.redis.RedisConfig;
import com.miniecommerce.common.redis.RedissonConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

// common exposes Redis infrastructure by default; this service's correctness baseline only needs PostgreSQL.
@SpringBootApplication(exclude = {RedisConfig.class, RedissonConfig.class, DistributedLockAspect.class,
        RedisAutoConfiguration.class, RedisReactiveAutoConfiguration.class})
@EnableScheduling
public class FlashSaleServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(FlashSaleServiceApplication.class, args);
    }
}
