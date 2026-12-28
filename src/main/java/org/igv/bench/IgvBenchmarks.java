package org.igv.bench;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.infra.Blackhole;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@State(Scope.Benchmark)
public class IgvBenchmarks {

    private BenchScenarios scenarios;

    @Setup(Level.Trial)
    public void setup() throws IOException {
        scenarios = new BenchScenarios();
        scenarios.startLocalHttpServer();
    }

    @TearDown(Level.Trial)
    public void tearDown() {
        if (scenarios != null) {
            scenarios.stopLocalHttpServer();
        }
    }

    @Benchmark
    public void samParseLongReads(Blackhole bh) {
        bh.consume(scenarios.parseLongReadAlignments());
    }

    @Benchmark
    public void packShortAlignments(Blackhole bh) {
        bh.consume(scenarios.packShortAlignments());
    }

    @Benchmark
    public void countShortCoverage(Blackhole bh) {
        bh.consume(scenarios.countShortCoverage());
    }

    @Benchmark
    public void renderShortReadsZoomed(Blackhole bh) {
        BufferedImage img = scenarios.renderShortReadsZoomed();
        bh.consume(img.getRGB(600, 100));
    }

    @Benchmark
    public void renderLongReadsZoomed(Blackhole bh) {
        BufferedImage img = scenarios.renderLongReadsZoomed();
        bh.consume(img.getRGB(600, 100));
    }

    @Benchmark
    public void parseDenseGtf(Blackhole bh) {
        bh.consume(scenarios.parseDenseGtf());
    }

    @Benchmark
    public void httpHeaderLookups(Blackhole bh) throws IOException {
        bh.consume(scenarios.httpHeaderLookups(50));
    }

    @Benchmark
    public void packSparseAlignments(Blackhole bh) {
        bh.consume(scenarios.packSparseAlignments());
    }

    @Benchmark
    public void packDenseFeatures(Blackhole bh) {
        bh.consume(scenarios.packDenseFeatures());
    }

    @Benchmark
    public void renderFeatureTrack(Blackhole bh) {
        BufferedImage img = scenarios.renderFeatureTrack();
        bh.consume(img.getRGB(600, 10));
    }

    @Benchmark
    public void renderHeatmap(Blackhole bh) {
        BufferedImage img = scenarios.renderHeatmap();
        bh.consume(img.getRGB(600, 50));
    }

    @Benchmark
    public void renderBarChart(Blackhole bh) {
        BufferedImage img = scenarios.renderBarChart();
        bh.consume(img.getRGB(600, 60));
    }

    @Benchmark
    public void compressionDecompress(Blackhole bh) {
        bh.consume(scenarios.compressionDecompress());
    }

    @Benchmark
    public void parseBed(Blackhole bh) {
        bh.consume(scenarios.parseBed());
    }

    @Benchmark
    public void parseGff3(Blackhole bh) {
        bh.consume(scenarios.parseGff3());
    }

    @Benchmark
    public void parsePsl(Blackhole bh) {
        bh.consume(scenarios.parsePsl());
    }

    @Benchmark
    public void renderLineplot(Blackhole bh) {
        BufferedImage img = scenarios.renderLineplot();
        bh.consume(img.getRGB(600, 50));
    }

    @Benchmark
    public void renderPoints(Blackhole bh) {
        BufferedImage img = scenarios.renderPoints();
        bh.consume(img.getRGB(600, 50));
    }

    @Benchmark
    public void packLongAlignments(Blackhole bh) {
        bh.consume(scenarios.packLongAlignments());
    }

    @Benchmark
    public void countLongCoverage(Blackhole bh) {
        bh.consume(scenarios.countLongCoverage());
    }

    @Benchmark
    public void featureUtilsSearch(Blackhole bh) {
        bh.consume(scenarios.featureUtilsSearch());
    }

    @Benchmark
    public void spliceJunctions(Blackhole bh) {
        bh.consume(scenarios.spliceJunctions());
    }

    @Benchmark
    public void renderFeatureDensity(Blackhole bh) {
        BufferedImage img = scenarios.renderFeatureDensity();
        bh.consume(img.getRGB(600, 40));
    }

