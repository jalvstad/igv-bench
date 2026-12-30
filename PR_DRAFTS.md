# IGV Pull Request Drafts

Ready-to-paste PR drafts for the 13 single-purpose `pr/*` branches off `main` (`pr/bed-clean-fastpaths` was dropped).

Submit in waves of 3–4 PRs rather than all at once so review stays manageable. Each branch has a single commit off `main` and passes `./gradlew test`.

---

## Wave 1: Pure Bug Fixes

Submit these 4 first. All are small, unambiguous bug fixes.

### 1. Fix tag color cache key in AlignmentRenderer

- **Branch:** `pr/alignment-renderer-tag-color-bug`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/alignment-renderer-tag-color-bug
- **Suggested PR Title:** `Fix tag color cache key in AlignmentRenderer`
- **Diff size:** `+1/-1` in `src/main/java/org/igv/alignment/AlignmentRenderer.java`

#### Body

In `AlignmentRenderer.getAlignmentColor` (`case TAG` when `groupByTag` is set), `tagValueColors` is queried with `ctableKey` (`groupByTag + ":" + group`), but on a cache miss the new table was inserted under `group` instead of `ctableKey`. Every lookup therefore missed and rebuilt the color table (e.g. `getTenXColorTable(group)` for `HP`) on every alignment.

Store the table under `ctableKey` so subsequent lookups hit the cache.

Verified with `./gradlew test`.

---

### 2. Skip GenArk lookup for local genome files

- **Branch:** `pr/skip-genark-local-genome`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/skip-genark-local-genome
- **Suggested PR Title:** `Skip GenArk lookup for local genome files`
- **Diff size:** `+3/-1` in `src/main/java/org/igv/ui/genome/GenomeListManager.java`

#### Body

When adding a local genome file in `GenomeListManager.addGenomeItem`, IGV calls `HostedGenomes.getGenomeListItem(id)` unconditionally. If the ID is not in the small IGV hosted list, `HostedGenomes` downloads and parses the ~50,000-entry UCSC GenArk table over HTTP, even though a local path cannot match a hosted `GenomeListItem` (`GenomeListItem.equals` compares `path` as well as `id`).

Guard the lookup with `FileUtils.isRemote(genomeListItem.getPath())` so local genomes skip the remote GenArk fetch.

Verified with `./gradlew test`.

---

### 3. Key HttpUtils URL caches by string in CHM

- **Branch:** `pr/http-url-cache-keys`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/http-url-cache-keys
- **Suggested PR Title:** `Key HttpUtils URL caches by string in CHM`
- **Diff size:** `+24/-20` in `src/main/java/org/igv/util/HttpUtils.java`

#### Body

`HttpUtils` stores `headURLCache` and `redirectCache` as `HashMap<URL, ...>` and `contentLengthCache` as a plain `HashMap<String, Long>`. Using `java.net.URL` as a map key triggers blocking DNS resolution inside `URL.equals`/`hashCode`, and `HttpUtils` is a singleton accessed concurrently from multiple track-loading threads (where `redirectCache` and `contentLengthCache` also did separate `containsKey` + `get` calls).

Switch all three caches to `ConcurrentHashMap`, key `headURLCache` and `redirectCache` by `url.toExternalForm()`, and replace the `containsKey` + `get` pairs with single `get()` lookups.

In an isolated JMH benchmark (`httpHeaderLookups`), lookup time drops from `25.277` to `16.854 ms/op` (-33.3%) with allocation unchanged (`1.79` vs `1.80 MB/op`). Verified with `./gradlew test`.

---

### 4. Cache resolved index path in SamReaderPool

- **Branch:** `pr/sam-reader-pool-cache-index`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/sam-reader-pool-cache-index
- **Suggested PR Title:** `Cache resolved index path in SamReaderPool`
- **Diff size:** `+9/-5` in `src/main/java/org/igv/alignment/reader/SamReaderPool.java`

#### Body

Whenever `SamReaderPool.createReader` opens an additional `SamReader` for parallel queries, it re-runs `getExplicitIndexPath` and `getIndexPath` even when remote `indexBytes` are already cached in memory. For remote BAM/CRAM files without an explicit index URL, that sends repeat HTTP HEAD probes for `.bai`/`.csi`/`.crai` candidates; for local files, repeat filesystem checks.

Cache the resolved path in `cachedIndexPath` (only accessed under synchronized `getReader` / `getReaderIterator`). Because `getIndexPath` throws before assignment on failure, retries still work.

Verified with `./gradlew test`.

---

## Wave 2: I/O & Parsing Wins

Submit these 4 after Wave 1 lands.

### 5. Build SAMAlignment blocks from CigarElements

