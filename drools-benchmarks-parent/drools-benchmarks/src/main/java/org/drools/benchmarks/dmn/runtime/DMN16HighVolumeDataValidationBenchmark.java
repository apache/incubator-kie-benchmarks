/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 * 
 *  http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License. 
 */

package org.drools.benchmarks.dmn.runtime;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.drools.benchmarks.dmn.util.DMNUtil;
import org.kie.api.KieServices;
import org.kie.api.io.Resource;
import org.kie.api.io.ResourceType;
import org.kie.dmn.api.core.DMNContext;
import org.kie.dmn.api.core.DMNModel;
import org.kie.dmn.api.core.DMNResult;
import org.kie.dmn.api.core.DMNRuntime;
import org.kie.dmn.core.compiler.ExecModelCompilerOption;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

import static org.drools.benchmarks.dmn.util.DynamicTypeUtils.entry;
import static org.drools.benchmarks.dmn.util.DynamicTypeUtils.mapOf;

/**
 * High-Volume DMN 1.6 Data Validation Benchmark.
 * Simulates high-throughput evaluation over wide rows (50+ attributes), exercising:
 * - 50 FEEL literal-expression / decision-table validation decisions (Val_01..Val_50)
 * - 10 DMN 1.6 boxed-expression decisions (Val_51..Val_60): boxed context, conditional, filter,
 *   for, some, every, BKM invocations (one BKM body is a boxed context) and nested boxed contexts
 * - 27 decisions (Val_61..Val_87): date/time/duration, ranges, instance of, list/number/string/context
 *   built-ins, relation, boxed list, boxed function, decision service, BKM chain, typed result and
 *   four decision tables (UNIQUE 40 rules, COLLECT, PRIORITY, RULE ORDER)
 * - Nested Boxed Contexts and Boxed Conditional logic
 * - DMN 1.6 Boxed Iterators (for, some, every)
 * - FEEL Filter expressions (items[ item.amount > 0 and item.status = "POSTED" ])
 * - Business Knowledge Model (BKM) invocations with string and list processing
 * - Decision Table evaluation and final report consolidation
 */
