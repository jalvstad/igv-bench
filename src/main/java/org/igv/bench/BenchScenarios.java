package org.igv.bench;

import com.sun.net.httpserver.HttpServer;
import htsjdk.samtools.SAMFileHeader;
import htsjdk.samtools.SAMRecord;
import htsjdk.samtools.SAMSequenceRecord;
import htsjdk.samtools.SamReader;
import htsjdk.samtools.SamReaderFactory;
import htsjdk.samtools.ValidationStringency;
import org.igv.alignment.Alignment;
import org.igv.alignment.AlignmentCounts;
import org.igv.alignment.AlignmentDataManager;
import org.igv.alignment.AlignmentInterval;
import org.igv.alignment.AlignmentPacker;
import org.igv.alignment.AlignmentRenderer;
import org.igv.alignment.AlignmentTrack;
import org.igv.alignment.DenseAlignmentCounts;
import org.igv.alignment.PackedAlignments;
import org.igv.alignment.ReadStats;
import org.igv.alignment.RenderOptions;
import org.igv.alignment.Row;
import org.igv.alignment.SAMAlignment;
import org.igv.alignment.SparseAlignmentCounts;
import org.igv.alignment.SpliceJunctionHelper;
import org.igv.alignment.SpliceJunctionTrack;
import org.igv.alignment.mods.BaseModificationSet;
import org.igv.alignment.mods.BaseModificationUtils;
import org.igv.feature.BasicFeature;
import org.igv.data.BasicScore;
import org.igv.feature.Cytoband;
import org.igv.feature.FeatureUtils;
import org.igv.feature.IGVFeature;
import org.igv.feature.LocusScore;
import org.igv.feature.SpliceJunctionFeature;
import org.igv.feature.Strand;
import org.igv.feature.genome.ChromAliasManager;
import org.igv.feature.genome.Genome;
import org.igv.feature.genome.GenomeManager;
import org.igv.feature.tribble.GFFCodec;
import org.igv.feature.tribble.IGVBEDCodec;
import org.igv.feature.tribble.PSLCodec;
import org.igv.renderer.BarChartRenderer;
import org.igv.renderer.ContinuousColorScale;
import org.igv.renderer.CytobandRenderer;
import org.igv.renderer.DataRange;
import org.igv.renderer.FeatureDensityRenderer;
import org.igv.renderer.HeatmapRenderer;
import org.igv.renderer.IGVFeatureRenderer;
import org.igv.renderer.LineplotRenderer;
import org.igv.renderer.PointsRenderer;
import org.igv.renderer.SpliceJunctionRenderer;
import org.igv.track.DataTrack;
import org.igv.track.FeatureTrack;
import org.igv.track.LoadedDataInterval;
import org.igv.track.PackedFeatures;
import org.igv.track.PackedFeaturesBenchHelper;
import org.igv.track.RenderContext;
import org.igv.track.Track;
import org.igv.ui.panel.ReferenceFrame;
import org.igv.util.CompressionUtils;
import org.igv.util.HttpUtils;
import org.igv.util.ResourceLocator;
import htsjdk.tribble.Feature;
import htsjdk.variant.variantcontext.VariantContext;
import htsjdk.variant.vcf.VCFCodec;
import org.igv.data.WiggleDataset;
import org.igv.data.WiggleParser;
import org.igv.feature.tribble.EncodePeakCodec;
import org.igv.feature.tribble.UCSCGeneTableCodec;
import org.igv.renderer.ColorStopScale;
import org.igv.tdf.TdfTileBenchHelper;
import org.igv.track.Range;
import org.igv.variant.vcf.VCFVariant;
import org.igv.feature.genome.SeqUtils;
import org.igv.feature.tribble.DGVCodec;
import org.igv.ui.color.ColorUtilities;
import org.igv.util.index.Interval;
import org.igv.util.index.IntervalTree;
import org.igv.feature.Exon;
import org.igv.feature.genome.fasta.FastaIndexedSequence;
import org.igv.feature.tribble.REPMaskCodec;
import org.igv.util.FilterElement;
import org.igv.alignment.reader.SamUtils;
import org.igv.feature.Locus;
import org.igv.track.RegionScoreType;
import org.igv.util.FileUtils;
import org.igv.util.MD5Checksum;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.Executors;

/**
 * Shared headless IGV setup and workload scenarios used by JMH, JFR profiling,
 * and golden-output verification.
 */
public final class BenchScenarios {

    public static final int IMG_WIDTH = 1200;
    public static final int IMG_HEIGHT = 800;
    public static final int VIEW_START = 40_000;
    public static final int VIEW_END = 40_150;

    public final Genome genome;
    public final List<SAMRecord> shortSamRecords;
    public final List<SAMRecord> longSamRecords;
    public final List<Alignment> shortAlignments;
    public final List<Alignment> longAlignments;
    public final List<String> gtfLines;

    public final AlignmentInterval shortInterval;
    public final AlignmentInterval longInterval;
    public final PackedAlignments shortPacked;
    public final PackedAlignments longPacked;
    public final AlignmentCounts shortCounts;
    public final AlignmentCounts longCounts;

    public final AlignmentTrack shortTrack;
    public final AlignmentTrack longTrack;
    public final AlignmentRenderer shortRenderer;
    public final AlignmentRenderer longRenderer;
    public final RenderOptions renderOptions;
    public final ReferenceFrame zoomedFrame;

    // Extended scenarios (v2)
    public final AlignmentInterval sparseInterval;
    public final List<IGVFeature> denseFeatures;
    public final List<IGVFeature> renderFeatures;
    public final FeatureTrack featureTrack;
    public final IGVFeatureRenderer featureRenderer;
    public final DataTrack heatmapTrack;
    public final HeatmapRenderer heatmapRenderer;
    public final List<LocusScore> heatmapScores;
    public final ReferenceFrame heatmapFrame;
    public final DataTrack barChartTrack;
    public final BarChartRenderer barChartRenderer;
    public final List<LocusScore> barChartScores;
    public final byte[][] compressedChunks;

    // Extended scenarios (v3)
    public final List<String> bedLines;
    public final List<String> gff3Lines;
    public final List<String> pslLines;
    public final LineplotRenderer lineplotRenderer;
    public final PointsRenderer pointsRenderer;
    public final double[] featureSearchPositions;
    public final List<Alignment> splicedAlignments;

    // Extended scenarios (v4)
    public final FeatureDensityRenderer featureDensityRenderer;
    public final SpliceJunctionRenderer spliceJunctionRenderer;
    public final List<IGVFeature> renderJunctionFeatures;
    public final ReferenceFrame junctionFrame;
    public final FeatureTrack junctionTrack;
    public final CytobandRenderer cytobandRenderer;
    public final List<Cytoband> cytobands;
    public final ReferenceFrame cytobandFrame;
    public final ChromAliasManager chromAliasManager;
    public final String[] aliasQueries;
    public final byte[][] baseModSeqs;
    public final String[] baseModMmTags;
    public final byte[][] baseModMlArrays;

    // Extended scenarios (v5)
    public final List<String> vcfHeaderLines;
    public final List<String> vcfDataLines;
    public final ResourceLocator wigLocator;
    public final List<String> narrowPeakLines;
    public final List<String> refFlatLines;
    public final byte[] tdfFixedBytes;
    public final byte[] tdfVaryBytes;
    public final byte[] tdfBedBytes;
    public final DataTrack inViewTrack;
    public final ReferenceFrame[] inViewFrames;
    public final ColorStopScale colorStopScale;
    public final double[] colorStopValues;

    // Extended scenarios (v6)
    public final List<String> dgvLines;
    public final ResourceLocator wigFixedStepLocator;
    public final IntervalTree intervalTree;
    public final int[] itQueryStarts;
    public final int[] itQueryEnds;
    public final char[] dnaChars;
    public final String[] colorStrings;

    // Extended scenarios (v7)
    public final FastaIndexedSequence fastaSeq;
    public final int[] fastaStarts;
    public final FilterElement[] filterElements;
    public final String[] filterValues;
    public final List<String> repMaskLines;
    public final List<BasicFeature> readingFrameGenes;
    public final List<IGVFeature> geneRenderFeatures;
    public final ReferenceFrame geneRenderFrame;

    // Extended scenarios (v8)
    public final String[] locusStrings;
    public final String[] cigarStrings;
    public final int[] tdfWriteStarts;
    public final int[] tdfWriteEnds;
    public final float[][] tdfWriteData;
    public final String[] tdfWriteNames;
    public final int[] avgQueryStarts;

    private HttpServer localServer;
    private java.util.concurrent.ExecutorService localServerExecutor;
    private URL localTestUrl;

