# Apache KIE DMN & FEEL Engine Benchmarking Guide

This guide explains how to build, run, profile, and create benchmarks for the Apache KIE **DMN (Decision Model and Notation)** and **FEEL (Friendly Enough Expression Language)** execution and compilation engine.

---

## 1. DMN Benchmark Structure

DMN benchmarks are located under `org.drools.benchmarks.dmn.*` and categorized by engine subsystem:

| Package | Purpose & Focus Area | Key Benchmark Classes |
| :--- | :--- | :--- |
| `org.drools.benchmarks.dmn.runtime` | High-volume & transactional DMN decision model evaluation | `DMN16HighVolumeDataValidationBenchmark`<br>`DMNEvaluateDecisionTableBenchmark`<br>`DMNEvaluateDecisionBenchmark`<br>`DMNEvaluateContextBenchmark`<br>`DMNEvaluateBKModelBenchmark` |
| `org.drools.benchmarks.dmn.feel` | Microbenchmarks for FEEL expressions, functions, and runtime context | `EvaluationContextImplBenchmark`<br>`FEELConditionAndLoopBenchmark`<br>`FEELListFilteringBenchmark`<br>`feel.functions.*`, `feel.datetime.*` |
| `org.drools.benchmarks.dmn.buildtime` | DMN XML parsing, semantic validation, and `DMNRuntime` compilation | `DMNBuildComplexDMNModelBenchmark`<br>`DMNBuildDecisionTableBenchmark`<br>`DMNBuildKJarBenchmark` |
| `org.drools.benchmarks.dmn.example` | End-to-end industry standard DMN models | `DMNCH11ExampleBenchmark` (DMN Spec Chapter 11 Loan Approval) |
| `org.drools.benchmarks.dmn.codegen` | Pre-compiled / executable model code generation | `PrequalificationCodegenBenchmark`<br>`ImportedModelCodegenBenchmark` |
| `org.drools.benchmarks.dmn.efesto` | Efesto compilation and runtime integration | `DMNCompilationDecisionBenchmark`<br>`DMNEvaluateDecisionBenchmark` |

DMN XML models are stored in:
`drools-benchmarks-parent/drools-benchmarks/src/main/resources/dmn/`

---

## 2. Building the Benchmark Suite

From the repository root or `drools-benchmarks-parent/drools-benchmarks`:

```bash
mvn clean install -DskipTests
```

This compiles the benchmarks, runs JMH annotation processing, and outputs the executable JAR:
`drools-benchmarks-parent/drools-benchmarks/target/drools-benchmarks.jar`

---

## 3. Running DMN Benchmarks

### 3.1. High-Volume DMN 1.6 Data Validation Benchmark
Measures high-volume data validation (87 decisions over wide enterprise records). This is the single reference model for DMN engine measurements: 50 FEEL literal / decision-table rules, 10 DMN 1.6 boxed-expression decisions, and 27 decisions covering date/time/duration, ranges, list/number/string/context built-ins, relation, boxed list and function, a decision service, a BKM chain and four more decision tables (UNIQUE with 40 rules, COLLECT, PRIORITY, RULE ORDER). See section 4.5 for the DMN 1.6 features it covers.
The `extraTopLevelInputs` parameter (`0` or `100`) adds that many unreferenced top-level input variables per row, to reproduce wide, partly unused payloads:

```bash
# Single-threaded baseline (1 fork, 5 warmup, 10 measurement iterations)
java -jar drools-benchmarks-parent/drools-benchmarks/target/drools-benchmarks.jar \
  -jvmArgs "-Xms8g -Xmx8g -XX:+UseG1GC" \
  -f 1 -wi 5 -i 10 \
  org.drools.benchmarks.dmn.runtime.DMN16HighVolumeDataValidationBenchmark
```

### 3.2. Multi-Threaded Concurrency Testing
Evaluate thread-safety, lock contention, and GC allocation pressure under concurrent worker threads:

```bash
# 4 concurrent worker threads
java -jar drools-benchmarks-parent/drools-benchmarks/target/drools-benchmarks.jar \
  -jvmArgs "-Xms8g -Xmx8g -XX:+UseG1GC" \
  -t 4 -f 1 -wi 5 -i 10 \
  org.drools.benchmarks.dmn.runtime.DMN16HighVolumeDataValidationBenchmark
```

