package org.igv.bench;

import com.sun.net.httpserver.HttpServer;
import htsjdk.samtools.SAMRecord;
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
import org.igv.alignment.RenderOptions;
import org.igv.alignment.Row;
import org.igv.alignment.SAMAlignment;
import org.igv.alignment.SpliceJunctionHelper;
import org.igv.feature.genome.Genome;
import org.igv.feature.genome.GenomeManager;
import org.igv.feature.tribble.GFFCodec;
import org.igv.track.RenderContext;
import org.igv.track.Track;
import org.igv.ui.panel.ReferenceFrame;
import org.igv.util.HttpUtils;
import org.igv.util.ResourceLocator;
import htsjdk.tribble.Feature;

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
import java.util.List;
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
