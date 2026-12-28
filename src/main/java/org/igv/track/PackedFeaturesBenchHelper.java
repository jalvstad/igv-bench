package org.igv.track;

import org.igv.feature.IGVFeature;

import java.util.List;

/**
 * Package-private bridge to invoke PackedFeatures packing from igv-bench.
 */
public final class PackedFeaturesBenchHelper {

    private PackedFeaturesBenchHelper() {
    }

    public static List<PackedFeatures<IGVFeature>.FeatureRow> packExpanded(
            String chr, int start, int end, List<IGVFeature> features) {
        PackedFeatures<IGVFeature> packed = new PackedFeatures<>(
                chr, start, end, features.iterator(), Track.DisplayMode.EXPANDED, false);
        return packed.getRows();
    }
}
