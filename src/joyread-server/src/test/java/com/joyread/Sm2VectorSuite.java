package com.joyread;

import com.joyread.module.review.ReviewCard;
import com.joyread.module.review.Sm2Scheduler;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * L3：SM-2 共享测试向量（服务端侧）。
 *
 * <p>与 Android 端 {@code Sm2VectorsTest.kt} 读同一份 {@code doc/testdata/sm2-vectors.txt}。
 * 两端算法各自独立实现，靠这份向量保证「手机复习过的卡片，Web 端到期时间一致」。</p>
 *
 * <p>运行：{@code java -cp "$CP" com.joyread.Sm2VectorSuite}</p>
 */
public final class Sm2VectorSuite {

    public static void main(String[] args) {
        TestRunner runner = new TestRunner();
        System.out.println("\n================ [SM2] 共享测试向量（两端共用） ================");

        Path vectors = resolveVectors();
        System.out.println("向量文件：" + vectors.toAbsolutePath());

        List<double[]> cases = new ArrayList<>();
        try {
            for (String raw : Files.readAllLines(vectors, StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split(",");
                if (parts.length != 7) {
                    throw new IllegalStateException("向量格式错误：" + line);
                }
                double[] v = new double[7];
                for (int i = 0; i < 7; i++) {
                    v[i] = Double.parseDouble(parts[i].trim());
                }
                cases.add(v);
            }
        } catch (Exception e) {
            throw new IllegalStateException("读取向量文件失败：" + e.getMessage(), e);
        }

        TestRunner.assertTrue(!cases.isEmpty(), "向量文件里至少要有一条用例");

        Sm2Scheduler scheduler = new Sm2Scheduler();
        LocalDate today = LocalDate.of(2026, 12, 9);

        for (int i = 0; i < cases.size(); i++) {
            double[] v = cases.get(i);
            final int index = i;
            runner.run("SM2", "SM2-" + (i + 1), "向量 #" + (i + 1) + " (ef=" + v[0] + ", int=" + (int) v[1]
                    + ", reps=" + (int) v[2] + ", rating=" + (int) v[3] + ")", () -> {
                ReviewCard card = new ReviewCard(
                        "vector-" + index, 1L, 1L, null,
                        ReviewCard.CardType.QA, "front", "back", today);
                card.setEaseFactor(v[0]);
                card.setIntervalDays((int) v[1]);
                card.setRepetitions((int) v[2]);

                scheduler.applyRating(card, (int) v[3], today);

                TestRunner.assertTrue(Math.abs(card.getEaseFactor() - v[4]) < 0.001,
                        "EF 不一致 (expected=" + v[4] + ", actual=" + card.getEaseFactor() + ")");
                TestRunner.assertEquals((int) v[5], card.getIntervalDays(), "间隔天数不一致");
                TestRunner.assertEquals((int) v[6], card.getRepetitions(), "连续次数不一致");
            });
        }

        runner.run("SM2", "SM2-BAD", "越界评分必须被拒绝", () -> {
            ReviewCard card = new ReviewCard(
                    "bad-rating", 1L, 1L, null, ReviewCard.CardType.QA, "f", "b", today);
            TestRunner.assertThrows(RuntimeException.class,
                    () -> scheduler.applyRating(card, 5, today),
                    "rating=5 应当被拒绝");
        });

        int failed = 0;
        for (TestRunner.CaseResult r : runner.getResults()) {
            if (!r.passed()) {
                failed++;
            }
        }
        System.out.println("---- SM2 向量结果：共 " + runner.getResults().size()
                + " 项，失败 " + failed + " 项 ----");
        if (failed > 0) {
            System.exit(1);
        }
    }

    /** 兼容从仓库根目录或模块目录执行。 */
    private static Path resolveVectors() {
        Path[] candidates = new Path[]{
                Path.of("../../doc/testdata/sm2-vectors.txt"),
                Path.of("doc/testdata/sm2-vectors.txt"),
                Path.of("../../../doc/testdata/sm2-vectors.txt")
        };
        for (Path p : candidates) {
            if (Files.exists(p)) {
                return p;
            }
        }
        throw new IllegalStateException("找不到 doc/testdata/sm2-vectors.txt");
    }

    private Sm2VectorSuite() {
    }
}
