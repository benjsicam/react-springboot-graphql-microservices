package io.github.benjsicam.blog.gateway.config;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import io.micrometer.context.ContextSnapshotFactory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/**
 * Work that a request starts but does not wait for, such as sending a mail: each task runs on a virtual thread of its
 * own, with the request's id and trace (see RequestIdAccessor), and a failure is logged, never thrown.
 */
@Component
public class BackgroundTasks implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(BackgroundTasks.class);

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    private final ContextSnapshotFactory snapshots = ContextSnapshotFactory.builder().build();

    /**
     * Starts a task and returns at once. The future it returns, which callers need not wait for, completes once the
     * task is done or its failure logged, with {@code failureMessage}; it never fails.
     */
    public CompletableFuture<Void> run(String failureMessage, Runnable task) {
        Runnable withContext = snapshots.captureAll().wrap(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.error(failureMessage, e);
            }
        });
        return CompletableFuture.runAsync(withContext, executor);
    }

    /** Lets the tasks that have started finish, for a while, when the gateway stops. */
    @Override
    public void destroy() throws InterruptedException {
        executor.shutdown();
        executor.awaitTermination(10, TimeUnit.SECONDS);
    }
}
