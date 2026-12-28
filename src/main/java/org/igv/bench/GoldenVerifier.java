package org.igv.bench;

import htsjdk.tribble.Feature;
import org.igv.alignment.Alignment;
import org.igv.alignment.AlignmentBlock;
import org.igv.alignment.DenseAlignmentCounts;
import org.igv.alignment.PackedAlignments;
import org.igv.alignment.Row;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Records or verifies SHA-256 golden checksums for rendered pixels and core data structures
 * so performance optimizations cannot silently alter output correctness.
 */
public final class GoldenVerifier {

    public static final Path GOLDEN_FILE = Path.of("golden", "baseline.properties");

    public static void main(String[] args) throws Exception {
        boolean record = args.length > 0 && "--record".equals(args[0]);
        BenchScenarios scenarios = new BenchScenarios();
        Map<String, String> actual = computeAllChecksums(scenarios);

        if (record) {
            Files.createDirectories(GOLDEN_FILE.getParent());
            Properties props = new Properties();
            props.putAll(actual);
            try (OutputStream out = Files.newOutputStream(GOLDEN_FILE)) {
                props.store(out, "Golden checksums recorded from base branch (seed=" + SyntheticDataGenerator.SEED + ")");
            }
            System.out.println("Recorded golden checksums to " + GOLDEN_FILE);
            actual.forEach((k, v) -> System.out.println("  " + k + " = " + v));
            return;
        }

        if (!Files.exists(GOLDEN_FILE)) {
            System.err.println("ERROR: Golden file not found: " + GOLDEN_FILE + ". Run --record first.");
            System.exit(2);
        }

        Properties expected = new Properties();
        try (InputStream in = Files.newInputStream(GOLDEN_FILE)) {
            expected.load(in);
        }

        int failures = 0;
        for (Map.Entry<String, String> entry : actual.entrySet()) {
            String key = entry.getKey();
            String exp = expected.getProperty(key);
            String act = entry.getValue();
            if (!act.equals(exp)) {
                System.err.println("MISMATCH [" + key + "]: expected=" + exp + " actual=" + act);
                failures++;
            } else {
                System.out.println("OK [" + key + "] = " + (act.length() > 16 ? act.substring(0, 16) + "..." : act));
            }
        }
        if (failures > 0) {
            System.err.println("GOLDEN VERIFICATION FAILED (" + failures + " mismatches)");
            System.exit(1);
        }
        System.out.println("GOLDEN VERIFICATION PASSED (" + actual.size() + " checks)");
    }

    private static Map<String, String> computeAllChecksums(BenchScenarios s) throws Exception {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("sam_parse_long", hashAlignments(s.parseLongReadAlignments()));
        map.put("pack_short", hashPacked(s.packShortAlignments()));
        map.put("coverage_short", hashCounts(s.countShortCoverage(), 20_000, 70_000));
        map.put("render_short_zoomed_pixels", hashImage(s.renderShortReadsZoomed()));
        map.put("render_long_zoomed_pixels", hashImage(s.renderLongReadsZoomed()));
        map.put("gff_parse", hashFeatures(s.parseDenseGtf()));
        map.put("pack_sparse", hashPacked(s.packSparseAlignments()));
        map.put("pack_features_dense", hashFeatureRows(s.packDenseFeatures()));
        map.put("render_feature_pixels", hashImage(s.renderFeatureTrack()));
        map.put("render_heatmap_pixels", hashImage(s.renderHeatmap()));
        map.put("render_barchart_pixels", hashImage(s.renderBarChart()));
        map.put("compression_decompress", String.valueOf(s.compressionDecompress()));
        map.put("bed_parse", hashFeatures(s.parseBed()));
        map.put("gff3_parse", hashFeatures(s.parseGff3()));
        map.put("psl_parse", hashFeatures(s.parsePsl()));
        map.put("render_lineplot_pixels", hashImage(s.renderLineplot()));
        map.put("render_points_pixels", hashImage(s.renderPoints()));
        map.put("pack_long", hashPacked(s.packLongAlignments()));
        map.put("coverage_long", hashCounts(s.countLongCoverage(), 20_000, 90_000));
        map.put("feature_utils_search", String.valueOf(s.featureUtilsSearch()));
        map.put("splice_junctions", hashJunctions(s.spliceJunctions()));
        map.put("render_feature_density_pixels", hashImage(s.renderFeatureDensity()));
        map.put("render_junctions_pixels", hashImage(s.renderJunctions()));
        map.put("render_cytoband_pixels", hashImage(s.renderCytoband()));
        map.put("sparse_coverage", String.valueOf(s.sparseCoverage()));
        map.put("genome_alias_lookup", String.valueOf(s.genomeAliasLookup()));
        map.put("read_stats", String.valueOf(s.readStats()));
        map.put("base_mod_parsing", String.valueOf(s.baseModParsing()));
        map.put("vcf_parse", String.valueOf(s.parseVcf()));
        map.put("wig_parse", String.valueOf(s.parseWig()));
        map.put("narrowpeak_parse", hashFeatures(s.parseNarrowPeak()));
        map.put("refflat_parse", hashFeatures(s.parseRefFlat()));
        map.put("tdf_tiles_read", String.valueOf(s.readTdfTiles()));
        map.put("datatrack_inview_range", String.valueOf(s.dataTrackInViewRange()));
        map.put("colorstop_scale_lookup", String.valueOf(s.colorStopScaleLookup()));
        map.put("dgv_parse", hashFeatures(s.parseDgv()));
        map.put("wig_fixedstep_parse", String.valueOf(s.parseWigFixedStep()));
        map.put("interval_tree_query", String.valueOf(s.intervalTreeQuery()));
        map.put("reverse_complement", String.valueOf(s.reverseComplement()));
        map.put("color_utilities_parse", String.valueOf(s.colorUtilitiesParse()));
        map.put("fasta_get_seq", String.valueOf(s.fastaGetSeq()));
        map.put("filter_element_test", String.valueOf(s.filterElementTest()));
        map.put("repmask_parse", hashFeatures(s.parseRepMask()));
        map.put("compute_reading_frames", String.valueOf(s.computeReadingFrames()));
        map.put("render_gene_exons_pixels", hashImage(s.renderGeneTrackExons()));
        map.put("locus_parse", String.valueOf(s.parseLocus()));
        map.put("sam_utils_cigar", String.valueOf(s.samUtilsCigar()));
        map.put("file_utils_relpath", String.valueOf(s.fileUtilsRelPath()));
        map.put("tdf_write_tile", String.valueOf(s.tdfWriteTile()));
        map.put("md5_checksum", s.md5Checksum());
        map.put("datatrack_avg_score", String.valueOf(s.dataTrackAverageScore()));
        map.put("datatrack_region_score", String.valueOf(s.dataTrackGetRegionScore()));
        return map;
    }