@BenchmarkMode(Mode.AverageTime)
@State(Scope.Benchmark)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 10, time = 1, timeUnit = TimeUnit.SECONDS)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class DMN16HighVolumeDataValidationBenchmark {

    private Resource dmnResource;
    private DMNRuntime dmnRuntime;
    private DMNModel dmnModel;

    @Param({"true", "false"})
    private boolean useExecModelCompiler;

    /**
     * Rows per batch operation. 250 rows are enough to hit every rule of the 40-rule decision table
     * (Val_84) and keep each operation short; a larger batch does not improve statistical precision.
     */
    @Param({"250"})
    private int batchSize;

    /**
     * Number of additional, unreferenced TOP-LEVEL input variables per row. The DMN runtime copies every
     * top-level variable into a new FEEL evaluation context for each literal expression, so wide rows
     * with unused data (as reported in apache/incubator-kie#6870) are only reproduced when these are
     * top-level and not nested inside the "Metadata" map.
     */
    @Param({"0", "100"})
    private int extraTopLevelInputs;

    private static final String[] TIERS = {"STANDARD", "PREMIUM", "VIP", "ENTERPRISE"};

    private List<DMNContext> prebuiltContexts;
    private DMNContext singleRowContext;

    @Setup(Level.Trial)
    public void setupResource() throws IOException {
        System.setProperty(ExecModelCompilerOption.PROPERTY_NAME, Boolean.toString(useExecModelCompiler));
        dmnResource = KieServices.get().getResources()
                .newClassPathResource("dmn/dmn16_high_volume_validation.dmn")
                .setResourceType(ResourceType.DMN);
        dmnRuntime = DMNUtil.getDMNRuntimeWithResources(false, dmnResource);
        dmnModel = dmnRuntime.getModel("https://kie.apache.org/dmn/dmn16_high_volume_validation", "DMN16 High Volume Data Validation");
        System.clearProperty(ExecModelCompilerOption.PROPERTY_NAME);

        // Pre-build test rows to simulate high-throughput stream
        prebuiltContexts = new ArrayList<>(batchSize);
        for (int i = 0; i < batchSize; i++) {
            prebuiltContexts.add(createWideRowContext(dmnRuntime, i, extraTopLevelInputs));
        }
        singleRowContext = createWideRowContext(dmnRuntime, 42, extraTopLevelInputs);
    }

    @Benchmark
    public DMNResult evaluateSingleRow() {
        return dmnRuntime.evaluateAll(dmnModel, singleRowContext);
    }

    @Benchmark
    public void evaluateBatchRows(Blackhole bh) {
        for (int i = 0; i < batchSize; i++) {
            bh.consume(dmnRuntime.evaluateAll(dmnModel, prebuiltContexts.get(i)));
        }
    }

    /**
     * Builds a wide input row with 50+ attributes including customer data,
     * nested transactions, tags, scores, and unreferenced metadata.
     */
    private static DMNContext createWideRowContext(DMNRuntime runtime, int index, int extraTopLevelInputs) {
        DMNContext context = runtime.newContext();

        // Customer object (15+ fields)
        Map<String, Object> customer = mapOf(
                entry("id", "CUST-" + (100000 + index)),
                entry("firstName", "John" + index),
                entry("middleName", "Alexander"),
                entry("lastName", "Doe" + (index % 100)),
                entry("description", "Customer profile with valid status and standard KYC verified"),
                entry("accountCode", (index % 2 == 0 ? "A" : "B") + "100" + (index % 10)),
                entry("email", "john.doe." + index + "@enterprise-service.org"),
                entry("phone", "+1-555-019" + (index % 1000)),
                entry("addressLine1", "100 Innovation Way Suite " + (index % 50)),
                entry("addressLine2", "Building " + ((index % 5) + 1)),
                entry("city", "Raleigh"),
                entry("state", "NC"),
                entry("postalCode", "27601"),
                entry("country", index % 7 == 0 ? "CA" : "US"),
                entry("tier", TIERS[index % TIERS.length]),
                entry("status", "ACTIVE"),
                entry("kycLevel", new BigDecimal(3)),
                entry("yearsActive", new BigDecimal((index % 20) + 1))
        );

        // Transactions list (3 items, 5 fields each = 15 fields)
        List<Map<String, Object>> transactions = Arrays.asList(
                mapOf(
                        entry("id", "TX-1-" + index),
                        entry("amount", new BigDecimal("150.50")),
                        entry("status", "POSTED"),
                        entry("country", "US"),
                        entry("flag", false)
                ),
                mapOf(
                        entry("id", "TX-2-" + index),
                        entry("amount", new BigDecimal("3200.00")),
                        entry("status", "POSTED"),
                        entry("country", "US"),
                        entry("flag", false)
                ),
                mapOf(
                        entry("id", "TX-3-" + index),
                        entry("amount", new BigDecimal(index % 50 == 0 ? "12500.00" : "450.00")),
                        entry("status", "POSTED"),
                        entry("country", index % 50 == 0 ? "GB" : "US"),
                        entry("flag", false)
                )
        );

        // Tags list (6 fields)
        List<String> tags = Arrays.asList("FINANCE", "RETAIL", "DOMESTIC", "VERIFIED", "RETAIL", "DOMESTIC");

        // Numeric scores (5 fields)
        List<BigDecimal> scores = Arrays.asList(
                new BigDecimal(680 + (index % 100)),
                new BigDecimal(720 + (index % 80)),
                new BigDecimal(690 + (index % 110))
        );

        // Unreferenced spare metadata simulating realistic wide enterprise records (15+ fields)
        Map<String, Object> metadata = new HashMap<>();
        for (int m = 1; m <= 15; m++) {
            metadata.put("metaField" + m, "metadata_value_" + m + "_" + index);
            metadata.put("metaNumeric" + m, new BigDecimal(m * 100 + index));
        }

        context.set("Customer", customer);
        context.set("Transactions", transactions);
        context.set("Tags", tags);
        context.set("Scores", scores);
        context.set("Metadata", metadata);
        context.set("Account", createAccount(index));
        for (int e = 1; e <= extraTopLevelInputs; e++) {
            context.set("UnusedInput" + e, (e % 2 == 0) ? "unused_value_" + e + "_" + index : new BigDecimal(e * 10 + index));
        }

        return context;
    }

    /**
     * Account data with date, time, date-and-time, days-and-time duration and years-and-months duration values.
     */
    private static Map<String, Object> createAccount(int index) {
        return mapOf(
                entry("openedOn", LocalDate.of(2018, 1, 1).plusDays(index % 2000)),
                entry("lastLogin", ZonedDateTime.of(2025, 6, 1 + (index % 28), 9, 30, 0, 0, ZoneOffset.UTC)),
                entry("loginTime", LocalTime.of(7 + (index % 14), 15, 0)),
                entry("sessionDuration", Duration.ofMinutes(5 + (index % 200))),
                entry("tenure", Period.of(index % 10, index % 12, 0))
        );
    }

    public static void main(String[] args) throws Exception {
        DMN16HighVolumeDataValidationBenchmark benchmark = new DMN16HighVolumeDataValidationBenchmark();
        benchmark.useExecModelCompiler = false;
        benchmark.batchSize = 10;
        benchmark.extraTopLevelInputs = 100;
        benchmark.setupResource();

        DMNResult singleResult = benchmark.evaluateSingleRow();
        System.out.println("Single Row Evaluation Result: " + singleResult.getContext().getAll());

        long start = System.currentTimeMillis();
        for (int i = 0; i < 1000; i++) {
            benchmark.evaluateSingleRow();
        }
        long duration = System.currentTimeMillis() - start;
        System.out.println("1,000 rows evaluated in " + duration + " ms (" + (duration / 1000.0) + " ms/op)");
    }
}