    @Benchmark
    public void renderJunctions(Blackhole bh) {
        BufferedImage img = scenarios.renderJunctions();
        bh.consume(img.getRGB(600, 75));
    }

    @Benchmark
    public void renderCytoband(Blackhole bh) {
        BufferedImage img = scenarios.renderCytoband();
        bh.consume(img.getRGB(600, 20));
    }

    @Benchmark
    public void sparseCoverage(Blackhole bh) {
        bh.consume(scenarios.sparseCoverage());
    }

    @Benchmark
    public void genomeAliasLookup(Blackhole bh) {
        bh.consume(scenarios.genomeAliasLookup());
    }

    @Benchmark
    public void readStats(Blackhole bh) {
        bh.consume(scenarios.readStats());
    }

    @Benchmark
    public void baseModParsing(Blackhole bh) {
        bh.consume(scenarios.baseModParsing());
    }

    @Benchmark
    public void parseVcf(Blackhole bh) {
        bh.consume(scenarios.parseVcf());
    }

    @Benchmark
    public void parseWig(Blackhole bh) {
        bh.consume(scenarios.parseWig());
    }

    @Benchmark
    public void parseNarrowPeak(Blackhole bh) {
        bh.consume(scenarios.parseNarrowPeak());
    }

    @Benchmark
    public void parseRefFlat(Blackhole bh) {
        bh.consume(scenarios.parseRefFlat());
    }

    @Benchmark
    public void readTdfTiles(Blackhole bh) throws IOException {
        bh.consume(scenarios.readTdfTiles());
    }

    @Benchmark
    public void dataTrackInViewRange(Blackhole bh) {
        bh.consume(scenarios.dataTrackInViewRange());
    }

    @Benchmark
    public void colorStopScaleLookup(Blackhole bh) {
        bh.consume(scenarios.colorStopScaleLookup());
    }

    @Benchmark
    public void parseDgv(Blackhole bh) {
        bh.consume(scenarios.parseDgv());
    }

    @Benchmark
    public void parseWigFixedStep(Blackhole bh) {
        bh.consume(scenarios.parseWigFixedStep());
    }

    @Benchmark
    public void intervalTreeQuery(Blackhole bh) {
        bh.consume(scenarios.intervalTreeQuery());
    }

    @Benchmark
    public void reverseComplement(Blackhole bh) {
        bh.consume(scenarios.reverseComplement());
    }

    @Benchmark
    public void colorUtilitiesParse(Blackhole bh) {
        bh.consume(scenarios.colorUtilitiesParse());
    }

    @Benchmark
    public void fastaGetSeq(Blackhole bh) {
        bh.consume(scenarios.fastaGetSeq());
    }

    @Benchmark
    public void filterElementTest(Blackhole bh) {
        bh.consume(scenarios.filterElementTest());
    }

    @Benchmark
    public void parseRepMask(Blackhole bh) {
        bh.consume(scenarios.parseRepMask());
    }

    @Benchmark
    public void computeReadingFrames(Blackhole bh) {
        bh.consume(scenarios.computeReadingFrames());
    }

    @Benchmark
    public void renderGeneTrackExons(Blackhole bh) {
        BufferedImage img = scenarios.renderGeneTrackExons();
        bh.consume(img.getRGB(600, 10));
    }

    @Benchmark
    public void parseLocus(Blackhole bh) {
        bh.consume(scenarios.parseLocus());
    }

    @Benchmark
    public void samUtilsCigar(Blackhole bh) {
        bh.consume(scenarios.samUtilsCigar());
    }

    @Benchmark
    public void fileUtilsRelPath(Blackhole bh) {
        bh.consume(scenarios.fileUtilsRelPath());
    }

    @Benchmark
    public void tdfWriteTile(Blackhole bh) throws IOException {
        bh.consume(scenarios.tdfWriteTile());
    }

    @Benchmark
    public void md5Checksum(Blackhole bh) throws Exception {
        bh.consume(scenarios.md5Checksum());
    }

    @Benchmark
    public void dataTrackAverageScore(Blackhole bh) {
        bh.consume(scenarios.dataTrackAverageScore());
    }

    @Benchmark
    public void dataTrackGetRegionScore(Blackhole bh) {
        bh.consume(scenarios.dataTrackGetRegionScore());
    }
}
