package org.igv.bench;

import jdk.jfr.consumer.RecordedClass;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedMethod;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordingFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses a Java Flight Recorder (.jfr) recording into a compact diagnostic digest
 * focused on org.igv.* hotspots (CPU, allocations, lock contention, I/O).
 */
public final class JfrDigest {

    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            System.err.println("Usage: JfrDigest <path-to-profile.jfr>");
            System.exit(1);
        }
        Path jfrPath = Path.of(args[0]);

        Map<String, Long> cpuByIgvFrame = new HashMap<>();
        long totalCpuSamples = 0;

        Map<String, Long> allocBytesBySite = new HashMap<>();
        long totalAllocBytes = 0;

        Map<String, Long> lockMsBySite = new HashMap<>();
        Map<String, Long> ioCountBySite = new HashMap<>();

        try (RecordingFile rf = new RecordingFile(jfrPath)) {
            while (rf.hasMoreEvents()) {
                RecordedEvent ev = rf.readEvent();
                String name = ev.getEventType().getName();
                switch (name) {
                    case "jdk.ExecutionSample" -> {
                        totalCpuSamples++;
                        String site = firstIgvFrame(ev.getStackTrace());
                        if (site != null) {
                            cpuByIgvFrame.merge(site, 1L, Long::sum);
                        }
                    }
                    case "jdk.ObjectAllocationSample", "jdk.ObjectAllocationInNewTLAB", "jdk.ObjectAllocationOutsideTLAB" -> {
                        long bytes = ev.hasField("weight") ? ev.getLong("weight")
                                : (ev.hasField("tlabSize") ? ev.getLong("tlabSize")
                                : (ev.hasField("allocationSize") ? ev.getLong("allocationSize") : 0L));
                        totalAllocBytes += bytes;
                        String site = firstIgvFrame(ev.getStackTrace());
                        if (site != null) {
                            RecordedClass cls = ev.getClass("objectClass");
                            String typeName = cls != null ? simpleName(cls.getName()) : "?";
                            allocBytesBySite.merge(site + " [" + typeName + "]", bytes, Long::sum);
                        }
                    }
                    case "jdk.JavaMonitorEnter" -> {
                        long durMs = ev.getDuration().toMillis();
                        String site = firstIgvFrame(ev.getStackTrace());
                        if (site != null && durMs > 0) {
                            lockMsBySite.merge(site, durMs, Long::sum);
                        }
                    }
                    case "jdk.FileRead", "jdk.SocketRead", "jdk.SocketWrite" -> {
                        String site = firstIgvFrame(ev.getStackTrace());
                        if (site != null) {
                            ioCountBySite.merge(name.substring(4) + " @ " + site, 1L, Long::sum);
                        }
                    }
                    default -> {
                    }
                }
            }
        }

        System.out.println("=== JFR DIAGNOSTIC DIGEST ===");
        System.out.printf("CPU samples: %d | Total sampled allocs: %.1f MB%n%n",
                totalCpuSamples, totalAllocBytes / (1024.0 * 1024.0));

        System.out.println("--- TOP CPU HOTSPOTS (org.igv.*) ---");
        List<Map.Entry<String, Long>> topCpu = topN(cpuByIgvFrame, 10);
        for (int i = 0; i < topCpu.size(); i++) {
            var e = topCpu.get(i);
            double pct = totalCpuSamples > 0 ? (100.0 * e.getValue() / totalCpuSamples) : 0.0;
            System.out.printf("%2d. %5.1f%%  %s (%d samples)%n", i + 1, pct, e.getKey(), e.getValue());
        }

        System.out.println("\n--- TOP ALLOCATION HOTSPOTS (org.igv.*) ---");
        List<Map.Entry<String, Long>> topAlloc = topN(allocBytesBySite, 10);
        for (int i = 0; i < topAlloc.size(); i++) {
            var e = topAlloc.get(i);
            double mb = e.getValue() / (1024.0 * 1024.0);
            double pct = totalAllocBytes > 0 ? (100.0 * e.getValue() / totalAllocBytes) : 0.0;
            System.out.printf("%2d. %6.1f MB (%4.1f%%)  %s%n", i + 1, mb, pct, e.getKey());
        }

        if (!lockMsBySite.isEmpty()) {
            System.out.println("\n--- TOP LOCK CONTENTION (org.igv.*) ---");
            for (var e : topN(lockMsBySite, 5)) {
                System.out.printf("  %d ms  %s%n", e.getValue(), e.getKey());
            }
        }

        if (!ioCountBySite.isEmpty()) {
            System.out.println("\n--- TOP I/O SITES (org.igv.*) ---");
            for (var e : topN(ioCountBySite, 5)) {
                System.out.printf("  %d events  %s%n", e.getValue(), e.getKey());
            }
        }
    }

    private static String firstIgvFrame(RecordedStackTrace st) {
        if (st == null) return null;
        for (RecordedFrame f : st.getFrames()) {
            RecordedMethod m = f.getMethod();
            if (m == null || m.getType() == null) continue;
            String cls = m.getType().getName();
            if (cls.startsWith("org.igv.") && !cls.startsWith("org.igv.bench.")) {
                int line = f.getLineNumber();
                return simpleName(cls) + "." + m.getName() + (line > 0 ? ":" + line : "");
            }
        }
        return null;
    }

    private static String simpleName(String fqcn) {
        int idx = fqcn.lastIndexOf('.');
        return idx >= 0 ? fqcn.substring(idx + 1) : fqcn;
    }

    private static List<Map.Entry<String, Long>> topN(Map<String, Long> map, int n) {
        return map.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()))
                .limit(n)
                .toList();
    }
}
