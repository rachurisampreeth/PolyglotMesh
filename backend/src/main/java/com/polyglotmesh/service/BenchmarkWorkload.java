package com.polyglotmesh.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Fixed, bounded benchmark: equivalent integer-cent arithmetic in Java and Python. */
public final class BenchmarkWorkload {
    private BenchmarkWorkload() {}
    public static final String PYTHON = """
        def mesh_quote(price_cents, quantity, discount_bps, operations):
            price_cents = int(price_cents)
            quantity = int(quantity)
            discount_bps = int(discount_bps)
            operations = int(operations)
            checksum = 0
            for i in range(operations):
                q = quantity + i % 5
                checksum += (price_cents * q * (10000 - discount_bps) + 5000) // 10000
            return checksum
        """;

    public record Input(long priceCents, int quantity, int discountBps, int operations) {
        public Input {
            if (priceCents < 0 || priceCents > 100_000_000L || quantity < 1 || quantity > 10000
                    || discountBps < 0 || discountBps > 10000 || !validOperations(operations))
                throw new IllegalArgumentException("Benchmark requires price 0–1,000,000, quantity 1–10,000, discount 0–100% and 1, 100 or 1,000 operations");
        }
    }
    public record Sample(long checksumCents, double workMs) {}

    public static boolean validOperations(int n) { return n == 1 || n == 100 || n == 1000; }

    public static Input fromPrice(double price, int quantity, double discount, int operations) {
        if (!Double.isFinite(price) || !Double.isFinite(discount) || price < 0 || discount < 0 || discount > 100)
            throw new IllegalArgumentException("Invalid benchmark price or discount");
        try {
            long cents = BigDecimal.valueOf(price).movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
            int bps = BigDecimal.valueOf(discount).movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).intValueExact();
            return new Input(cents, quantity, bps, operations);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("Benchmark price and discount must have at most two decimal places");
        }
    }

    public static long quoteCents(Input in, int quantity) {
        return (in.priceCents() * quantity * (10000L - in.discountBps()) + 5000L) / 10000L;
    }

    public static long checksum(Input in) {
        long total = 0;
        for (int i = 0; i < in.operations(); i++) total += quoteCents(in, in.quantity() + i % 5);
        return total;
    }

    public static Sample javaSample(Input in) {
        long start = System.nanoTime();
        long value = checksum(in);
        return new Sample(value, (System.nanoTime() - start) / 1_000_000.0);
    }
}
