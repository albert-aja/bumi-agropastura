package com.bumi.agropastura.ops;

/**
 * The background run on this thread. A worker that catches a failure and carries on reports it here, so the run
 * is not counted as a success. Outside a run (the same service called from a web request) nothing happens.
 */
public final class WorkerRun {

    private static final ThreadLocal<WorkerRun> CURRENT = new ThreadLocal<>();

    private final String id;
    private int failures;
    private String error;

    private WorkerRun(String id) {
        this.id = id;
    }

    public static void failed(Throwable t) {
        WorkerRun run = CURRENT.get();
        if (run == null) return;
        run.failures++;
        run.error = t.getClass().getSimpleName();
    }

    static WorkerRun open(String id) {
        WorkerRun run = new WorkerRun(id);
        CURRENT.set(run);
        return run;
    }

    static void close() {
        CURRENT.remove();
    }

    String id() {
        return id;
    }

    int failures() {
        return failures;
    }

    String error() {
        return error;
    }
}
