package com.miniecommerce.order.utils;

import java.util.function.Consumer;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

@Component
public class BlockingTasks {
    private final Scheduler scheduler = Schedulers.boundedElastic();

    public void runInBackground(Runnable task, Consumer<Throwable> onError) {
        Mono.fromRunnable(task).subscribeOn(scheduler).subscribe(ignored -> {
        }, onError);
    }

    public void runInBackground(Mono<Void> task, Consumer<Throwable> onError) {
        task.subscribeOn(scheduler).subscribe(ignored -> {
        }, onError);
    }
}
