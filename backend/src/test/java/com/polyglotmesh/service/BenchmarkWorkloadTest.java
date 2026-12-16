package com.polyglotmesh.service;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BenchmarkWorkloadTest {
    @Test void singleQuoteMatchesDemo() {
        var input = BenchmarkWorkload.fromPrice(1500, 2, 10, 1);
        assertEquals(270000L, BenchmarkWorkload.checksum(input));
    }
    @Test void batchUsesDeterministicQuantitiesAndIntegerCents() {
        var input = BenchmarkWorkload.fromPrice(1500, 2, 10, 100);
        assertEquals(54000000L, BenchmarkWorkload.checksum(input));
        assertEquals(540000000L, BenchmarkWorkload.checksum(BenchmarkWorkload.fromPrice(1500, 2, 10, 1000)));
        assertEquals(1L, BenchmarkWorkload.checksum(BenchmarkWorkload.fromPrice(0.01, 1, 50, 1)));
        assertEquals(0L, BenchmarkWorkload.checksum(BenchmarkWorkload.fromPrice(1500, 2, 100, 100)));
    }
    @Test void boundsPreventUnboundedAndInexactWork() {
        assertThrows(IllegalArgumentException.class, () -> BenchmarkWorkload.fromPrice(1500, 2, 10, 99));
        assertThrows(IllegalArgumentException.class, () -> BenchmarkWorkload.fromPrice(1500, 2, Double.NaN, 1));
        assertThrows(IllegalArgumentException.class, () -> BenchmarkWorkload.fromPrice(1500.001, 2, 10, 1));
        assertThrows(IllegalArgumentException.class, () -> BenchmarkWorkload.fromPrice(1500, 0, 10, 1));
        assertThrows(IllegalArgumentException.class, () -> BenchmarkWorkload.fromPrice(1_000_001, 1, 10, 1));
        assertTrue(BenchmarkWorkload.checksum(BenchmarkWorkload.fromPrice(1_000_000, 10000, 0, 1000)) < (1L << 53));
    }
    @Test void timingStatisticsUseMeasuredSamplesOnly() {
        var stats = ComparisonService.summarize("test", "test", List.of(4.0, 1.0, 9.0, 2.0),
            List.of(0.1, 0.2, 0.3, 0.4), 100.0, 270000L, 0);
        assertEquals(4.0, stats.averageMs());
        assertEquals(2.0 + 1.0, stats.medianMs());
        assertEquals(1.0, stats.minMs());
        assertEquals(9.0, stats.maxMs());
        assertEquals(9.0, stats.p95Ms());
        assertEquals(100.0, stats.firstCallMs());
        assertEquals(0.25, stats.workAverageMs(), 1e-9);
        assertEquals(List.of(4.0, 1.0, 9.0, 2.0), stats.sampleMs());
    }
    @Test void singletonPercentileIsDefined() {
        var stats = ComparisonService.summarize("test", "test", List.of(3.0), List.of(1.0), 4.0, 0, 1);
        assertEquals(3.0, stats.medianMs());
        assertEquals(3.0, stats.p95Ms());
        assertEquals(1, stats.mismatches());
    }
}