    private static String hashFeatureRows(
            List<org.igv.track.PackedFeatures<org.igv.feature.IGVFeature>.FeatureRow> rows) throws NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        ByteBuffer buf = ByteBuffer.allocate(12);
        for (int r = 0; r < rows.size(); r++) {
            for (var f : rows.get(r).getFeatures()) {
                buf.clear();
                buf.putInt(r);
                buf.putInt(f.getStart());
                buf.putInt(f.getEnd());
                md.update(buf.array());
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static String hashImage(BufferedImage img) throws NoSuchAlgorithmException {
        int w = img.getWidth();
        int h = img.getHeight();
        int[] pixels = img.getRGB(0, 0, w, h, null, 0, w);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        ByteBuffer buf = ByteBuffer.allocate(4 * w);
        for (int y = 0; y < h; y++) {
            buf.clear();
            for (int x = 0; x < w; x++) {
                buf.putInt(pixels[y * w + x]);
            }
            md.update(buf.array());
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static String hashAlignments(List<Alignment> alignments) throws NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        ByteBuffer buf = ByteBuffer.allocate(16);
        for (Alignment al : alignments) {
            AlignmentBlock[] blocks = al.getAlignmentBlocks();
            buf.clear();
            buf.putInt(al.getAlignmentStart());
            buf.putInt(al.getAlignmentEnd());
            buf.putInt(blocks == null ? 0 : blocks.length);
            buf.putInt(al.getMappingQuality());
            md.update(buf.array());
            if (blocks != null) {
                for (AlignmentBlock b : blocks) {
                    buf.clear();
                    buf.putInt(b.getStart());
                    buf.putInt(b.getEnd());
                    buf.putInt(b.getLength());
                    buf.putInt(b.isSoftClip() ? 1 : 0);
                    md.update(buf.array());
                }
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static String hashPacked(PackedAlignments packed) throws NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        ByteBuffer buf = ByteBuffer.allocate(12);
        for (List<Row> rows : packed.values()) {
            for (int r = 0; r < rows.size(); r++) {
                Row row = rows.get(r);
                for (Alignment al : row.getAlignments()) {
                    buf.clear();
                    buf.putInt(r);
                    buf.putInt(al.getAlignmentStart());
                    buf.putInt(al.getAlignmentEnd());
                    md.update(buf.array());
                }
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static String hashCounts(DenseAlignmentCounts counts, int start, int end) throws NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] bases = {'A', 'C', 'G', 'T', 'N'};
        ByteBuffer buf = ByteBuffer.allocate(24);
        for (int pos = start; pos < end; pos++) {
            buf.clear();
            buf.putInt(counts.getTotalCount(pos));
            for (byte b : bases) {
                buf.putInt(counts.getCount(pos, b));
            }
            md.update(buf.array());
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static String hashFeatures(List<Feature> features) throws NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        ByteBuffer buf = ByteBuffer.allocate(8);
        for (Feature f : features) {
            buf.clear();
            buf.putInt(f.getStart());
            buf.putInt(f.getEnd());
            md.update(buf.array());
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static String hashJunctions(List<org.igv.feature.SpliceJunctionFeature> junctions) throws NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        ByteBuffer buf = ByteBuffer.allocate(16);
        for (var j : junctions) {
            buf.clear();
            buf.putInt(j.getStart());
            buf.putInt(j.getEnd());
            buf.putInt(j.getJunctionDepth());
            buf.putInt(j.getStrand().ordinal());
            md.update(buf.array());
        }
        return HexFormat.of().formatHex(md.digest());
    }
}