- **Branch:** `pr/sam-alignment-cigar-elements`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/sam-alignment-cigar-elements
- **Suggested PR Title:** `Build SAMAlignment blocks from CigarElements`
- **Diff size:** `+67/-45` in `src/main/java/org/igv/alignment/SAMAlignment.java`

#### Body

`SAMAlignment.createAlignmentBlocks` and `getLeadingHardClipLength` called `record.getCigarString()` and immediately re-parsed the string in `buildOperators`, allocating a CIGAR `String`, `StringBuilder`, and `List<CigarOperator>` per read even though htsjdk's `SAMRecord.getCigar()` already provides parsed `CigarElement`s. On PacBio/ONT long reads with hundreds of CIGAR elements per alignment, this adds substantial allocation overhead.

Read `record.getCigar().getCigarElements()` directly, merging adjacent identical operators only when they occur (zero allocation in the common case) and pre-sizing `gaps` to `nRealGaps`. `buildOperators` is left intact for `SbxUtils`.

In an isolated JMH benchmark on long reads (`samParseLongReads`), parsing drops from `11.929` to `6.335 ms/op` (-46.9%) and allocation from `13.91` to `8.55 MB/op` (-38.5%). Verified with `./gradlew test`.

> **Before submitting:** Eyeball spliced RNA-seq reads (`N` operators, including adjacent to `S`/`H` clips) and a CRAM file in the IGV GUI, and note what you checked in the PR description.

---

### 6. Lazily init zlib and avoid extra decompress copy

- **Branch:** `pr/compression-utils-lazy-single-alloc`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/compression-utils-lazy-single-alloc
- **Suggested PR Title:** `Lazily init zlib and avoid extra decompress copy`
- **Diff size:** `+25/-16` in `src/main/java/org/igv/util/CompressionUtils.java`

#### Body

Callers like `BBFile` and `HicFile` construct `new CompressionUtils()` per compressed block. The constructor eagerly allocated both a native `Inflater` and a never-used `Deflater`, and `decompress` always allocated `outbuf`, a `ByteArrayOutputStream`, and a final `toByteArray()` copy even when `header.uncompressBuffSize` matched and a single `inflate` finished the block. In the concatenated-stream loop, `decompressor` was also replaced without calling `end()`, leaking native zlib state until GC.

Initialize `Inflater` and `Deflater` lazily on first use, call `decompressor.end()` before recreating `Inflater` for the next concatenated stream, clamp `outbuf` size to at least 1, and return `outbuf` (or a trimmed copy) directly when decompression finishes in one pass.

In an isolated JMH benchmark (`compressionDecompress`), decompression drops from `25.995` to `5.173 ms/op` (-80.1%) and allocation from `1.58 MB` to `527.2 KB/op` (-66.6%). Verified with `./gradlew test` (including `CompressionUtilsTest`).

---

### 7. Avoid redundant buffers in FastaIndexedSequence

- **Branch:** `pr/fasta-direct-read`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/fasta-direct-read
- **Suggested PR Title:** `Avoid redundant buffers in FastaIndexedSequence`
- **Diff size:** `+16/-7` in `src/main/java/org/igv/feature/genome/fasta/FastaIndexedSequence.java`

#### Body

`FastaIndexedSequence.readBytes` opens a stream, performs a single `seek` + `readFully`, and closes it immediately, yet wrapped the stream in a 1 MB `IGVSeekableBufferedStream`. In IGV, `SequenceWrapper` requests 1 MB tiles (~1.02 MB on disk with line endings), so a 1 MB stream buffer turns a single tile fetch on remote FASTAs into two HTTP range requests and wastes a 1 MB throwaway buffer on small contigs. `getSequence` also stripped newlines through a `ByteArrayOutputStream`, copying the output array a second time.

Read directly from `getStreamFor(path)` in `readBytes`, and copy line slices into a pre-sized `byte[end - start]` array in `getSequence` (growing and trimming only if line lengths differ).

Verified with `./gradlew test` (including existing FASTA tests).

> **Before submitting:** Test against a remote HTTP FASTA (e.g., hosted genome or UCSC) and a Windows CRLF FASTA in IGV, and mention both in the PR description.

---

### 8. Avoid regex and extra URL decode in GFFCodec

- **Branch:** `pr/gff-clean-fastpaths`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/gff-clean-fastpaths
- **Suggested PR Title:** `Avoid regex and extra URL decode in GFFCodec`
- **Diff size:** `+39/-16` in `src/main/java/org/igv/feature/tribble/GFFCodec.java`, `src/main/java/org/igv/util/StringUtils.java`

#### Body

Loading large GENCODE GTF/GFF3 files spends significant time and allocation in `GFFCodec`: coordinates were parsed via `Double.parseDouble`, GFF2/GTF attribute keys and values ran regex `replaceAll("\"", "")`, GFF3 attributes called `URLDecoder.decode` unconditionally even when no `%` or `+` was present, `colorNames` was allocated per feature, and attribute lookups did `containsKey` + `get`.

