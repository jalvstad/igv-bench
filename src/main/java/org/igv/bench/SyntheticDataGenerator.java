package org.igv.bench;

import htsjdk.samtools.SAMFileHeader;
import htsjdk.samtools.SAMFileWriter;
import htsjdk.samtools.SAMFileWriterFactory;
import htsjdk.samtools.SAMRecord;
import htsjdk.samtools.SAMSequenceRecord;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Generates deterministic synthetic genomic datasets (FASTA, short-read BAM, long-read BAM, GTF)
 * from a fixed seed so benchmarks and golden-output hashes are reproducible across machines.
 */
public final class SyntheticDataGenerator {

    public static final long SEED = 42L;
    public static final String VERSION = "v1";
    public static final String CHR = "chr1";
    public static final int CHR_LENGTH = 200_000;

    public static final Path DATA_DIR = Path.of("data", "generated");
    public static final Path REF_FA = DATA_DIR.resolve("ref.fa");
    public static final Path REF_FAI = DATA_DIR.resolve("ref.fa.fai");
    public static final Path SHORT_BAM = DATA_DIR.resolve("deep_short.bam");
    public static final Path LONG_BAM = DATA_DIR.resolve("long_reads.bam");
    public static final Path DENSE_GTF = DATA_DIR.resolve("dense.gtf");
    private static final Path MARKER = DATA_DIR.resolve("seed_" + SEED + "_" + VERSION + ".ok");

    private static final byte[] BASES = {'A', 'C', 'G', 'T'};

    public static void main(String[] args) throws IOException {
        boolean force = args.length > 0 && "--force".equals(args[0]);
        ensureGenerated(force);
    }

    public static void ensureGenerated(boolean force) throws IOException {
        if (!force && Files.exists(MARKER) && Files.exists(REF_FA) && Files.exists(SHORT_BAM)
                && Files.exists(LONG_BAM) && Files.exists(DENSE_GTF)) {
            return;
        }
        Files.createDirectories(DATA_DIR);
        SplittableRandom rng = new SplittableRandom(SEED);

        byte[] ref = generateReference(rng);
        writeFastaAndIndex(ref);
        writeShortReadBam(ref, rng);
        writeLongReadBam(ref, rng);
        writeDenseGtf(rng);

        Files.writeString(MARKER, "seed=" + SEED + "\nversion=" + VERSION + "\n", StandardCharsets.UTF_8);
        System.out.println("Generated deterministic synthetic datasets in " + DATA_DIR.toAbsolutePath());
    }

    private static byte[] generateReference(SplittableRandom rng) {
        byte[] ref = new byte[CHR_LENGTH];
        for (int i = 0; i < CHR_LENGTH; i++) {
            ref[i] = BASES[rng.nextInt(4)];
        }
        return ref;
    }

    private static void writeFastaAndIndex(byte[] ref) throws IOException {
        int lineWidth = 80;
        String header = ">" + CHR + "\n";
        try (BufferedWriter w = Files.newBufferedWriter(REF_FA, StandardCharsets.UTF_8)) {
            w.write(header);
            for (int i = 0; i < ref.length; i += lineWidth) {
                int len = Math.min(lineWidth, ref.length - i);
                w.write(new String(ref, i, len, StandardCharsets.US_ASCII));
                w.write('\n');
            }
        }
        // Standard .fai format: NAME, LENGTH, OFFSET, LINEBASES, LINEWIDTH
        long offset = header.getBytes(StandardCharsets.US_ASCII).length;
        String faiLine = CHR + "\t" + ref.length + "\t" + offset + "\t" + lineWidth + "\t" + (lineWidth + 1) + "\n";
        Files.writeString(REF_FAI, faiLine, StandardCharsets.US_ASCII);
    }

    private static SAMFileHeader createHeader() {
        SAMFileHeader header = new SAMFileHeader();
        header.setSortOrder(SAMFileHeader.SortOrder.coordinate);
        header.addSequence(new SAMSequenceRecord(CHR, CHR_LENGTH));
        return header;
    }

    private static void writeShortReadBam(byte[] ref, SplittableRandom rng) {
        SAMFileHeader header = createHeader();
        int numReads = 15_000;
        int readLen = 150;
        int winStart = 20_000;
        int winSpan = 50_000 - readLen;

        List<SAMRecord> records = new ArrayList<>(numReads);
        for (int i = 0; i < numReads; i++) {
            int pos0 = winStart + rng.nextInt(winSpan);
            boolean hasIndel = (i % 10 == 0);

            SAMRecord rec = new SAMRecord(header);
            rec.setReadName("sr_" + i);
            rec.setReferenceName(CHR);
            rec.setAlignmentStart(pos0 + 1); // 1-based
            rec.setMappingQuality(60);
            rec.setReadNegativeStrandFlag((i & 1) == 1);

            byte[] seq = new byte[readLen];
            byte[] quals = new byte[readLen];
            if (hasIndel) {
                // 70M 2I 78M -> consumes 148 ref bases, 150 read bases
                rec.setCigarString("70M2I78M");
                copyWithErrors(ref, pos0, seq, 0, 70, 0.02, rng);
                seq[70] = BASES[rng.nextInt(4)];
                seq[71] = BASES[rng.nextInt(4)];
                copyWithErrors(ref, pos0 + 70, seq, 72, 78, 0.02, rng);
            } else {
                rec.setCigarString(readLen + "M");
                copyWithErrors(ref, pos0, seq, 0, readLen, 0.02, rng);
            }
            for (int q = 0; q < readLen; q++) {
                quals[q] = (byte) (8 + rng.nextInt(33)); // Q8..Q40 triggers base quality shading
            }
            rec.setReadBases(seq);
            rec.setBaseQualities(quals);
            records.add(rec);
        }

        records.sort(Comparator.comparingInt(SAMRecord::getAlignmentStart));
        SAMFileWriterFactory factory = new SAMFileWriterFactory().setCreateIndex(true);
        try (SAMFileWriter writer = factory.makeBAMWriter(header, true, SHORT_BAM)) {
            for (SAMRecord rec : records) {
                writer.addAlignment(rec);
            }
        }
    }