### 3.3. Running All DMN Runtime or FEEL Benchmarks
You can use wildcards to run entire packages and export results:

```bash
# Run all DMN runtime benchmarks and export results to CSV
java -jar drools-benchmarks-parent/drools-benchmarks/target/drools-benchmarks.jar \
  -jvmArgs "-Xms8g -Xmx8g" \
  -foe true -rf csv -rff dmn-runtime-results.csv \
  "org.drools.benchmarks.dmn.runtime.*"

# Run all FEEL function microbenchmarks
java -jar drools-benchmarks-parent/drools-benchmarks/target/drools-benchmarks.jar \
  -jvmArgs "-Xms4g -Xmx4g" \
  -f 1 -wi 3 -i 5 \
  "org.drools.benchmarks.dmn.feel.functions.*"
```

---

## 4. Baseline Reference Results (DMN 1.6 High-Volume Benchmark)

The following baseline measurements were gathered using [`DMN16HighVolumeDataValidationBenchmark`](runtime/DMN16HighVolumeDataValidationBenchmark.java) evaluating wide enterprise records (50+ attributes) across the **original 50 validation decisions** (before decisions 51-60 and `extraTopLevelInputs` were added) on **Apple Silicon (M-series / ARM64)**. These numbers are not comparable with runs of the current 87-decision model:

### 4.1. Single Row Latency (`evaluateSingleRow`)
*Average execution time per wide record (lower is better)*

| Version / Engine State | JDK 17 (Temurin 17.0.20) | JDK 21 (Temurin 21.0.10) | JDK 25 (Temurin 25.0.3) | Improvement vs 10.2.0 |
| :--- | :---: | :---: | :---: | :---: |
| **Drools 10.2.0** *(Baseline)* | **330.86 µs/op** | **326.07 µs/op** | **292.29 µs/op** | — |
| **Drools 999-SNAPSHOT** *(with `matches()` fix)* | **195.44 µs/op** | **183.70 µs/op** | **159.49 µs/op** | **+40.9% to +45.4% faster** |

---

### 4.2. Batch Throughput (`evaluateBatchRows`, 1,000 Rows)
*Average time per 1,000-row batch evaluation (lower is better)*

*These runs used `batchSize=1000`. The benchmark now defaults to `batchSize=250`, so rerun it before comparing against these numbers.*

| Version / Engine State | JDK 17 (Temurin 17.0.20) | JDK 21 (Temurin 21.0.10) | JDK 25 (Temurin 25.0.3) | Improvement vs 10.2.0 |
| :--- | :---: | :---: | :---: | :---: |
| **Drools 10.2.0** *(Baseline)* | **331.91 ms/op** | **313.20 ms/op** | **278.57 ms/op** | — |
| **Drools 999-SNAPSHOT** *(with `matches()` fix)* | **196.92 ms/op** | **194.88 ms/op** | **165.07 ms/op** | **+37.8% to +40.7% faster** |

---

### 4.3. Workload Profile & Decision Breakdown
In [`dmn16_high_volume_validation.dmn`](../../../../../resources/dmn/dmn16_high_volume_validation.dmn), **`matches()` is only called in 4 places** (3 of the original 50 decisions, plus the `ValidateStringAttributes` BKM that `Val_39_BkmIdentityValidation` calls):
* **Regex Pattern Matching (4 decisions)**:
  * Email validation inside the BKM `ValidateStringAttributes`
  * First name alphabetic validation (`Val_02_FirstNameFormat`)
  * Direct email validation (`Val_04_EmailFormat`)
  * US 5-digit postal code validation (`Val_09_PostalCodeFormat`)
* **Everything else**:
  * **String functions**: `starts with()`, `ends with()`, `contains()`, `string length()`, `substring()`, `upper case()`.
  * **List processing & aggregations**: `count()`, `sum()`, `mean()`, `max()`, `min()`, `distinct values()`, `list contains()`.
  * **DMN 1.6 Iterators & Filters**: `every x in ... satisfies`, `some x in ...`, `for tx in ... return`, and boxed filter predicates (`Transactions[ amount > 0 and status = "POSTED" ]`).
  * **Math, Logic & Tables**: `decimal()`, numeric ranges (`[600..850]`), multi-branch boxed contexts, BKMs, and decision tables.

