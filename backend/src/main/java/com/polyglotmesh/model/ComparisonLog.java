package com.polyglotmesh.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "comparison_logs")
public class ComparisonLog {
    @Id public String id;
    public Instant createdAt;
    public double graalAverageMs;
    public double restAverageMs;
    public int iterations;
    public boolean equalResults;
    // Nullable columns preserve existing v1 rows in H2.
    public String benchmarkVersion;
    public Double httpPythonAverageMs;
    public Integer operations;
    public String productId;
    public Integer quantity;
    public Double discountPercent;
    protected ComparisonLog() {}
    public ComparisonLog(String id, Instant createdAt, double graalAverageMs,
                         double restAverageMs, int iterations, boolean equalResults) {
        this.id = id; this.createdAt = createdAt; this.graalAverageMs = graalAverageMs;
        this.restAverageMs = restAverageMs; this.iterations = iterations;
        this.equalResults = equalResults;
    }
}