    public BenchScenarios() throws IOException {
        System.setProperty("java.awt.headless", "true");
        SyntheticDataGenerator.ensureGenerated(false);

        this.genome = GenomeManager.getInstance().loadGenome(
                SyntheticDataGenerator.REF_FA.toAbsolutePath().toString());

        this.shortSamRecords = readAllRecords(SyntheticDataGenerator.SHORT_BAM);
        this.longSamRecords = readAllRecords(SyntheticDataGenerator.LONG_BAM);
        this.gtfLines = Files.readAllLines(SyntheticDataGenerator.DENSE_GTF, StandardCharsets.UTF_8);

        this.shortAlignments = toAlignments(shortSamRecords);
        this.longAlignments = toAlignments(longSamRecords);

        this.zoomedFrame = new ReferenceFrame("bench");
        this.zoomedFrame.setBounds(0, IMG_WIDTH);
        this.zoomedFrame.jumpTo(SyntheticDataGenerator.CHR, VIEW_START, VIEW_END);

        this.shortCounts = computeCounts(shortAlignments, 20_000, 70_000);
        this.longCounts = computeCounts(longAlignments, 20_000, 90_000);

        this.shortInterval = new AlignmentInterval(SyntheticDataGenerator.CHR, 20_000, 70_000,
                shortAlignments, shortCounts, new SpliceJunctionHelper(), Collections.emptyList(), zoomedFrame);
        this.longInterval = new AlignmentInterval(SyntheticDataGenerator.CHR, 20_000, 90_000,
                longAlignments, longCounts, new SpliceJunctionHelper(), Collections.emptyList(), zoomedFrame);

        ResourceLocator shortLoc = new ResourceLocator(SyntheticDataGenerator.SHORT_BAM.toAbsolutePath().toString());
        ResourceLocator longLoc = new ResourceLocator(SyntheticDataGenerator.LONG_BAM.toAbsolutePath().toString());
        this.shortTrack = new AlignmentTrack(shortLoc, new AlignmentDataManager(shortLoc, genome), genome);
        this.longTrack = new AlignmentTrack(longLoc, new AlignmentDataManager(longLoc, genome), genome);
        this.shortRenderer = new AlignmentRenderer(shortTrack);
        this.longRenderer = new AlignmentRenderer(longTrack);
        this.renderOptions = shortTrack.getRenderOptions();

        AlignmentPacker packer = new AlignmentPacker();
        this.shortPacked = packer.packAlignments(shortInterval, renderOptions, zoomedFrame, Track.DisplayMode.EXPANDED);
        this.longPacked = packer.packAlignments(longInterval, renderOptions, zoomedFrame, Track.DisplayMode.EXPANDED);

        // ---- Extended v2 fixtures (deterministic seed) ----
        SplittableRandom rng = new SplittableRandom(SyntheticDataGenerator.SEED + 100);

        // 1. Sparse alignments across 12 Mb (> 10 Mb threshold -> SparseBucketCollection)
        List<Alignment> sparseList = new ArrayList<>(2_000);
        for (int i = 0; i < 2_000; i++) {
            SAMRecord copy = shortSamRecords.get(i % shortSamRecords.size()).deepCopy();
            int shift = (i / 10) * 60_000; // spread up to 12 Mb
            copy.setAlignmentStart(copy.getAlignmentStart() + shift);
            sparseList.add(new SAMAlignment(copy));
        }
        sparseList.sort(Comparator.comparingInt(Alignment::getStart));
        this.sparseInterval = new AlignmentInterval(SyntheticDataGenerator.CHR, 0, 12_500_000,
                sparseList, shortCounts, new SpliceJunctionHelper(), Collections.emptyList(), zoomedFrame);

        // 2. Dense overlapping features for PackedFeatures.packFeatures
        this.denseFeatures = new ArrayList<>(3_000);
        for (int i = 0; i < 3_000; i++) {
            int s = 1_000 + rng.nextInt(30_000);
            int e = s + 400 + rng.nextInt(4_000);
            BasicFeature bf = new BasicFeature(SyntheticDataGenerator.CHR, s, e,
                    (i & 1) == 0 ? Strand.POSITIVE : Strand.NEGATIVE);
            bf.setName("F_" + i);
            this.denseFeatures.add(bf);
        }
        this.denseFeatures.sort(Comparator.comparingInt(IGVFeature::getStart));

        // 3. Features with exons & strand arrows for IGVFeatureRenderer
        this.renderFeatures = new ArrayList<>(200);
        for (int i = 0; i < 200; i++) {
            int s = VIEW_START - 20 + (i % 50) * 3;
            int e = s + 40 + (i % 20);
            BasicFeature bf = new BasicFeature(SyntheticDataGenerator.CHR, s, e,
                    (i & 1) == 0 ? Strand.POSITIVE : Strand.NEGATIVE);
            bf.setName("G_" + i);
            this.renderFeatures.add(bf);
        }
        this.featureTrack = new FeatureTrack((ResourceLocator) null, "Bench Features");
        this.featureTrack.setDisplayMode(Track.DisplayMode.EXPANDED);
        this.featureRenderer = new IGVFeatureRenderer();

        // 4. Heatmap scores with continuous color gradient (2000 scores)
        this.heatmapScores = new ArrayList<>(2_000);
        for (int i = 0; i < 2_000; i++) {
            int s = 1_000 + i * 20;
            this.heatmapScores.add(new BasicScore(s, s + 20, (float) rng.nextDouble() * 100.0f));
        }
        this.heatmapFrame = new ReferenceFrame("heatmap");
        this.heatmapFrame.setBounds(0, IMG_WIDTH);
        this.heatmapFrame.jumpTo(SyntheticDataGenerator.CHR, 1_000, 41_000);
        this.heatmapTrack = new DataTrack(null, "bench_heatmap") {
            @Override
            public LoadedDataInterval<List<LocusScore>> getSummaryScores(String chr, int startLocation, int endLocation, int zoom) {
                return new LoadedDataInterval<>(chr, startLocation, endLocation, zoom, heatmapScores);
            }
        };
        this.heatmapTrack.setDataRange(new DataRange(0, 50, 100));
        this.heatmapTrack.setColorScale(new ContinuousColorScale(0, 50, 100, Color.BLUE, Color.WHITE, Color.RED));
        this.heatmapRenderer = new HeatmapRenderer();

        // 5. BarChart / XYPlot scores (2000 scores, exercises XYPlotRenderer)
        this.barChartScores = new ArrayList<>(2_000);
        for (int i = 0; i < 2_000; i++) {
            int s = 1_000 + i * 20;
            this.barChartScores.add(new BasicScore(s, s + 20, (float) (rng.nextDouble() * 4.0 - 2.0)));
        }
        this.barChartTrack = new DataTrack(null, "bench_barchart") {
            @Override
            public LoadedDataInterval<List<LocusScore>> getSummaryScores(String chr, int startLocation, int endLocation, int zoom) {
                return new LoadedDataInterval<>(chr, startLocation, endLocation, zoom, barChartScores);
            }
        };
        this.barChartTrack.setDataRange(new DataRange(-2, 0, 2));
        this.barChartRenderer = new BarChartRenderer();

        // 6. Realistic compressed zlib chunks (like BigWig/BigBed/Hi-C)
        CompressionUtils cu = new CompressionUtils();
        this.compressedChunks = new byte[16][];
        for (int i = 0; i < compressedChunks.length; i++) {
            byte[] raw = new byte[32_768];
            for (int j = 0; j < raw.length; j++) {
                raw[j] = (byte) ((j % 4 == 0) ? (i + j / 16) : rng.nextInt(16));
            }
            compressedChunks[i] = cu.compress(raw);
        }

        // ---- Extended v3 fixtures (independent deterministic seeds) ----
        // 7. Synthetic BED12 lines (20,000 rows, exons + mix of quoted/unquoted names)
        SplittableRandom bedRng = new SplittableRandom(SyntheticDataGenerator.SEED + 200);
        this.bedLines = new ArrayList<>(20_000);
        for (int i = 0; i < 20_000; i++) {
            int s = 1_000 + bedRng.nextInt(180_000);
            int blocks = 3 + bedRng.nextInt(4);
            int[] sizes = new int[blocks];
            int[] starts = new int[blocks];
            int cursor = 0;
            StringBuilder sbSizes = new StringBuilder();
            StringBuilder sbStarts = new StringBuilder();
            for (int b = 0; b < blocks; b++) {
                sizes[b] = 80 + bedRng.nextInt(180);
                starts[b] = cursor;
                if (b > 0) {
                    sbSizes.append(',');
                    sbStarts.append(',');
                }
                sbSizes.append(sizes[b]);
                sbStarts.append(starts[b]);
                cursor += sizes[b] + 100 + bedRng.nextInt(300);
            }
            int e = s + cursor;
            String name = (i % 5 == 0) ? "\"BED_" + i + "\"" : "BED_" + i;
            char strand = (i & 1) == 0 ? '+' : '-';
            this.bedLines.add(SyntheticDataGenerator.CHR + "\t" + s + "\t" + e + "\t" + name
                    + "\t" + (100 + (i % 900)) + "\t" + strand + "\t" + s + "\t" + e
                    + "\t0,128,255\t" + blocks + "\t" + sbSizes + "\t" + sbStarts);
        }

        // 8. Synthetic GFF3 lines (20,000 rows with multi-attribute col 9)
        SplittableRandom gff3Rng = new SplittableRandom(SyntheticDataGenerator.SEED + 300);
        this.gff3Lines = new ArrayList<>(20_000);
        for (int i = 0; i < 20_000; i++) {
            int s = 1_000 + gff3Rng.nextInt(180_000);
            int e = s + 150 + gff3Rng.nextInt(600);
            char strand = (i & 1) == 0 ? '+' : '-';
            int geneIdx = i / 4;
            this.gff3Lines.add(SyntheticDataGenerator.CHR + "\tsynth\texon\t" + s + "\t" + e
                    + "\t.\t" + strand + "\t0\tID=exon_" + i + ";Parent=tx_" + geneIdx
                    + ";Name=EX_" + i + ";Note=synth%20note%20" + (i % 17));
        }

        // 9. Synthetic 21-column PSL lines (10,000 rows, 5-8 blocks each)
        SplittableRandom pslRng = new SplittableRandom(SyntheticDataGenerator.SEED + 400);
        this.pslLines = new ArrayList<>(10_000);
        for (int i = 0; i < 10_000; i++) {
            int blocks = 5 + pslRng.nextInt(4);
            int tStart = 1_000 + pslRng.nextInt(170_000);
            int qCursor = 0;
            int tCursor = tStart;
            int matches = 0;
            StringBuilder sbSizes = new StringBuilder();
            StringBuilder sbQStarts = new StringBuilder();
            StringBuilder sbTStarts = new StringBuilder();
            for (int b = 0; b < blocks; b++) {
                int len = 40 + pslRng.nextInt(80);
                if (b > 0) {
                    sbSizes.append(',');
                    sbQStarts.append(',');
                    sbTStarts.append(',');
                }
                sbSizes.append(len);
                sbQStarts.append(qCursor);
                sbTStarts.append(tCursor);
                matches += len;
                qCursor += len;
                tCursor += len + 50 + pslRng.nextInt(250);
            }
            char strand = (i & 1) == 0 ? '+' : '-';
            int qEnd = qCursor;
            int qSize = qEnd + 10;
            int tEnd = tCursor;
            int tBaseInsert = (tEnd - tStart) - matches;
            this.pslLines.add(matches + "\t2\t0\t0\t0\t0\t" + (blocks - 1) + "\t" + tBaseInsert
                    + "\t" + strand + "\tQ_" + i + "\t" + qSize + "\t0\t" + qEnd
                    + "\t" + SyntheticDataGenerator.CHR + "\t" + SyntheticDataGenerator.CHR_LENGTH
                    + "\t" + tStart + "\t" + tEnd + "\t" + blocks
                    + "\t" + sbSizes + ",\t" + sbQStarts + ",\t" + sbTStarts + ",");
        }

        // 10. Lineplot & Points renderers (reuse barChartTrack / barChartScores / heatmapFrame)
        this.lineplotRenderer = new LineplotRenderer();
        this.pointsRenderer = new PointsRenderer();

        // 11. FeatureUtils search query positions (500 deterministic positions across denseFeatures)
        SplittableRandom searchRng = new SplittableRandom(SyntheticDataGenerator.SEED + 500);
        this.featureSearchPositions = new double[500];
        for (int i = 0; i < featureSearchPositions.length; i++) {
            this.featureSearchPositions[i] = 500 + searchRng.nextInt(34_000);
        }

        // 12. Synthetic spliced alignments (2,500 multi-block CIGARs with N introns & XS/TS tags)
        SplittableRandom juncRng = new SplittableRandom(SyntheticDataGenerator.SEED + 600);
        SAMFileHeader juncHeader = new SAMFileHeader();
        juncHeader.setSortOrder(SAMFileHeader.SortOrder.coordinate);
        juncHeader.addSequence(new SAMSequenceRecord(SyntheticDataGenerator.CHR, SyntheticDataGenerator.CHR_LENGTH));
        this.splicedAlignments = new ArrayList<>(2_500);
        byte[] dummyBases = new byte[140];
        byte[] dummyQuals = new byte[140];
        for (int k = 0; k < dummyBases.length; k++) {
            dummyBases[k] = 'A';
            dummyQuals[k] = 30;
        }
        for (int i = 0; i < 2_500; i++) {
            SAMRecord rec = new SAMRecord(juncHeader);
            rec.setReadName("sj_" + i);
            rec.setReferenceName(SyntheticDataGenerator.CHR);
            int bucket = (i % 50) * 500; // reuse splice sites so junctions merge & accumulate depth
            rec.setAlignmentStart(20_000 + bucket + juncRng.nextInt(15));
            rec.setMappingQuality(60);
            rec.setReadNegativeStrandFlag((i & 1) == 1);
            if ((i % 3) == 0) {
                rec.setCigarString("40M1200N60M500N40M");
                rec.setReadBases(dummyBases);
                rec.setBaseQualities(dummyQuals);
            } else {
                rec.setCigarString("50M500N50M");
                byte[] b100 = new byte[100];
                byte[] q100 = new byte[100];
                System.arraycopy(dummyBases, 0, b100, 0, 100);
                System.arraycopy(dummyQuals, 0, q100, 0, 100);
                rec.setReadBases(b100);
                rec.setBaseQualities(q100);
            }
            if ((i % 2) == 0) {
                rec.setAttribute("XS", (i % 4 == 0) ? "+" : "-");
            }
            this.splicedAlignments.add(new SAMAlignment(rec));
        }

        // ---- Extended v4 fixtures (independent deterministic seeds) ----
        // 13. FeatureDensityRenderer (reuses barChartTrack/barChartScores/heatmapFrame)
        this.featureDensityRenderer = new FeatureDensityRenderer();

        // 14. SpliceJunctionRenderer (200 deterministic SpliceJunctionFeatures)
        SplittableRandom sjRenderRng = new SplittableRandom(SyntheticDataGenerator.SEED + 700);
        this.spliceJunctionRenderer = new SpliceJunctionRenderer();
        this.renderJunctionFeatures = new ArrayList<>(200);
        for (int i = 0; i < 200; i++) {
            int s = 20_000 + sjRenderRng.nextInt(15_000);
            int e = s + 200 + sjRenderRng.nextInt(2_500);
            Strand strand = (i & 1) == 0 ? Strand.POSITIVE : Strand.NEGATIVE;
            SpliceJunctionFeature sj = new SpliceJunctionFeature(SyntheticDataGenerator.CHR, s, e, strand);
            sj.setJunctionDepth(1 + sjRenderRng.nextInt(60));
            sj.setJunctionStart(s + 25);
            sj.setJunctionEnd(e - 25);
            this.renderJunctionFeatures.add(sj);
        }
        this.junctionFrame = new ReferenceFrame("junctions");
        this.junctionFrame.setBounds(0, IMG_WIDTH);
        this.junctionFrame.jumpTo(SyntheticDataGenerator.CHR, 20_000, 38_000);
        this.junctionTrack = new FeatureTrack((ResourceLocator) null, "bench_junctions");
        this.junctionTrack.setDisplayMode(Track.DisplayMode.EXPANDED);

        // 15. CytobandRenderer (100 deterministic bands across chr1)
        this.cytobandRenderer = new CytobandRenderer(false);
        this.cytobands = new ArrayList<>(100);
        String[] stains = {"gneg", "gpos25", "gpos50", "gpos75", "gpos100", "acen"};
        int bandWidth = SyntheticDataGenerator.CHR_LENGTH / 100;
        for (int i = 0; i < 100; i++) {
            int bs = i * bandWidth;
            int be = (i == 99) ? SyntheticDataGenerator.CHR_LENGTH : bs + bandWidth;
            String stain = (i == 49 || i == 50) ? "acen" : stains[i % 5];
            this.cytobands.add(new Cytoband(SyntheticDataGenerator.CHR, bs, be, "p" + i, stain));
        }
        this.cytobandFrame = new ReferenceFrame("cytoband");
        this.cytobandFrame.setBounds(0, IMG_WIDTH);
        this.cytobandFrame.jumpTo(SyntheticDataGenerator.CHR, 0, SyntheticDataGenerator.CHR_LENGTH);

        // 16. ChromAliasManager (alias lookup workload)
        List<String> seqNames = new ArrayList<>();
        for (int c = 1; c <= 22; c++) {
            seqNames.add("chr" + c);
        }
        seqNames.add("chrX");
        seqNames.add("chrY");
        this.chromAliasManager = new ChromAliasManager(seqNames, genome);
        SplittableRandom aliasRng = new SplittableRandom(SyntheticDataGenerator.SEED + 800);
        this.aliasQueries = new String[200];
        String[] candidates = {"chr1", "1", "chr2", "2", "chr10", "10", "chrX", "X", "chrY", "Y", "chrUn_999", "MT"};
        for (int i = 0; i < aliasQueries.length; i++) {
            aliasQueries[i] = candidates[aliasRng.nextInt(candidates.length)];
        }

        // 17. BaseModificationUtils (500 synthetic 1000-bp reads with MM/ML tags)
        SplittableRandom bmRng = new SplittableRandom(SyntheticDataGenerator.SEED + 900);
        int bmCount = 500;
        this.baseModSeqs = new byte[bmCount][1_000];
        this.baseModMmTags = new String[bmCount];
        this.baseModMlArrays = new byte[bmCount][];
        byte[] dna = {'A', 'C', 'G', 'T'};
        for (int i = 0; i < bmCount; i++) {
            byte[] seq = this.baseModSeqs[i];
            int cCount = 0;
            for (int k = 0; k < seq.length; k++) {
                seq[k] = dna[bmRng.nextInt(4)];
                if (seq[k] == 'C') cCount++;
            }
            StringBuilder mm = new StringBuilder("C+m?");
            List<Byte> mlList = new ArrayList<>();
            int skipped = 0;
            for (int c = 0; c < cCount; c++) {
                if (bmRng.nextInt(4) == 0) {
                    mm.append(',').append(skipped);
                    mlList.add((byte) bmRng.nextInt(256));
                    skipped = 0;
                } else {
                    skipped++;
                }
            }
            mm.append(';');
            this.baseModMmTags[i] = mm.toString();
            byte[] ml = new byte[mlList.size()];
            for (int m = 0; m < ml.length; m++) {
                ml[m] = mlList.get(m);
            }
            this.baseModMlArrays[i] = ml;
        }

        // ---- Extended v5 fixtures (independent deterministic seeds) ----
        // 18. Synthetic VCF 4.2 lines (2,000 variants, 4 samples, single & multi-allelic AF/AC/AN)
        this.vcfHeaderLines = List.of(
                "##fileformat=VCFv4.2",
                "##contig=<ID=chr1,length=200000>",
                "##INFO=<ID=AF,Number=A,Type=Float,Description=\"Allele Frequency\">",
                "##INFO=<ID=AC,Number=A,Type=Integer,Description=\"Allele Count\">",
                "##INFO=<ID=AN,Number=1,Type=Integer,Description=\"Total Alleles\">",
                "##FORMAT=<ID=GT,Number=1,Type=String,Description=\"Genotype\">",
                "##FORMAT=<ID=DP,Number=1,Type=Integer,Description=\"Depth\">",
                "#CHROM\tPOS\tID\tREF\tALT\tQUAL\tFILTER\tINFO\tFORMAT\tS1\tS2\tS3\tS4"
        );
        SplittableRandom vcfRng = new SplittableRandom(SyntheticDataGenerator.SEED + 1000);
        this.vcfDataLines = new ArrayList<>(2_000);
        String[] bases = {"A", "C", "G", "T"};
        String[] gts = {"0/0", "0/1", "1/1", "0/1"};
        for (int i = 0; i < 2_000; i++) {
            int pos = 1_000 + i * 80;
            int refIdx = vcfRng.nextInt(4);
            int alt1Idx = (refIdx + 1 + vcfRng.nextInt(3)) & 3;
            int alt2Idx = (alt1Idx + 1) & 3;
            if (alt2Idx == refIdx) {
                alt2Idx = (alt2Idx + 1) & 3;
            }
            String ref = bases[refIdx];
            String alt1 = bases[alt1Idx];
            boolean multi = (i % 4 == 0);
            String alt = multi ? (alt1 + "," + bases[alt2Idx]) : alt1;
            String info = multi
                    ? String.format(java.util.Locale.ROOT, "AF=%.3f,%.3f;AC=%d,%d;AN=8",
                            0.1 + (i % 5) * 0.05, 0.05 + (i % 3) * 0.04, 1 + (i % 3), 1 + (i % 2))
                    : String.format(java.util.Locale.ROOT, "AF=%.3f;AC=%d;AN=8",
                            0.125 + (i % 6) * 0.1, 1 + (i % 6));
            String g1 = gts[vcfRng.nextInt(4)];
            String g2 = gts[vcfRng.nextInt(4)];
            String g3 = gts[vcfRng.nextInt(4)];
            String g4 = gts[vcfRng.nextInt(4)];
            this.vcfDataLines.add("chr1\t" + pos + "\trs" + i + "\t" + ref + "\t" + alt
                    + "\t60\tPASS\t" + info + "\tGT:DP\t"
                    + g1 + ":25\t" + g2 + ":30\t" + g3 + ":18\t" + g4 + ":22");
        }

        // 19. Deterministic local bedGraph file (10,000 lines) for WiggleParser
        Path wigPath = SyntheticDataGenerator.DATA_DIR.resolve("synth_v5.bedGraph");
        if (!Files.exists(wigPath)) {
            Files.createDirectories(wigPath.getParent());
            SplittableRandom wigRng = new SplittableRandom(SyntheticDataGenerator.SEED + 1100);
            StringBuilder wb = new StringBuilder(10_000 * 32);
            wb.append("track type=bedGraph name=\"bench_wig\"\n");
            for (int i = 0; i < 10_000; i++) {
                int s = i * 20;
                int e = s + 20;
                wb.append("chr1\t").append(s).append('\t').append(e).append('\t')
                        .append(String.format(java.util.Locale.ROOT, "%.3f", wigRng.nextDouble() * 50.0))
                        .append('\n');
            }
            Files.writeString(wigPath, wb.toString(), StandardCharsets.UTF_8);
        }
        this.wigLocator = new ResourceLocator(wigPath.toAbsolutePath().toString());

        // 20. Synthetic ENCODE narrowPeak lines (10,000 rows)
        SplittableRandom npRng = new SplittableRandom(SyntheticDataGenerator.SEED + 1200);
        this.narrowPeakLines = new ArrayList<>(10_000);
        for (int i = 0; i < 10_000; i++) {
            int s = 1_000 + npRng.nextInt(180_000);
            int e = s + 200 + npRng.nextInt(800);
            this.narrowPeakLines.add("chr1\t" + s + "\t" + e + "\tpeak_" + i
                    + "\t" + (100 + (i % 900)) + "\t.\t"
                    + (5 + (i % 25)) + ".25\t" + (2 + (i % 12)) + ".5\t"
                    + (1 + (i % 10)) + ".1\t" + ((e - s) / 2));
        }

        // 21. Synthetic 11-column refFlat lines (5,000 transcripts, 4-8 exons each)
        SplittableRandom rfRng = new SplittableRandom(SyntheticDataGenerator.SEED + 1300);
        this.refFlatLines = new ArrayList<>(5_000);
        for (int i = 0; i < 5_000; i++) {
            int txStart = 1_000 + rfRng.nextInt(170_000);
            int exons = 4 + rfRng.nextInt(5);
            int cursor = txStart;
            StringBuilder es = new StringBuilder();
            StringBuilder ee = new StringBuilder();
            for (int b = 0; b < exons; b++) {
                int len = 100 + rfRng.nextInt(200);
                es.append(cursor).append(',');
                ee.append(cursor + len).append(',');
                cursor += len + 150 + rfRng.nextInt(300);
            }
            int txEnd = cursor;
            char strand = (i & 1) == 0 ? '+' : '-';
            this.refFlatLines.add("GENE_" + i + "\tNM_" + i + "\tchr1\t" + strand
                    + "\t" + txStart + "\t" + txEnd + "\t" + (txStart + 20) + "\t" + (txEnd - 20)
                    + "\t" + exons + "\t" + es + "\t" + ee);
        }

        // 22. In-memory binary TDF tiles (1,000 points x 4 samples each)
        SplittableRandom tdfRng = new SplittableRandom(SyntheticDataGenerator.SEED + 1400);
        int tdfPoints = 1_000;
        int tdfSamples = 4;
        float[][] tdfData = new float[tdfSamples][tdfPoints];
        int[] tdfStarts = new int[tdfPoints];
        int[] tdfEnds = new int[tdfPoints];
        String[] tdfNames = new String[tdfPoints];
        for (int p = 0; p < tdfPoints; p++) {
            tdfStarts[p] = 1_000 + p * 25;
            tdfEnds[p] = tdfStarts[p] + 20;
            tdfNames[p] = "R_" + p;
            for (int s = 0; s < tdfSamples; s++) {
                tdfData[s][p] = (float) (tdfRng.nextDouble() * 100.0);
            }
        }
        this.tdfFixedBytes = TdfTileBenchHelper.encodeFixedTile(1_000, 1_000, 20.0, tdfData);
        this.tdfVaryBytes = TdfTileBenchHelper.encodeVaryTile(1_000, 20.0, tdfStarts, tdfData);
        this.tdfBedBytes = TdfTileBenchHelper.encodeBedTile(1_000, tdfStarts, tdfEnds, tdfData, tdfNames);

        // 23. DataTrack.getInViewRange (20,000 scores, 500 viewport windows)
        SplittableRandom ivRng = new SplittableRandom(SyntheticDataGenerator.SEED + 1500);
        List<LocusScore> ivScores = new ArrayList<>(20_000);
        for (int i = 0; i < 20_000; i++) {
            int s = i * 10;
            ivScores.add(new BasicScore(s, s + 10, (float) (ivRng.nextDouble() * 200.0 - 100.0)));
        }
        this.inViewTrack = new DataTrack(null, "bench_inview") {
            @Override
            public LoadedDataInterval<List<LocusScore>> getSummaryScores(String chr, int startLocation, int endLocation, int zoom) {
                return new LoadedDataInterval<>(chr, 0, 200_000, zoom, ivScores);
            }
        };
        this.inViewFrames = new ReferenceFrame[500];
        for (int i = 0; i < inViewFrames.length; i++) {
            int s = ivRng.nextInt(180_000);
            ReferenceFrame f = new ReferenceFrame("iv_" + i);
            f.setBounds(0, IMG_WIDTH);
            f.jumpTo(SyntheticDataGenerator.CHR, s, s + 10_000);
            this.inViewFrames[i] = f;
            this.inViewTrack.load(f);
        }

        // 24. ColorStopScale lookup (6-stop log scale, 100k deterministic values)
        this.colorStopScale = new ColorStopScale(List.of(
                new ColorStopScale.Stop(0.0001, Color.BLUE),
                new ColorStopScale.Stop(0.001, Color.CYAN),
                new ColorStopScale.Stop(0.01, Color.GREEN),
                new ColorStopScale.Stop(0.05, Color.YELLOW),
                new ColorStopScale.Stop(0.2, Color.ORANGE),
                new ColorStopScale.Stop(1.0, Color.RED)
        ));
        SplittableRandom csRng = new SplittableRandom(SyntheticDataGenerator.SEED + 1600);
        this.colorStopValues = new double[100_000];
        for (int i = 0; i < colorStopValues.length; i++) {
            this.colorStopValues[i] = Math.pow(10.0, -5.0 + csRng.nextDouble() * 5.2);
        }

        // ---- Extended v6 fixtures (independent deterministic seeds) ----
        // 25. Synthetic DGV lines (10,000 rows)
        SplittableRandom dgvRng = new SplittableRandom(SyntheticDataGenerator.SEED + 1700);
        this.dgvLines = new ArrayList<>(10_000);
        String[] varTypes = {"CNV", "DUP", "DEL", "INV"};
        for (int i = 0; i < 10_000; i++) {
            int s = 1_000 + dgvRng.nextInt(180_000);
            int e = s + 500 + dgvRng.nextInt(5_000);
            String name = (i % 4 == 0) ? "\"DGV_" + i + "\"" : "DGV_" + i;
            String color = (i % 2 == 0) ? "0,0,255" : "255,0,0";
            this.dgvLines.add("chr1\t" + s + "\t" + e + "\t" + name + "\t" + color
                    + "\t" + varTypes[i & 3] + "\tStudy_" + (i % 10));
        }

        // 26. Deterministic local fixedStep wig file (50,000 lines)
        Path wigFsPath = SyntheticDataGenerator.DATA_DIR.resolve("synth_v6_fixedstep.wig");
        if (!Files.exists(wigFsPath)) {
            Files.createDirectories(wigFsPath.getParent());
            SplittableRandom wfsRng = new SplittableRandom(SyntheticDataGenerator.SEED + 1800);
            StringBuilder fb = new StringBuilder(50_000 * 8);
            fb.append("track type=wiggle_0 name=\"bench_fixed\"\n");
            fb.append("fixedStep chrom=chr1 start=1 step=10 span=10\n");
            for (int i = 0; i < 50_000; i++) {
                fb.append(String.format(java.util.Locale.ROOT, "%.2f\n", wfsRng.nextDouble() * 100.0));
            }
            Files.writeString(wigFsPath, fb.toString(), StandardCharsets.UTF_8);
        }
        this.wigFixedStepLocator = new ResourceLocator(wigFsPath.toAbsolutePath().toString());

        // 27. IntervalTree (10,000 intervals across 10 Mb, 10,000 queries)
        SplittableRandom itRng = new SplittableRandom(SyntheticDataGenerator.SEED + 1900);
        this.intervalTree = new IntervalTree();
        for (int i = 0; i < 10_000; i++) {
            int s = itRng.nextInt(10_000_000);
            int e = s + 200 + itRng.nextInt(5_000);
            this.intervalTree.insert(new Interval(s, e, i));
        }
        this.itQueryStarts = new int[10_000];
        this.itQueryEnds = new int[10_000];
        for (int i = 0; i < 10_000; i++) {
            int s = itRng.nextInt(10_000_000);
            this.itQueryStarts[i] = s;
            this.itQueryEnds[i] = s + 1_000 + itRng.nextInt(10_000);
        }

        // 28. Deterministic 100 KB DNA char array for SeqUtils.complementChar
        SplittableRandom rcRng = new SplittableRandom(SyntheticDataGenerator.SEED + 2000);
        char[] dnaAlphabet = {'A', 'C', 'G', 'T', 'a', 'c', 'g', 't', 'N'};
        this.dnaChars = new char[100_000];
        for (int i = 0; i < dnaChars.length; i++) {
            dnaChars[i] = dnaAlphabet[rcRng.nextInt(dnaAlphabet.length)];
        }

        // 29. Deterministic RGB/hex/quoted color strings (5,000 entries)
        SplittableRandom colRng = new SplittableRandom(SyntheticDataGenerator.SEED + 2100);
        this.colorStrings = new String[5_000];
        for (int i = 0; i < colorStrings.length; i++) {
            int r = colRng.nextInt(256);
            int g = colRng.nextInt(256);
            int b = colRng.nextInt(256);
            if ((i % 3) == 0) {
                colorStrings[i] = r + "," + g + "," + b;
            } else if ((i % 3) == 1) {
                colorStrings[i] = String.format(java.util.Locale.ROOT, "#%02x%02x%02x", r, g, b);
            } else {
                colorStrings[i] = "\"" + r + "," + g + "," + b + "\"";
            }
        }

        // ---- Extended v7 fixtures (independent deterministic seeds) ----
        // 30. FastaIndexedSequence (200 deterministic 500-bp reads from local ref.fa)
        this.fastaSeq = new FastaIndexedSequence(SyntheticDataGenerator.REF_FA.toAbsolutePath().toString());
        SplittableRandom faRng = new SplittableRandom(SyntheticDataGenerator.SEED + 2200);
        this.fastaStarts = new int[200];
        for (int i = 0; i < fastaStarts.length; i++) {
            fastaStarts[i] = faRng.nextInt(SyntheticDataGenerator.CHR_LENGTH - 1_000);
        }

        // 31. FilterElement test (numeric + string filters across 5,000 values)
        this.filterElements = new FilterElement[]{
                new FilterElement("score", FilterElement.Operator.GREATER_THAN, "42.5"),
                new FilterElement("score", FilterElement.Operator.LESS_THAN_OR_EQUAL, "85.0"),
                new FilterElement("name", FilterElement.Operator.STARTS_WITH, "GENE_")
        };
        SplittableRandom feRng = new SplittableRandom(SyntheticDataGenerator.SEED + 2300);
        this.filterValues = new String[5_000];
        for (int i = 0; i < filterValues.length; i++) {
            if ((i % 3) == 0) {
                filterValues[i] = "GENE_" + feRng.nextInt(500);
            } else {
                filterValues[i] = String.format(java.util.Locale.ROOT, "%.2f", feRng.nextDouble() * 120.0);
            }
        }

        // 32. Synthetic RepeatMasker lines (5,000 rows, 15 columns)
        SplittableRandom rmRng = new SplittableRandom(SyntheticDataGenerator.SEED + 2400);
        this.repMaskLines = new ArrayList<>(5_000);
        String[] repNames = {"AluSx", "L1PA2", "MIRb", "MLT1A"};
        String[] repClasses = {"SINE/Alu", "LINE/L1", "SINE/MIR", "LTR/ERVL-MaLR"};
        for (int i = 0; i < 5_000; i++) {
            int s = 1_000 + rmRng.nextInt(180_000);
            int e = s + 150 + rmRng.nextInt(800);
            char strand = (i & 1) == 0 ? '+' : '-';
            int k = i & 3;
            this.repMaskLines.add("585\t" + (200 + (i % 800)) + "\t12\t" + strand + "\t0\tchr1\t" + s + "\t" + e
                    + "\t-1000\t" + strand + "\t" + repNames[k] + "\t" + repClasses[k]
                    + "\t1\t300\t-5\t" + i);
        }

        // 33. Multi-exon genes for FeatureUtils.computeReadingFrames (1,500 genes, 5-10 exons each)
        SplittableRandom rfgRng = new SplittableRandom(SyntheticDataGenerator.SEED + 2500);
        this.readingFrameGenes = new ArrayList<>(1_500);
        for (int g = 0; g < 1_500; g++) {
            int txStart = 1_000 + rfgRng.nextInt(150_000);
            int nExons = 5 + rfgRng.nextInt(6);
            Strand strand = (g & 1) == 0 ? Strand.POSITIVE : Strand.NEGATIVE;
            int cursor = txStart;
            BasicFeature gene = new BasicFeature(SyntheticDataGenerator.CHR, txStart, txStart + 100, strand);
            gene.setName("RFG_" + g);
            for (int e = 0; e < nExons; e++) {
                int len = 90 + rfgRng.nextInt(180);
                Exon exon = new Exon(SyntheticDataGenerator.CHR, cursor, cursor + len, strand);
                exon.setCodingStart(cursor + (e == 0 ? 15 : 0));
                exon.setCodingEnd(cursor + len - (e == nExons - 1 ? 15 : 0));
                gene.addExon(exon);
                cursor += len + 150 + rfgRng.nextInt(300);
            }
            gene.setEnd(cursor);
            this.readingFrameGenes.add(gene);
        }

        // 34. Multi-exon genes for IGVFeatureRenderer exon/arrow/label rendering (150 genes)
        SplittableRandom grRng = new SplittableRandom(SyntheticDataGenerator.SEED + 2600);
        this.geneRenderFeatures = new ArrayList<>(150);
        for (int g = 0; g < 150; g++) {
            int txStart = 1_000 + (g % 15) * 600 + grRng.nextInt(100);
            int nExons = 6 + grRng.nextInt(7);
            Strand strand = (g & 1) == 0 ? Strand.POSITIVE : Strand.NEGATIVE;
            int cursor = txStart;
            BasicFeature gene = new BasicFeature(SyntheticDataGenerator.CHR, txStart, txStart + 100, strand);
            gene.setName("GENE_RENDER_" + g);
            for (int e = 0; e < nExons; e++) {
                int len = 100 + grRng.nextInt(200);
                Exon exon = new Exon(SyntheticDataGenerator.CHR, cursor, cursor + len, strand);
                exon.setCodingStart(cursor + (e == 0 ? 20 : 0));
                exon.setCodingEnd(cursor + len - (e == nExons - 1 ? 20 : 0));
                gene.addExon(exon);
                cursor += len + 200 + grRng.nextInt(350);
            }
            gene.setEnd(cursor);
            this.geneRenderFeatures.add(gene);
        }
        this.geneRenderFrame = new ReferenceFrame("gene_render");
        this.geneRenderFrame.setBounds(0, IMG_WIDTH);
        this.geneRenderFrame.jumpTo(SyntheticDataGenerator.CHR, 1_000, 12_000);

        // ---- Extended v8 fixtures (independent deterministic seeds) ----
        // 35. Synthetic locus strings (10,000 entries, mix of comma-formatted & plain)
        SplittableRandom locRng = new SplittableRandom(SyntheticDataGenerator.SEED + 2700);
        this.locusStrings = new String[10_000];
        String[] chrs = {"chr1", "chr2", "chr10", "chrX"};
        for (int i = 0; i < locusStrings.length; i++) {
            String c = chrs[i & 3];
            int s = 10_000 + locRng.nextInt(9_000_000);
            int e = s + 500 + locRng.nextInt(50_000);
            if ((i & 1) == 0) {
                locusStrings[i] = String.format(java.util.Locale.ROOT, "%s:%,d-%,d", c, s, e);
            } else {
                locusStrings[i] = c + ":" + s + "-" + e;
            }
        }

        // 36. Synthetic CIGAR strings (10,000 entries, mix of short & multi-op long)
        SplittableRandom cigRng = new SplittableRandom(SyntheticDataGenerator.SEED + 2800);
        this.cigarStrings = new String[10_000];
        for (int i = 0; i < cigarStrings.length; i++) {
            if ((i % 3) == 0) {
                cigarStrings[i] = "150M";
            } else if ((i % 3) == 1) {
                cigarStrings[i] = "10S" + (60 + cigRng.nextInt(40)) + "M2I"
                        + (50 + cigRng.nextInt(40)) + "M1D" + (40 + cigRng.nextInt(30)) + "M5S";
            } else {
                StringBuilder cb = new StringBuilder(64);
                cb.append("40S");
                for (int b = 0; b < 8; b++) {
                    cb.append(80 + cigRng.nextInt(120)).append('M');
                    if (b < 7) {
                        cb.append(1 + cigRng.nextInt(4)).append((b & 1) == 0 ? 'I' : 'D');
                    }
                }
                cb.append("30S");
                cigarStrings[i] = cb.toString();
            }
        }

        // 37. TDF write fixture (1,000 points x 4 samples)
        SplittableRandom twRng = new SplittableRandom(SyntheticDataGenerator.SEED + 2900);
        int twPts = 1_000;
        int twSamples = 4;
        this.tdfWriteStarts = new int[twPts];
        this.tdfWriteEnds = new int[twPts];
        this.tdfWriteNames = new String[twPts];
        this.tdfWriteData = new float[twSamples][twPts];
        for (int p = 0; p < twPts; p++) {
            tdfWriteStarts[p] = 1_000 + p * 25;
            tdfWriteEnds[p] = tdfWriteStarts[p] + 20;
            tdfWriteNames[p] = "W_" + p;
            for (int s = 0; s < twSamples; s++) {
                tdfWriteData[s][p] = (float) (twRng.nextDouble() * 100.0);
            }
        }

        // 38. Query windows for DataTrack.getAverageScore / getRegionScore (500 windows)
        SplittableRandom aqRng = new SplittableRandom(SyntheticDataGenerator.SEED + 3000);
        this.avgQueryStarts = new int[500];
        for (int i = 0; i < avgQueryStarts.length; i++) {
            avgQueryStarts[i] = aqRng.nextInt(190_000);
        }
    }