---

### 4.4. Analysis: Optimization Potential for Other FEEL Functions

Even though `matches()` is only called 4 times per row, compiling un-cached regex patterns across 100,000 rows generated over 400,000 transient `Pattern` and syntax tree objects. A similar optimization potential exists across other FEEL subsystems:

1. **String Manipulation (`replace()`, `split()`)**:
   * *Status*: Recompiles regex patterns dynamically on each invocation unless cached.
   * *Opportunity*: Extending pattern caching to `replace()` and `split()` provides an estimated **20%–30% latency reduction** on string-heavy rule sets.
2. **List & Set Operations (`distinct values()`, `union()`, `intersect()`)**:
   * *Status*: Default collection sizing triggers multiple `ArrayList` and `HashSet` array resizes (10 $\to$ 16 $\to$ 32) when processing transaction lists.
   * *Opportunity*: Pre-sizing collections based on `input.size()` and using fast-path equality checks yields **5%–10% lower latency** and **15% fewer heap allocations**.
3. **Temporal Parsers (`date()`, `date and time()`, `duration()`)**:
   * *Status*: Relies on full `DateTimeFormatter` parsing chains with multi-pattern fallback logic.
   * *Opportunity*: Fast-path parsing for standard ISO-8601 strings (`YYYY-MM-DD`, `YYYY-MM-DDTHH:mm:ss`) reduces temporal parsing latency by **10%–20%**.
4. **Context & Scope Cloning (Core Engine Architecture)**:
   * *Root Cause*: `EvaluationContextImpl.getAllValues()` eagerly copies the `RootExecutionFrame` (containing all built-in FEEL function symbols) into every local evaluation map.
   * *Projected Impact*: Eliminating static frame copying via parent-delegating scopes was projected to give a further 25%-35% latency and 40%-50% allocation reduction. Measured on the 87-decision model with the first implementation (`RootExecutionFrame` no longer copied), the gain was about 5-7% fewer allocations and roughly 3-10% lower latency, so treat the projection as an upper bound that was not reached.

---

### 4.5. DMN 1.6 Features Covered by the Reference Model
The model has 87 decisions, 6 inputs (`Customer`, `Transactions`, `Tags`, `Scores`, `Metadata`, `Account`) and 4 BKMs. Rows contain dates, times and durations, and the customer tier and country vary by row so that all 40 rules of the large decision table are hit.

| DMN 1.6 area | Decisions |
| :--- | :--- |
| Literal expressions | `Val_01` to `Val_50` and entries inside the boxed expressions |
| Boxed context (incl. nested) | `Val_51`, `Val_60`, `Val_71` to `Val_74`, body of `ComputeRiskBreakdown` |
| Boxed conditional / filter / `for` / `some` / `every` | `Val_52` / `Val_53` / `Val_54` / `Val_56` / `Val_55` |
| Boxed invocation, BKM chain | `Val_57` to `Val_59`, `Val_82` (`AdjustedScore` calls `ComputeFinancialScore`) |
| Relation, boxed list, boxed function | `Val_76` and `Val_77`, `Val_78`, `Val_79` and `Val_80` |
| Decision service | `ScoringService`, invoked by `Val_81` |
| Decision tables | FIRST (`Val_46`, 4 rules), UNIQUE (`Val_84`, 40 rules x 4 inputs), COLLECT with SUM (`Val_85`, 12 rules), PRIORITY (`Val_86`, 8 rules), RULE ORDER (`Val_87`, 6 rules) |
| Type constraints | `allowedValues` on `tRiskGrade` (result type of `Val_83`) |
| Date, time, durations | `Val_61` to `Val_67`, `Val_74` |
| Ranges, `instance of` | `Val_68`, `Val_69`, `Val_70` |
| List, number, string, context, conversion functions | `Val_71` to `Val_75` |

