package com.joyread;

import java.util.ArrayList;
import java.util.List;

/**
 * 轻量级自动化测试执行器：支持零依赖直接输出每个测试套件与用例的执行结果与耗时。
 */
public class TestRunner {
    public record CaseResult(String suite, String caseId, String name, boolean passed, long elapsedMs, String error) {}

    private final List<CaseResult> results = new ArrayList<>();

    public void run(String suite, String caseId, String name, Runnable testBody) {
        long start = System.nanoTime();
        try {
            testBody.run();
            long ms = Math.max(0, (System.nanoTime() - start) / 1_000_000L);
            results.add(new CaseResult(suite, caseId, name, true, ms, null));
            System.out.printf("  [PASS] %-7s | %-44s (%d ms)%n", caseId, name, ms);
        } catch (Throwable t) {
            long ms = Math.max(0, (System.nanoTime() - start) / 1_000_000L);
            results.add(new CaseResult(suite, caseId, name, false, ms, t.getMessage()));
            System.out.printf("  [FAIL] %-7s | %-44s (%d ms) -> %s%n", caseId, name, ms, t.getMessage());
            t.printStackTrace(System.out);
        }
    }

    public static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    public static void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    public static void assertThrows(Class<? extends Throwable> expectedType, Runnable action, String msg) {
        try {
            action.run();
        } catch (Throwable t) {
            if (expectedType.isInstance(t)) return;
            throw new AssertionError(msg + " (wrong exception: " + t.getClass().getSimpleName() + ": " + t.getMessage() + ")");
        }
        throw new AssertionError(msg + " (no exception thrown)");
    }

    public List<CaseResult> getResults() { return results; }

    public int summaryAndExitCode() {
        long passed = results.stream().filter(CaseResult::passed).count();
        long failed = results.size() - passed;
        System.out.printf("%n=== TEST SUMMARY: Total=%d, Passed=%d, Failed=%d ===%n", results.size(), passed, failed);
        return failed == 0 ? 0 : 1;
    }
}