Try `Integer.parseInt` first in `parseCoord` with a `Double.parseDouble` fallback for decimals or scientific notation, strip quotes with `indexOf('"')` + literal `replace`, short-circuit `StringUtils.decodeURL` when neither `%` nor `+` is present, hoist `COLOR_NAMES` to a static array, and collapse `containsKey` + `get` into single `get` calls.

Isolated JMH:
- `parseDenseGtf`: `160.094 -> 89.030 ms/op` (-44.4%), alloc `148.75 -> 54.55 MB/op` (-63.3%)
- `parseGff3`: `175.116 -> 131.641 ms/op` (-24.8%), alloc `81.65 -> 71.60 MB/op` (-12.3%)

Verified with `./gradlew test`.

---

## Wave 3: Data Structures & Rendering

Submit these 5 last (3–4 at a time). All core data-structure swaps include new unit tests.

### 9. Skip offscreen blocks in AlignmentRenderer

- **Branch:** `pr/alignment-renderer-culling`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/alignment-renderer-culling
- **Suggested PR Title:** `Skip offscreen blocks in AlignmentRenderer`
- **Diff size:** `+4/-5` in `src/main/java/org/igv/alignment/AlignmentRenderer.java`

#### Body

In `AlignmentRenderer.drawAlignment`, the base/mismatch overlay loop fetched `genome.getSequence(chr, start, end)` (and constructed `BisulfiteBaseInfo` in bisulfite/NOMe-seq mode) for every alignment block, even when the block lay completely outside `[bpStart, bpEnd)` and the inner base loop executed zero iterations. On long or spliced reads spanning beyond the viewport, this causes unnecessary reference sequence fetches and allocations per offscreen block.

Replace the commented-out range check with `if (end <= bpStart || start >= bpEnd) continue;`, using `continue` rather than `break` so block order assumptions cannot affect rendering. Insertions, gap lines, and block polygons are drawn in separate loops and are unaffected.

Isolated JMH:
- `renderLongReadsZoomed`: `46.340 -> 33.427 ms/op` (-27.9%), alloc `5.88 -> 4.20 MB/op` (-28.6%; excluding the 3.84 MB `1200x800` `BufferedImage`, rendering allocation drops from ~2.04 MB to ~0.36 MB/op)
- `renderShortReadsZoomed`: `19.648 -> 20.167 ms/op` (unchanged within noise), alloc `4.16 -> 4.17 MB/op`

Verified with `./gradlew test`.

---

### 10. Use TreeMap for bucket lookup in PackedFeatures

- **Branch:** `pr/packed-features-treemap`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/packed-features-treemap
- **Suggested PR Title:** `Use TreeMap for bucket lookup in PackedFeatures`
- **Diff size:** `+13/-15` in `src/main/java/org/igv/track/PackedFeatures.java`, `+43/-0` in `src/test/java/org/igv/track/PackedFeaturesTest.java`

#### Body

`PackedFeatures.packFeatures` stored start-position buckets in a `LinkedHashMap` and iterated over every remaining key on every packed row (`O(rows * buckets)`).

Replace `LinkedHashMap` with a `TreeMap` and jump directly to the next eligible bucket with `ceilingEntry(nextStart)`, removing empty buckets immediately. When `nextStart <= key` (e.g., zero-length features when `MINIMUM_FEATURE_SPACING == 0`), advance with `higherEntry(key)` so features at the same position pack onto separate rows instead of stacking or looping.

Isolated JMH (`packDenseFeatures`): `7.109 -> 1.633 ms/op` (-77.0%), alloc `653.2 -> 712.1 KB/op` (+9.0%).

Added `testZeroLengthFeaturesAtSamePosition` and `testMultiRowNonOverlappingPacking` to `PackedFeaturesTest`. Verified with `./gradlew test`.

---

### 11. Use primitive tables and clamp alignment counts

- **Branch:** `pr/dense-alignment-counts`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/dense-alignment-counts
- **Suggested PR Title:** `Use primitive tables and clamp alignment counts`
- **Diff size:** `+40/-31` in `src/main/java/org/igv/alignment/DenseAlignmentCounts.java`, `+72/-0` in `src/test/java/org/igv/alignment/DenseAlignmentCountsTest.java`

#### Body

`DenseAlignmentCounts` stored per-base counts and quality sums in three `HashMap<Byte, int[]>` maps, boxing `byte` keys and hashing on every base of every read during pileup counting. `incBlockCounts` also iterated over bases outside `[start, start + nPts)` only to discard them in `incPositionCount`.