Not covered: imports, `now()` / `today()` (not repeatable), and some rarely used built-ins and range functions (`list replace`, `round half down`, `log`, `exp`, `odd`, `is`, `day of year`, `month of year`, `week of year`, `met by`, `overlaps before`, `overlaps after`, `finishes`, `finished by`, `starts`, `started by`).

Each `@Param` combination takes about 1 ms per row (6 inputs) to 1.5 ms per row (`extraTopLevelInputs=100`, i.e. 106 inputs). `batchSize` defaults to 250. `useExecModelCompiler` runs both `true` and `false`, so a default run executes every other combination twice; add `-p useExecModelCompiler=false` to run only the interpreted path.

---

## 5. Profiling & Diagnostics

### 5.1. GC Allocation Profiling (`-prof gc`)
Inspect memory churn (bytes allocated per operation and allocation rate in MB/s):

```bash
java -jar drools-benchmarks-parent/drools-benchmarks/target/drools-benchmarks.jar \
  -prof gc \
  -f 1 -wi 3 -i 5 \
  org.drools.benchmarks.dmn.runtime.DMN16HighVolumeDataValidationBenchmark
```

### 5.2. CPU & Allocation Flamegraphs (`-prof async`)
Generate interactive HTML flamegraphs to detect engine hot spots:

```bash
# CPU Flamegraph
java -jar drools-benchmarks-parent/drools-benchmarks/target/drools-benchmarks.jar \
  -jvmArgs "-Xms8g -Xmx8g" \
  -prof async:output=flamegraph;dir=./flamegraphs \
  -f 1 -wi 3 -i 5 \
  org.drools.benchmarks.dmn.runtime.DMN16HighVolumeDataValidationBenchmark
```

---

## 6. Writing a New DMN Benchmark

Follow this template when adding new DMN benchmarks:

```java
package org.drools.benchmarks.dmn.runtime;

import java.util.concurrent.TimeUnit;
import org.drools.benchmarks.common.AbstractBenchmark;
import org.drools.benchmarks.dmn.util.DMNUtil;
import org.kie.dmn.api.core.DMNContext;
import org.kie.dmn.api.core.DMNModel;
import org.kie.dmn.api.core.DMNResult;
import org.kie.dmn.api.core.DMNRuntime;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

@State(Scope.Benchmark)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class MyNewDMNBenchmark extends AbstractBenchmark {

    private DMNRuntime dmnRuntime;
    private DMNModel dmnModel;
    private DMNContext dmnContext;

    @Setup(Level.Trial)
    public void setupModelAndData() {
        // 1. Compile DMN Model once outside the measurement loop
        dmnRuntime = DMNUtil.getDMNRuntimeWithResources(false,
                DMNUtil.getResource("dmn/my_decision_model.dmn"));
        dmnModel = dmnRuntime.getModel(
                "https://kie.apache.org/dmn/_my_model_namespace",
                "MyDecisionModel");

        // 2. Pre-generate input context to avoid measuring test data generation
        dmnContext = dmnRuntime.newContext();
        dmnContext.set("InputDataName", "InputValue");
    }

    @Benchmark
    public DMNResult evaluateModel() {
        // Return result or consume via Blackhole to prevent dead-code elimination
        return dmnRuntime.evaluateAll(dmnModel, dmnContext);
    }
}
```

### Best Practices:
1. **Scope Trial Setup**: Compile the `DMNRuntime` and `DMNModel` in `@Setup(Level.Trial)` under `@State(Scope.Benchmark)` so that concurrent threads share the runtime instance, exactly as in production.
2. **Pre-generate Input Data**: Never generate or parse test data (JSON, CSV, Maps) inside the `@Benchmark` method; do it in `@Setup`.
3. **Consume Output**: Ensure every `@Benchmark` method returns the `DMNResult` or sends it to a JMH `Blackhole` to avoid JIT dead-code elimination.

---

## 7. IDE Debugging Tips

To debug a benchmark in IntelliJ IDEA or Eclipse:
1. Install the **JMH Java Microbenchmark Harness** IDE plugin.
2. Enable annotation processing in your IDE settings.
3. Pass `-Djmh.forks=0` in the VM options or add `@Fork(0)` to the benchmark class during debugging so it runs directly in the IDE process.