    public void startLocalHttpServer() throws IOException {
        if (localServer != null) return;
        byte[] payload = "IGV_BENCH_PAYLOAD".getBytes(StandardCharsets.UTF_8);
        localServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        localServer.createContext("/data.bin", exchange -> {
            exchange.getResponseHeaders().set("Content-Length", String.valueOf(payload.length));
            if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(200, -1);
            } else {
                exchange.sendResponseHeaders(200, payload.length);
                exchange.getResponseBody().write(payload);
            }
            exchange.close();
        });
        localServerExecutor = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "igv-bench-http");
            t.setDaemon(true);
            return t;
        });
        localServer.setExecutor(localServerExecutor);
        localServer.start();
        int port = localServer.getAddress().getPort();
        localTestUrl = URI.create("http://127.0.0.1:" + port + "/data.bin").toURL();
    }

    public void stopLocalHttpServer() {
        if (localServer != null) {
            localServer.stop(0);
            localServer = null;
        }
        if (localServerExecutor != null) {
            localServerExecutor.shutdownNow();
            localServerExecutor = null;
        }
    }

    // ---- Scenarios ----

    public List<Alignment> parseLongReadAlignments() {
        return toAlignments(longSamRecords);
    }

    public PackedAlignments packShortAlignments() {
        return new AlignmentPacker().packAlignments(
                shortInterval, renderOptions, zoomedFrame, Track.DisplayMode.EXPANDED);
    }

    public DenseAlignmentCounts countShortCoverage() {
        return computeCounts(shortAlignments, 20_000, 70_000);
    }

    public BufferedImage renderShortReadsZoomed() {
        return renderPacked(shortRenderer, shortPacked, shortCounts);
    }

    public BufferedImage renderLongReadsZoomed() {
        return renderPacked(longRenderer, longPacked, longCounts);
    }

    public List<Feature> parseDenseGtf() {
        GFFCodec codec = new GFFCodec(GFFCodec.Version.GFF2, genome, null);
        List<Feature> out = new ArrayList<>(gtfLines.size());
        for (String line : gtfLines) {
            Feature f = codec.decode(line);
            if (f != null) {
                out.add(f);
            }
        }
        return out;
    }

    public long httpHeaderLookups(int iterations) throws IOException {
        startLocalHttpServer();
        long sum = 0;
        HttpUtils http = HttpUtils.getInstance();
        for (int i = 0; i < iterations; i++) {
            String cl = http.getHeaderField(localTestUrl, "Content-Length");
            if (cl != null) {
                sum += cl.length();
            }
        }
        return sum;
    }

    public PackedAlignments packSparseAlignments() {
        return new AlignmentPacker().packAlignments(
                sparseInterval, renderOptions, zoomedFrame, Track.DisplayMode.EXPANDED);
    }

    public List<PackedFeatures<IGVFeature>.FeatureRow> packDenseFeatures() {
        return PackedFeaturesBenchHelper.packExpanded(
                SyntheticDataGenerator.CHR, 0, 40_000, denseFeatures);
    }

    public BufferedImage renderFeatureTrack() {
        BufferedImage img = new BufferedImage(IMG_WIDTH, 200, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, IMG_WIDTH, 200);
            Rectangle rect = new Rectangle(0, 0, IMG_WIDTH, 200);
            g.setClip(rect);
            RenderContext ctx = new RenderContext(null, g, zoomedFrame, rect, rect, rect);
            try {
                featureRenderer.render(renderFeatures, ctx, new Rectangle(0, 0, IMG_WIDTH, 20), featureTrack);
            } finally {
                ctx.dispose();
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    public BufferedImage renderHeatmap() {
        BufferedImage img = new BufferedImage(IMG_WIDTH, 100, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, IMG_WIDTH, 100);
            Rectangle rect = new Rectangle(0, 0, IMG_WIDTH, 100);
            g.setClip(rect);
            RenderContext ctx = new RenderContext(null, g, heatmapFrame, rect, rect, rect);
            try {
                heatmapRenderer.renderScores(heatmapTrack, heatmapScores, ctx, rect);
            } finally {
                ctx.dispose();
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    public BufferedImage renderBarChart() {
        BufferedImage img = new BufferedImage(IMG_WIDTH, 120, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, IMG_WIDTH, 120);
            Rectangle rect = new Rectangle(0, 0, IMG_WIDTH, 120);
            g.setClip(rect);
            RenderContext ctx = new RenderContext(null, g, heatmapFrame, rect, rect, rect);
            try {
                barChartRenderer.renderScores(barChartTrack, barChartScores, ctx, rect);
            } finally {
                ctx.dispose();
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    public int compressionDecompress() {
        int total = 0;
        for (byte[] chunk : compressedChunks) {
            byte[] out = new CompressionUtils().decompress(chunk, 32_768);
            total += out.length;
        }
        return total;
    }

    // ---- Extended v3 Scenarios ----

    public List<Feature> parseBed() {
        IGVBEDCodec codec = new IGVBEDCodec(genome);
        List<Feature> out = new ArrayList<>(bedLines.size());
        for (String line : bedLines) {
            Feature f = codec.decode(line);
            if (f != null) {
                out.add(f);
            }
        }
        return out;
    }

    public List<Feature> parseGff3() {
        GFFCodec codec = new GFFCodec(GFFCodec.Version.GFF3, genome, null);
        List<Feature> out = new ArrayList<>(gff3Lines.size());
        for (String line : gff3Lines) {
            Feature f = codec.decode(line);
            if (f != null) {
                out.add(f);
            }
        }
        return out;
    }

    public List<Feature> parsePsl() {
        PSLCodec codec = new PSLCodec(genome);
        List<Feature> out = new ArrayList<>(pslLines.size());
        for (String line : pslLines) {
            Feature f = codec.decode(line);
            if (f != null) {
                out.add(f);
            }
        }
        return out;
    }

    public BufferedImage renderLineplot() {
        BufferedImage img = new BufferedImage(IMG_WIDTH, 100, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, IMG_WIDTH, 100);
            Rectangle rect = new Rectangle(0, 0, IMG_WIDTH, 100);
            g.setClip(rect);
            RenderContext ctx = new RenderContext(null, g, heatmapFrame, rect, rect, rect);
            try {
                lineplotRenderer.renderScores(barChartTrack, barChartScores, ctx, rect);
            } finally {
                ctx.dispose();
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    public BufferedImage renderPoints() {
        BufferedImage img = new BufferedImage(IMG_WIDTH, 100, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, IMG_WIDTH, 100);
            Rectangle rect = new Rectangle(0, 0, IMG_WIDTH, 100);
            g.setClip(rect);
            RenderContext ctx = new RenderContext(null, g, heatmapFrame, rect, rect, rect);
            try {
                pointsRenderer.renderScores(barChartTrack, barChartScores, ctx, rect);
            } finally {
                ctx.dispose();
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    public PackedAlignments packLongAlignments() {
        return new AlignmentPacker().packAlignments(
                longInterval, renderOptions, zoomedFrame, Track.DisplayMode.EXPANDED);
    }

    public DenseAlignmentCounts countLongCoverage() {
        return computeCounts(longAlignments, 20_000, 90_000);
    }

    public long featureUtilsSearch() {
        long checksum = 0;
        for (double pos : featureSearchPositions) {
            Feature at = FeatureUtils.getFeatureAt(pos, 5, denseFeatures);
            if (at != null) {
                checksum += at.getStart() * 31L + at.getEnd();
            }
            Feature after = FeatureUtils.getFeatureStartsAfter(pos, denseFeatures);
            if (after != null) {
                checksum += after.getStart() * 17L + after.getEnd();
            }
            Feature centered = FeatureUtils.getFeatureCenteredAfter(pos, denseFeatures);
            if (centered != null) {
                checksum += centered.getStart() * 13L + centered.getEnd();
            }
        }
        return checksum;
    }

    public List<SpliceJunctionFeature> spliceJunctions() {
        SpliceJunctionHelper helper = new SpliceJunctionHelper();
        for (Alignment al : splicedAlignments) {
            helper.addAlignment(al);
        }
        List<SpliceJunctionFeature> both = helper.getFilteredJunctions(SpliceJunctionTrack.StrandOption.BOTH, 1);
        List<SpliceJunctionFeature> combinedOpt = helper.getFilteredJunctions(SpliceJunctionTrack.StrandOption.COMBINE, 1);
        List<SpliceJunctionFeature> combined = new ArrayList<>(both.size() + combinedOpt.size());
        combined.addAll(both);
        combined.addAll(combinedOpt);
        return combined;
    }

    // ---- Extended v4 Scenarios ----

    public BufferedImage renderFeatureDensity() {
        BufferedImage img = new BufferedImage(IMG_WIDTH, 80, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, IMG_WIDTH, 80);
            Rectangle rect = new Rectangle(0, 0, IMG_WIDTH, 80);
            g.setClip(rect);
            RenderContext ctx = new RenderContext(null, g, heatmapFrame, rect, rect, rect);
            try {
                featureDensityRenderer.renderScores(barChartTrack, barChartScores, ctx, rect);
            } finally {
                ctx.dispose();
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    public BufferedImage renderJunctions() {
        BufferedImage img = new BufferedImage(IMG_WIDTH, 150, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, IMG_WIDTH, 150);
            Rectangle rect = new Rectangle(0, 0, IMG_WIDTH, 150);
            g.setClip(rect);
            RenderContext ctx = new RenderContext(null, g, junctionFrame, rect, rect, rect);
            try {
                spliceJunctionRenderer.render(renderJunctionFeatures, ctx, rect, junctionTrack);
            } finally {
                ctx.dispose();
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    public BufferedImage renderCytoband() {
        BufferedImage img = new BufferedImage(IMG_WIDTH, 40, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, IMG_WIDTH, 40);
            Rectangle rect = new Rectangle(0, 0, IMG_WIDTH, 40);
            g.setClip(rect);
            cytobandRenderer.drawIdeogram(cytobands, g, rect, cytobandFrame);
            cytobandRenderer.drawTrack(cytobands, g, rect, cytobandFrame);
        } finally {
            g.dispose();
        }
        return img;
    }

    public long sparseCoverage() {
        SparseAlignmentCounts counts = new SparseAlignmentCounts(0, 12_500_000, null);
        for (Alignment al : sparseInterval.getAlignments()) {
            counts.incCounts(al);
        }
        counts.finish();
        long sum = counts.getNumberOfPoints() * 31L + counts.getMaxCount(0, 12_500_000);
        int limit = Math.min(200, counts.getNumberOfPoints());
        for (int i = 0; i < limit; i++) {
            sum += counts.getTotalCount(i);
        }
        return sum;
    }

    public long genomeAliasLookup() {
        long checksum = 0;
        for (int round = 0; round < 500; round++) {
            for (String q : aliasQueries) {
                String res = chromAliasManager.getAliasName(q);
                if (res != null) {
                    checksum += res.length();
                }
            }
        }
        return checksum;
    }

    public int readStats() {
        ReadStats stats = new ReadStats();
        for (Alignment al : longAlignments) {
            stats.addAlignment(al);
        }
        stats.compute();
        return stats.inferType().ordinal();
    }

    public long baseModParsing() {
        long totalSets = 0;
        long totalPositions = 0;
        for (int i = 0; i < baseModSeqs.length; i++) {
            List<BaseModificationSet> sets = BaseModificationUtils.getBaseModificationSets(
                    baseModMmTags[i], baseModMlArrays[i], baseModSeqs[i], (i & 1) == 1);
            if (sets != null) {
                totalSets += sets.size();
                for (BaseModificationSet s : sets) {
                    totalPositions += s.getLikelihoods().size();
                }
            }
        }
        return totalSets * 1_000_003L + totalPositions;
    }

    // ---- Extended v5 Scenarios ----

    public long parseVcf() {
        VCFCodec codec = new VCFCodec();
        codec.readActualHeader(new htsjdk.tribble.readers.LineIterator() {
            int idx = 0;
            @Override
            public String peek() {
                return idx < vcfHeaderLines.size() ? vcfHeaderLines.get(idx) : null;
            }
            @Override
            public boolean hasNext() {
                return idx < vcfHeaderLines.size();
            }
            @Override
            public String next() {
                return vcfHeaderLines.get(idx++);
            }
        });
        long count = 0;
        long totalAC = 0;
        double sumAF = 0.0;
        for (String line : vcfDataLines) {
            VariantContext vc = codec.decode(line);
            if (vc != null) {
                VCFVariant v = new VCFVariant(vc, SyntheticDataGenerator.CHR);
                count++;
                totalAC += v.getTotalAlleleCount();
                double af = v.getAlternateAlleleFrequency();
                if (!Double.isNaN(af)) {
                    sumAF += af;
                }
            }
        }
        return count * 1_000_003L + totalAC * 31L + Math.round(sumAF * 1000.0);
    }

    public long parseWig() {
        WiggleParser parser = new WiggleParser(wigLocator, genome);
        WiggleDataset ds = parser.parse();
        String[] tracks = ds.getSampleNames();
        long sum = tracks.length;
        for (String t : tracks) {
            float[] vals = ds.getData(t, SyntheticDataGenerator.CHR);
            if (vals != null) {
                sum += vals.length;
            }
        }
        return sum;
    }

    public List<Feature> parseNarrowPeak() {
        EncodePeakCodec codec = new EncodePeakCodec(genome);
        List<Feature> out = new ArrayList<>(narrowPeakLines.size());
        for (String line : narrowPeakLines) {
            Feature f = codec.decode(line);
            if (f != null) {
                out.add(f);
            }
        }
        return out;
    }

    public List<Feature> parseRefFlat() {
        UCSCGeneTableCodec codec = new UCSCGeneTableCodec(UCSCGeneTableCodec.Type.REFFLAT, genome);
        List<Feature> out = new ArrayList<>(refFlatLines.size());
        for (String line : refFlatLines) {
            Feature f = codec.decode(line);
            if (f != null) {
                out.add(f);
            }
        }
        return out;
    }

    public long readTdfTiles() throws IOException {
        float sum = 0.0f;
        for (int i = 0; i < 20; i++) {
            sum += TdfTileBenchHelper.parseAllTiles(tdfFixedBytes, tdfVaryBytes, tdfBedBytes, 4);
        }
        return Math.round(sum * 10.0);
    }

    public long dataTrackInViewRange() {
        double sum = 0.0;
        for (ReferenceFrame f : inViewFrames) {
            Range r = inViewTrack.getInViewRange(f);
            if (r != null) {
                sum += r.min + r.max;
            }
        }
        return Math.round(sum * 10.0);
    }

    public long colorStopScaleLookup() {
        long rgbXor = 0;
        for (double v : colorStopValues) {
            rgbXor ^= colorStopScale.getColor(v).getRGB();
        }
        return rgbXor;
    }

    // ---- Extended v6 Scenarios ----

    public List<Feature> parseDgv() {
        DGVCodec codec = new DGVCodec(genome);
        List<Feature> out = new ArrayList<>(dgvLines.size());
        for (String line : dgvLines) {
            Feature f = codec.decode(line);
            if (f != null) {
                out.add(f);
            }
        }
        return out;
    }

    public long parseWigFixedStep() {
        WiggleParser parser = new WiggleParser(wigFixedStepLocator, genome);
        WiggleDataset ds = parser.parse();
        String[] tracks = ds.getSampleNames();
        long sum = tracks.length;
        for (String t : tracks) {
            float[] vals = ds.getData(t, SyntheticDataGenerator.CHR);
            if (vals != null) {
                sum += vals.length;
            }
        }
        return sum;
    }

    public long intervalTreeQuery() {
        long count = 0;
        for (int i = 0; i < itQueryStarts.length; i++) {
            List<Interval> hits = intervalTree.findOverlapping(itQueryStarts[i], itQueryEnds[i]);
            count += hits.size();
        }
        return count;
    }

    public long reverseComplement() {
        long checksum = 0;
        for (int i = dnaChars.length - 1; i >= 0; i--) {
            checksum = checksum * 31L + SeqUtils.complementChar(dnaChars[i]);
        }
        return checksum;
    }

    public long colorUtilitiesParse() {
        long rgbXor = 0;
        for (String s : colorStrings) {
            rgbXor ^= ColorUtilities.stringToColorNoDefault(s).getRGB();
        }
        return rgbXor;
    }

    // ---- Extended v7 Scenarios ----

    public long fastaGetSeq() {
        long checksum = 0;
        for (int start : fastaStarts) {
            byte[] seq = fastaSeq.getSequence(SyntheticDataGenerator.CHR, start, start + 500);
            if (seq != null && seq.length > 0) {
                checksum = checksum * 31L + seq[0] + seq[seq.length - 1] + seq.length;
            }
        }
        return checksum;
    }

    public long filterElementTest() {
        long hits = 0;
        for (FilterElement fe : filterElements) {
            for (String v : filterValues) {
                if (fe.test(v)) {
                    hits++;
                }
            }
        }
        return hits;
    }

    public List<Feature> parseRepMask() {
        REPMaskCodec codec = new REPMaskCodec(genome);
        List<Feature> out = new ArrayList<>(repMaskLines.size());
        for (String line : repMaskLines) {
            Feature f = codec.decode(line);
            if (f != null) {
                out.add(f);
            }
        }
        return out;
    }

    public long computeReadingFrames() {
        long sum = 0;
        for (BasicFeature gene : readingFrameGenes) {
            FeatureUtils.computeReadingFrames(gene);
            for (Exon e : gene.getExons()) {
                sum += e.getReadingFrame();
            }
        }
        return sum;
    }

    public BufferedImage renderGeneTrackExons() {
        BufferedImage img = new BufferedImage(IMG_WIDTH, 200, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, IMG_WIDTH, 200);
            Rectangle rect = new Rectangle(0, 0, IMG_WIDTH, 200);
            g.setClip(rect);
            RenderContext ctx = new RenderContext(null, g, geneRenderFrame, rect, rect, rect);
            try {
                featureRenderer.render(geneRenderFeatures, ctx, new Rectangle(0, 0, IMG_WIDTH, 20), featureTrack);
            } finally {
                ctx.dispose();
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    // ---- Extended v8 Scenarios ----

    public long parseLocus() {
        long sum = 0;
        for (String s : locusStrings) {
            Locus loc = new Locus(s);
            sum += (loc.getEnd() - loc.getStart());
            org.igv.feature.Range r = org.igv.feature.Range.fromString(s);
            if (r != null) {
                sum += (r.getEnd() - r.getStart());
            }
        }
        return sum;
    }

    public long samUtilsCigar() {
        long sum = 0;
        for (String c : cigarStrings) {
            sum += SamUtils.getPaddedReferenceLength(c);
        }
        return sum;
    }

    public long fileUtilsRelPath() {
        long sum = 0;
        for (int i = 0; i < 10_000; i++) {
            String rel = FileUtils.getRelativePath("/a/b/c/d/e/f/g.bam", "/a/b/c/x/y/z/h.bai", "/");
            if (rel != null) {
                sum += rel.length();
            }
        }
        return sum;
    }

    public long tdfWriteTile() throws IOException {
        long sum = 0;
        for (int i = 0; i < 50; i++) {
            byte[] bytes = TdfTileBenchHelper.encodeBedTile(
                    1_000, tdfWriteStarts, tdfWriteEnds, tdfWriteData, tdfWriteNames);
            sum += bytes.length;
        }
        return sum;
    }

    public String md5Checksum() throws Exception {
        String last = "";
        String path = SyntheticDataGenerator.SHORT_BAM.toAbsolutePath().toString();
        for (int i = 0; i < 5; i++) {
            last = MD5Checksum.getMD5Checksum(path);
        }
        return last;
    }

    public long dataTrackAverageScore() {
        double sum = 0.0;
        for (int s : avgQueryStarts) {
            sum += inViewTrack.getAverageScore(SyntheticDataGenerator.CHR, s, s + 2_000, 0);
        }
        return Math.round(sum * 10.0);
    }

    public long dataTrackGetRegionScore() {
        double sum = 0.0;
        for (int i = 0; i < 200; i++) {
            int s = avgQueryStarts[i];
            sum += inViewTrack.getRegionScore(
                    SyntheticDataGenerator.CHR, s, s + 5_000, 0, RegionScoreType.FLUX, null);
        }
        return Math.round(sum * 10.0);
    }

    // ---- Helpers ----

    private BufferedImage renderPacked(AlignmentRenderer renderer, PackedAlignments packed, AlignmentCounts counts) {
        BufferedImage img = new BufferedImage(IMG_WIDTH, IMG_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, IMG_WIDTH, IMG_HEIGHT);
            Rectangle rect = new Rectangle(0, 0, IMG_WIDTH, IMG_HEIGHT);
            g.setClip(rect);
            RenderContext ctx = new RenderContext(null, g, zoomedFrame, rect, rect, rect);
            try {
                int rowHeight = 14;
                int y = 0;
                for (List<Row> rows : packed.values()) {
                    for (Row row : rows) {
                        if (y + rowHeight > IMG_HEIGHT) {
                            break;
                        }
                        Rectangle rowRect = new Rectangle(0, y, IMG_WIDTH, rowHeight);
                        renderer.renderAlignments(row.getAlignments(), counts, ctx, rowRect, renderOptions);
                        y += rowHeight;
                    }
                }
            } finally {
                ctx.dispose();
            }
        } finally {
            g.dispose();
        }
        return img;
    }

    private static List<SAMRecord> readAllRecords(Path bamPath) throws IOException {
        List<SAMRecord> records = new ArrayList<>();
        try (SamReader reader = SamReaderFactory.makeDefault()
                .validationStringency(ValidationStringency.SILENT)
                .open(bamPath)) {
            for (SAMRecord rec : reader) {
                records.add(rec);
            }
        }
        return records;
    }

    private static List<Alignment> toAlignments(List<SAMRecord> records) {
        List<Alignment> list = new ArrayList<>(records.size());
        for (SAMRecord rec : records) {
            list.add(new SAMAlignment(rec));
        }
        return list;
    }

    private static DenseAlignmentCounts computeCounts(List<Alignment> alignments, int start, int end) {
        DenseAlignmentCounts counts = new DenseAlignmentCounts(start, end, null);
        for (Alignment al : alignments) {
            counts.incCounts(al);
        }
        counts.finish();
        return counts;
    }
}