    private static void writeLongReadBam(byte[] ref, SplittableRandom rng) {
        SAMFileHeader header = createHeader();
        int numReads = 350;
        int softClip = 400;
        int blocksPerRead = 120; // ~240 CIGAR ops per read -> ~20 kb span

        List<SAMRecord> records = new ArrayList<>(numReads);
        for (int i = 0; i < numReads; i++) {
            int pos0 = 25_000 + rng.nextInt(25_000); // spans across viewport 40000..40150
            StringBuilder cigar = new StringBuilder(1024);
            List<Byte> seqList = new ArrayList<>(22_000);

            // Leading soft clip
            cigar.append(softClip).append('S');
            for (int s = 0; s < softClip; s++) {
                seqList.add(BASES[rng.nextInt(4)]);
            }

            int refCursor = pos0;
            for (int b = 0; b < blocksPerRead; b++) {
                int matchLen = 120 + rng.nextInt(80);
                if (refCursor + matchLen >= CHR_LENGTH - 1000) {
                    break;
                }
                cigar.append(matchLen).append('M');
                for (int k = 0; k < matchLen; k++) {
                    byte base = ref[refCursor + k];
                    if (rng.nextDouble() < 0.03) {
                        base = mutate(base, rng);
                    }
                    seqList.add(base);
                }
                refCursor += matchLen;

                if (b + 1 < blocksPerRead) {
                    int indelLen = 1 + rng.nextInt(4);
                    if ((b & 1) == 0) {
                        cigar.append(indelLen).append('I');
                        for (int k = 0; k < indelLen; k++) {
                            seqList.add(BASES[rng.nextInt(4)]);
                        }
                    } else {
                        cigar.append(indelLen).append('D');
                        refCursor += indelLen;
                    }
                }
            }

            // Trailing soft clip
            cigar.append(softClip).append('S');
            for (int s = 0; s < softClip; s++) {
                seqList.add(BASES[rng.nextInt(4)]);
            }

            byte[] seq = new byte[seqList.size()];
            byte[] quals = new byte[seqList.size()];
            for (int k = 0; k < seq.length; k++) {
                seq[k] = seqList.get(k);
                quals[k] = (byte) (10 + rng.nextInt(25));
            }

            SAMRecord rec = new SAMRecord(header);
            rec.setReadName("lr_" + i);
            rec.setReferenceName(CHR);
            rec.setAlignmentStart(pos0 + 1);
            rec.setMappingQuality(60);
            rec.setReadNegativeStrandFlag((i & 1) == 1);
            rec.setCigarString(cigar.toString());
            rec.setReadBases(seq);
            rec.setBaseQualities(quals);
            records.add(rec);
        }

        records.sort(Comparator.comparingInt(SAMRecord::getAlignmentStart));
        SAMFileWriterFactory factory = new SAMFileWriterFactory().setCreateIndex(true);
        try (SAMFileWriter writer = factory.makeBAMWriter(header, true, LONG_BAM)) {
            for (SAMRecord rec : records) {
                writer.addAlignment(rec);
            }
        }
    }

    private static void writeDenseGtf(SplittableRandom rng) throws IOException {
        int numGenes = 4_000;
        try (BufferedWriter w = Files.newBufferedWriter(DENSE_GTF, StandardCharsets.UTF_8)) {
            for (int g = 0; g < numGenes; g++) {
                int geneStart = 1_000 + rng.nextInt(CHR_LENGTH - 10_000);
                int exons = 4;
                char strand = (g & 1) == 0 ? '+' : '-';
                String geneId = "GENE_" + g;
                String txId = "TX_" + g;
                int cursor = geneStart;
                for (int e = 1; e <= exons; e++) {
                    int exonEnd = cursor + 150 + rng.nextInt(250);
                    w.write(CHR + "\tsynth\texon\t" + cursor + "\t" + exonEnd + "\t.\t" + strand + "\t.\t"
                            + "gene_id \"" + geneId + "\"; transcript_id \"" + txId
                            + "\"; exon_number \"" + e + "\"; gene_name \"G" + g + "\";\n");
                    cursor = exonEnd + 200 + rng.nextInt(400);
                }
            }
        }
    }

    private static void copyWithErrors(byte[] ref, int refOff, byte[] dst, int dstOff, int len,
                                       double errRate, SplittableRandom rng) {
        for (int i = 0; i < len; i++) {
            byte b = ref[refOff + i];
            if (rng.nextDouble() < errRate) {
                b = mutate(b, rng);
            }
            dst[dstOff + i] = b;
        }
    }

    private static byte mutate(byte orig, SplittableRandom rng) {
        byte next = BASES[rng.nextInt(4)];
        return next == orig ? BASES[(orig + 1) & 3] : next;
    }
}
