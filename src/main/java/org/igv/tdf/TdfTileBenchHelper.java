package org.igv.tdf;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Package-private bridge for constructing and parsing TDF tiles in igv-bench
 * without modifying org.igv.tdf visibility in the IGV repo.
 */
public final class TdfTileBenchHelper {

    private TdfTileBenchHelper() {
    }

    public static byte[] encodeFixedTile(int tileStart, int start, double span, float[][] data) throws IOException {
        BufferedByteWriter w = new BufferedByteWriter(16384);
        new TDFFixedTile(tileStart, start, span, data).writeTo(w);
        return w.getBytes();
    }

    public static byte[] encodeVaryTile(int tileStart, double span, int[] starts, float[][] data) throws IOException {
        BufferedByteWriter w = new BufferedByteWriter(16384);
        new TDFVaryTile(tileStart, span, starts, data).writeTo(w);
        return w.getBytes();
    }

    public static byte[] encodeBedTile(int tileStart, int[] starts, int[] ends, float[][] data, String[] names) throws IOException {
        BufferedByteWriter w = new BufferedByteWriter(16384);
        new TDFBedTile(tileStart, starts, ends, data, names).writeTo(w);
        return w.getBytes();
    }

    private static ByteBuffer wrapAndSkipType(byte[] bytes) {
        ByteBuffer bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        while (bb.hasRemaining() && bb.get() != 0) {
            // skip null-terminated tile type header written by writeTo()
        }
        return bb;
    }

    public static float parseAllTiles(byte[] fixedBytes, byte[] varyBytes, byte[] bedBytes, int nSamples) throws IOException {
        TDFFixedTile fixed = new TDFFixedTile(wrapAndSkipType(fixedBytes), nSamples);
        TDFVaryTile vary = new TDFVaryTile(wrapAndSkipType(varyBytes), nSamples);
        TDFBedTile bed = new TDFBedTile(wrapAndSkipType(bedBytes), nSamples, TDFTile.Type.bedWithName);
        float sum = 0.0f;
        for (int i = 0; i < fixed.getSize(); i += 10) {
            sum += fixed.getValue(0, i);
        }
        for (int i = 0; i < vary.getSize(); i += 10) {
            sum += vary.getValue(0, i);
        }
        for (int i = 0; i < bed.getSize(); i += 10) {
            sum += bed.getValue(0, i);
            String n = bed.getName(i);
            if (n != null) {
                sum += n.length();
            }
        }
        return sum;
    }
}
