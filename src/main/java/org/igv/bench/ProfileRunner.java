package org.igv.bench;

import java.io.IOException;

/**
 * Executes all benchmark scenarios in a short steady-state loop under Java Flight Recorder
 * so JfrDigest can extract CPU, allocation, lock, and I/O hotspots.
 */
public final class ProfileRunner {

    public static void main(String[] args) throws IOException {
        BenchScenarios s = new BenchScenarios();
        s.startLocalHttpServer();
        try {
            // Brief warmup
            for (int i = 0; i < 2; i++) {
                runPass(s);
            }
            // Profiled steady-state passes
            long t0 = System.nanoTime();
            for (int i = 0; i < 8; i++) {
                runPass(s);
            }
            long ms = (System.nanoTime() - t0) / 1_000_000L;
            System.out.println("ProfileRunner completed 8 steady-state passes in " + ms + " ms");
        } finally {
            s.stopLocalHttpServer();
        }
    }

    private static void runPass(BenchScenarios s) throws IOException {
        s.parseLongReadAlignments();
        s.packShortAlignments();
        s.countShortCoverage();
        s.renderShortReadsZoomed();
        s.renderLongReadsZoomed();
        s.parseDenseGtf();
        s.httpHeaderLookups(30);
        s.packSparseAlignments();
        s.packDenseFeatures();
        s.renderFeatureTrack();
        s.renderHeatmap();
        s.renderBarChart();
        s.compressionDecompress();
        s.parseBed();
        s.parseGff3();
        s.parsePsl();
        s.renderLineplot();
        s.renderPoints();
        s.packLongAlignments();
        s.countLongCoverage();
        s.featureUtilsSearch();
        s.spliceJunctions();
        s.renderFeatureDensity();
        s.renderJunctions();
        s.renderCytoband();
        s.sparseCoverage();
        s.genomeAliasLookup();
        s.readStats();
        s.baseModParsing();
        s.parseVcf();
        s.parseWig();
        s.parseNarrowPeak();
        s.parseRefFlat();
        s.readTdfTiles();
        s.dataTrackInViewRange();
        s.colorStopScaleLookup();
        s.parseDgv();
        s.parseWigFixedStep();
        s.intervalTreeQuery();
        s.reverseComplement();
        s.colorUtilitiesParse();
        s.fastaGetSeq();
        s.filterElementTest();
        s.parseRepMask();
        s.computeReadingFrames();
        s.renderGeneTrackExons();
        s.parseLocus();
        s.samUtilsCigar();
        s.fileUtilsRelPath();
        s.tdfWriteTile();
        s.dataTrackAverageScore();
        s.dataTrackGetRegionScore();
    }
}