Replace the three `Map<Byte, int[]>` fields with `int[256][]` tables indexed by `toUpperCase(b) & 0xFF` (keeping `nucleotides` updated identically for `getBases()`, and returning `0` instead of NPE for unseen bases in `getPosCount`/`getNegCount`), and clamp `incBlockCounts` to `[this.start, this.start + nPts)`. `BaseAlignmentCounts` and `SparseAlignmentCounts` are untouched so `SparseAlignmentCounts` stays consistent across blocks and deletions at tile boundaries.

Isolated JMH:
- `countShortCoverage`: `92.005 -> 34.138 ms/op` (-62.9%), alloc `4.00 -> 4.01 MB/op`
- `countLongCoverage`: `239.700 -> 89.923 ms/op` (-62.5%), alloc `5.61 -> 5.61 MB/op`

Added `testStraddlingBlocksDeletionsAndNonAcgtnBases` to `DenseAlignmentCountsTest` covering blocks and deletions straddling `[start, end)`, lowercase/uppercase IUPAC bases on both strands, unseen non-ACGTN bases, and `SparseAlignmentCounts` boundary consistency. Verified with `./gradlew test`.

---

### 12. Use BitSet and TreeMap in AlignmentPacker

- **Branch:** `pr/alignment-packer-treemap-bitset`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/alignment-packer-treemap-bitset
- **Suggested PR Title:** `Use BitSet and TreeMap in AlignmentPacker`
- **Diff size:** `+66/-92` in `src/main/java/org/igv/alignment/AlignmentPacker.java`, `+209/-0` in `src/test/java/org/igv/alignment/AlignmentPackerTest.java`

#### Body

During dense alignment packing, `DenseBucketCollection.getNextBucket` scanned base-by-base across empty array slots (and did not clamp negative `bucketNumber` before indexing `bucketArray`), while `SparseBucketCollection.removeBuckets` copied and re-sorted all remaining keys after every row that emptied a bucket. `packAlignments` also pre-allocated `new ArrayList<>(10000)` per group regardless of group size.

Replace `getNextBucket` + `removeBuckets` on the package-private `BucketCollection` with `pollNext(int)`: back `DenseBucketCollection` with a `BitSet` (`nextSetBit`, clamping `bucketNumber < 0` to `0`) and `SparseBucketCollection` with a `TreeMap` (`ceilingEntry`, removing emptied buckets immediately). Size `alignmentRows` from each group's alignment count (`initialRowCapacity`), making `AlignmentPacker` net 26 lines shorter.

Isolated JMH:
- `packShortAlignments`: `6.785 -> 2.296 ms/op` (-66.2%), alloc `1.37 -> 1.32 MB/op` (-3.4%)
- `packSparseAlignments`: `4.637 -> 0.915 ms/op` (-80.3%), alloc `466.4 -> 359.2 KB/op` (-23.0%)

Added `AlignmentPackerTest` covering `DenseBucketCollection` and `SparseBucketCollection` polling (priority order, negative `bucketNumber`, stale empty buckets, draining), >10 Mb sparse packing, `viewAsPairs`, and soft-clipped reads starting before coordinate 0. Verified with `./gradlew test`.

> **Before submitting:** Eyeball a real BAM/CRAM in IGV with paired-end (`viewAsPairs`), group-by-tag, and a wide (>10 Mb) sparse view, and note what you verified in the PR description.

---

### 13. Reuse single Graphics2D in HeatmapRenderer

- **Branch:** `pr/heatmap-single-g2d`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/heatmap-single-g2d
- **Suggested PR Title:** `Reuse single Graphics2D in HeatmapRenderer`
- **Diff size:** `+28/-10` in `src/main/java/org/igv/renderer/HeatmapRenderer.java`

#### Body

`HeatmapRenderer.renderScores` called `context.getGraphic2DForColor(graphColor)` for every visible score, creating and caching a separate `Graphics2D` clone in `RenderContext` for every distinct RGB value in a continuous color scale, and computed `colorScale.getColor(...)` even for scores clipped off-screen.

Create one `Graphics2D` copy per `renderScores` call (disposed in a `finally` block around a private helper so the main body stays unindented), update its color only when the drawn color changes (falling back to the context's initial color if `graphColor` is `null`), and defer color lookup until `pStart < maxX`.

Isolated JMH (`renderHeatmap`): `2.421 -> 0.676 ms/op` (-72.1%), alloc `563.8 -> 481.6 KB/op` (-14.6%; excluding the 480 KB `1200x100` `BufferedImage`, rendering allocation drops from ~83.8 KB to ~1.6 KB/op). Verified with `./gradlew test`.

> **Before submitting:** Verify **Save SVG Image** (`SVGGraphics2D`) and a DNA methylation heatmap track (`DataType.DNA_METHYLATION`) in the IGV GUI, and mention both in the PR description.
