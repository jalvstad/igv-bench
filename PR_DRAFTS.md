# IGV Pull Request Drafts

Ready-to-paste PR drafts for all 14 single-purpose `pr/*` branches (branched off `main`), ordered by user-facing impact. All 14 branches pass the existing IGV test suite and 52 golden checksum checks unchanged.

---

## 1. Skip GenArk lookup for local genome files

- **Branch:** `pr/skip-genark-local-genome`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/skip-genark-local-genome
- **Suggested PR Title:** `Skip GenArk lookup for local genome files`
- **Diff size:** `+2/-1` in `src/main/java/org/igv/ui/genome/GenomeListManager.java`

### Body

When adding a local genome file in `GenomeListManager.addGenomeItem`, IGV calls `HostedGenomes.getGenomeListItem(id)` unconditionally. If the ID is not in the small IGV hosted list, `HostedGenomes` downloads and parses the ~50,000-entry UCSC GenArk list over HTTP, even though a local path can never match a hosted `GenomeListItem` (whose `equals` checks both `id` and `path`).

Guard the lookup with `FileUtils.isRemote(genomeListItem.getPath())` so local genomes skip the remote GenArk fetch.

Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because this only short-circuits an unreachable equality match on local paths.

---

## 2. Key HttpUtils URL caches by string in CHM

- **Branch:** `pr/http-url-cache-keys`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/http-url-cache-keys
- **Suggested PR Title:** `Key HttpUtils URL caches by string in CHM`
- **Diff size:** `+19/-17` in `src/main/java/org/igv/util/HttpUtils.java`

### Body

`HttpUtils` stores `headURLCache` and `redirectCache` as `HashMap<URL, ...>` and `contentLengthCache` as a plain `HashMap<String, Long>`. Using `java.net.URL` as a map key triggers blocking DNS resolution inside `URL.equals`/`hashCode`, and `HttpUtils` is a singleton accessed concurrently across loader threads (where `redirectCache` also had a `containsKey` + `get` TOCTOU race).

Switch all three caches to `ConcurrentHashMap`, key `headURLCache` and `redirectCache` by `url.toExternalForm()`, and fetch `CachedRedirect` with a single `get()`.

Isolated JMH (`httpHeaderLookups`): `19.423 -> 10.706 ms/op` (-44.9%), alloc `1.78 -> 1.79 MB/op` (+0.5%). Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because cache lookup behavior is unchanged aside from avoiding DNS hashing and map races.

---

## 3. Cache resolved index path in SamReaderPool

- **Branch:** `pr/sam-reader-pool-cache-index`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/sam-reader-pool-cache-index
- **Suggested PR Title:** `Cache resolved index path in SamReaderPool`
- **Diff size:** `+8/-5` in `src/main/java/org/igv/alignment/reader/SamReaderPool.java`

### Body

Every time `SamReaderPool.createReader` opens an additional `SamReader` for parallel queries, it re-runs `getExplicitIndexPath` and `getIndexPath` even when remote `indexBytes` are already cached. For remote BAM/CRAM files without an explicit index path, that triggers repeated HTTP HEAD probes across `.bai`/`.csi`/`.crai` candidates; for local files, repeated filesystem stats.

Cache the resolved index path in a `cachedIndexPath` field (accessed only under `synchronized` `getReader`/`getReaderIterator`), still retrying cleanly if an earlier lookup failed.

Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because this caches an idempotent path resolution within a single `SamReaderPool` instance.

---

## 4. Avoid redundant buffers in FastaIndexedSequence

- **Branch:** `pr/fasta-direct-read`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/fasta-direct-read
- **Suggested PR Title:** `Avoid redundant buffers in FastaIndexedSequence`
- **Diff size:** `+14/-7` in `src/main/java/org/igv/feature/genome/fasta/FastaIndexedSequence.java`

### Body

`FastaIndexedSequence.readBytes` opens a fresh stream, performs one `seek` + `readFully`, and immediately closes it, yet wrapped the stream in a 1 MB `IGVSeekableBufferedStream` on every call (allocating 1 MB per local read and over-fetching 1 MB per HTTP range request). `getSequence` also stripped newlines through a `ByteArrayOutputStream`, copying the sequence twice.

Use `getStreamFor(path)` directly in `readBytes`, and copy line slices straight into a pre-sized `byte[end - start]` array (growing/trimming only if needed).

Isolated JMH (`fastaGetSeq`): `42.491 -> 2.632 ms/op` (-93.8%), alloc `200.46 MB -> 284.8 KB/op` (-99.9%). Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because `getSequence` returns identical bytes and is already covered by existing FASTA tests.

---

## 5. Lazily init zlib and avoid extra decompress copy

- **Branch:** `pr/compression-utils-lazy-single-alloc`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/compression-utils-lazy-single-alloc
- **Suggested PR Title:** `Lazily init zlib and avoid extra decompress copy`
- **Diff size:** `+22/-16` in `src/main/java/org/igv/util/CompressionUtils.java`

### Body

Callers such as `BBFile` and `HicFile` instantiate `new CompressionUtils()` per compressed block. The constructor eagerly allocated both a native `Inflater` and an unused `Deflater`, and `decompress` always allocated both `outbuf` and a `ByteArrayOutputStream` plus a final `toByteArray()` copy even when a single `inflate` finished the block. Multi-chunk loops also replaced `decompressor` without calling `end()`.

Initialize `Inflater`/`Deflater` lazily on first use, call `decompressor.end()` before recreating it for subsequent chunks, guard `outbuf` against zero-sized estimates, and return `outbuf` (or a trimmed copy) directly when single-chunk inflation completes in one pass.

Isolated JMH (`compressionDecompress`): `28.176 -> 4.648 ms/op` (-83.5%), alloc `1.58 MB -> 527.2 KB/op` (-66.6%). Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because `CompressionUtilsTest` already covers single- and multi-chunk compress/decompress paths.

---

## 6. Use primitive tables and clamp alignment counts

- **Branch:** `pr/dense-alignment-counts`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/dense-alignment-counts
- **Suggested PR Title:** `Use primitive tables and clamp alignment counts`
- **Diff size:** `+41/-33` in `src/main/java/org/igv/alignment/BaseAlignmentCounts.java`, `src/main/java/org/igv/alignment/DenseAlignmentCounts.java`

### Body

`DenseAlignmentCounts` stored per-nucleotide counts and qualities in three `HashMap<Byte, int[]>` maps, boxing `byte` keys and hashing on every base of every read. In addition, `incBlockCounts` and the deletion / no-block loops in `BaseAlignmentCounts.incCounts` iterated across bases outside `[start, end)` only to discard them one by one.

Replace the three `Map<Byte, int[]>` fields with `int[256][]` tables indexed by `toUpperCase(b) & 0xFF` (keeping `nucleotides` updated identically for `getBases()`), and clamp block, deletion, and no-block loops to `[start, end)`.

Isolated JMH:
- `countShortCoverage`: `89.154 -> 25.240 ms/op` (-71.7%), alloc `4.00 -> 4.01 MB/op` (+0.0%)
- `countLongCoverage`: `235.509 -> 73.651 ms/op` (-68.7%), alloc `5.61 -> 5.61 MB/op` (+0.0%)

Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because pileup counts and `getBases()` outputs are identical.

---

## 7. Use BitSet and TreeMap in AlignmentPacker

- **Branch:** `pr/alignment-packer-treemap-bitset`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/alignment-packer-treemap-bitset
- **Suggested PR Title:** `Use BitSet and TreeMap in AlignmentPacker`
- **Diff size:** `+65/-92` in `src/main/java/org/igv/alignment/AlignmentPacker.java`

### Body

During dense alignment packing, `DenseBucketCollection.getNextBucket` scanned base-by-base across empty array slots, and `SparseBucketCollection.removeBuckets` copied and re-sorted all remaining keys after every row that emptied a bucket. `packAlignments` also pre-allocated `new ArrayList<>(10000)` for every group regardless of alignment count.

Replace the package-private `BucketCollection` lookup with `pollNext(int)`: back `DenseBucketCollection` with a `BitSet` (`nextSetBit`) and `SparseBucketCollection` with a `TreeMap` (`ceilingEntry` + immediate removal on empty), and size `alignmentRows` from the group's alignment count.

Isolated JMH:
- `packShortAlignments`: `6.785 -> 2.296 ms/op` (-66.2%), alloc `1.37 -> 1.32 MB/op` (-3.4%)
- `packSparseAlignments`: `4.637 -> 0.915 ms/op` (-80.3%), alloc `466.4 -> 359.2 KB/op` (-23.0%)

Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because row packing order is unchanged.

---

## 8. Build SAMAlignment blocks from CigarElements

- **Branch:** `pr/sam-alignment-cigar-elements`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/sam-alignment-cigar-elements
- **Suggested PR Title:** `Build SAMAlignment blocks from CigarElements`
- **Diff size:** `+65/-45` in `src/main/java/org/igv/alignment/SAMAlignment.java`

### Body

`SAMAlignment.createAlignmentBlocks` and `getLeadingHardClipLength` called `record.getCigarString()` and reparsed the CIGAR text via `buildOperators`, allocating a CIGAR `String`, `StringBuilder`, and a `List<CigarOperator>` on every read even though htsjdk's `SAMRecord.getCigar()` already holds parsed `CigarElement`s.

Iterate `record.getCigar().getCigarElements()` directly, merging adjacent identical operators only when present (zero allocations in the common case) and pre-sizing `gaps` to `nRealGaps`. `buildOperators` is left intact for `SbxUtils`.

Isolated JMH (`samParseLongReads`): `11.929 -> 6.335 ms/op` (-46.9%), alloc `13.91 -> 8.55 MB/op` (-38.5%). Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because alignment blocks, insertions, and gaps are identical for all CIGAR operators.

---

## 9. Cull offscreen blocks and reuse row ref sequence

- **Branch:** `pr/alignment-renderer-culling`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/alignment-renderer-culling
- **Suggested PR Title:** `Cull offscreen blocks and reuse row ref sequence`
- **Diff size:** `+84/-36` in `src/main/java/org/igv/alignment/AlignmentRenderer.java`

### Body

In `AlignmentRenderer.drawAlignment`, mismatch rendering fetched `genome.getSequence(chr, start, end)` for every alignment block (including offscreen blocks on long or spliced reads), allocating a fresh reference `byte[]` copy per block.

Fetch the visible row's reference sequence lazily once per row in `renderAlignments` (for standard mismatch mode), skip blocks with `end <= bpStart || start >= bpEnd`, and compare bases directly against `rowRef` while keeping per-block reference fetching for bisulfite/NOMe-seq and existing soft-clip/quick-consensus logic intact.

Isolated JMH:
- `renderShortReadsZoomed`: `15.716 -> 14.282 ms/op` (-9.1%), alloc `4.16 -> 4.16 MB/op` (0.0%)
- `renderLongReadsZoomed`: `19.672 -> 18.597 ms/op` (-5.5%), alloc `5.88 -> 4.18 MB/op` (-28.9%; excluding the 3.84 MB 1200×800 `BufferedImage`, rendering alloc drops from ~2.04 MB to ~0.34 MB/op, -83%)

Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because rendered pixel output is bit-for-bit identical.

---

## 10. Use TreeMap for bucket lookup in PackedFeatures

- **Branch:** `pr/packed-features-treemap`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/packed-features-treemap
- **Suggested PR Title:** `Use TreeMap for bucket lookup in PackedFeatures`
- **Diff size:** `+12/-15` in `src/main/java/org/igv/track/PackedFeatures.java`

### Body

`PackedFeatures.packFeatures` stored start-position buckets in a `LinkedHashMap` and scanned every remaining key on every packed row, turning dense feature packing into `O(rows * buckets)` work.

Use a `TreeMap` and jump directly to the next eligible bucket with `ceilingEntry(nextStart)` (falling back to `higherEntry(key)` when `nextStart <= key` so zero-length features never stack onto the same row), removing emptied buckets immediately.

Isolated JMH (`packDenseFeatures`): `7.109 -> 1.633 ms/op` (-77.0%), alloc `653.2 -> 712.1 KB/op` (+9.0%). Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because packed row assignments are unchanged.

---

## 11. Avoid regex and extra URL decode in GFFCodec

- **Branch:** `pr/gff-clean-fastpaths`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/gff-clean-fastpaths
- **Suggested PR Title:** `Avoid regex and extra URL decode in GFFCodec`
- **Diff size:** `+36/-16` in `src/main/java/org/igv/feature/tribble/GFFCodec.java`, `src/main/java/org/igv/util/StringUtils.java`

### Body

`GFFCodec` parsed every start/end coordinate via `Double.parseDouble`, stripped quotes in GFF2/GTF attributes with regex `replaceAll("\"", "")`, ran `URLDecoder.decode` on every GFF3 key and value even when no `%` or `+` was present, allocated `colorNames` per feature, and did double `containsKey` + `get` lookups across attribute maps.

Try `Integer.parseInt` first with a `Double.parseDouble` fallback for floats/whitespace, replace quote `replaceAll` with an `indexOf('"')` check + literal `replace`, short-circuit `StringUtils.decodeURL` when neither `%` nor `+` is present, hoist `COLOR_NAMES` to a constant, and collapse `containsKey` + `get` to single `get` calls.

Isolated JMH:
- `parseDenseGtf`: `160.094 -> 89.030 ms/op` (-44.4%), alloc `148.75 -> 54.55 MB/op` (-63.3%)
- `parseGff3`: `175.116 -> 131.641 ms/op` (-24.8%), alloc `81.65 -> 71.60 MB/op` (-12.3%)

Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because parsed feature fields and attributes are identical.

---

## 12. Reuse single Graphics2D in HeatmapRenderer

- **Branch:** `pr/heatmap-single-g2d`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/heatmap-single-g2d
- **Suggested PR Title:** `Reuse single Graphics2D in HeatmapRenderer`
- **Diff size:** `+70/-61` in `src/main/java/org/igv/renderer/HeatmapRenderer.java`

### Body

`HeatmapRenderer.renderScores` called `context.getGraphic2DForColor(graphColor)` for every visible score, creating and caching a separate `Graphics2D` instance in `RenderContext` for every distinct color in a continuous heatmap scale, and computed `colorScale.getColor(...)` even for scores clipped off-screen.

Create a single `Graphics2D` copy per call, dispose it in a `finally` block, update its color only when `graphColor` changes, and defer color lookup until `pStart < maxX`.

Isolated JMH (`renderHeatmap`): `1.061 -> 0.748 ms/op` (-29.5%), alloc `563.8 -> 481.6 KB/op` (-14.6%; excluding the 480 KB 1200×100 `BufferedImage`, rendering alloc drops from ~83.8 KB to ~1.6 KB/op, -98%). Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because rendered heatmap pixels are bit-for-bit identical.

---

## 13. Avoid quote regex and reparsing in IGVBEDCodec

- **Branch:** `pr/bed-clean-fastpaths`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/bed-clean-fastpaths
- **Suggested PR Title:** `Avoid quote regex and reparsing in IGVBEDCodec`
- **Diff size:** `+12/-5` in `src/main/java/org/igv/feature/tribble/IGVBEDCodec.java`

### Body

`IGVBEDCodec.decode` ran regex `tokens[3].replaceAll("\"", "")` on every BED line with a name column, and `createExons` parsed `tokens[6]` and `tokens[7]` (`thickStart`/`thickEnd`) a second time even though `decode` had already parsed them a few lines earlier.

Skip quote stripping unless `tokens[3]` contains `'"'` (then use literal `replace`), and pass the already-parsed `thickStart`/`thickEnd` into a private `createExons` overload while keeping the existing 5-argument public `createExons` method intact.

Isolated JMH (`parseBed`): `112.352 -> 100.766 ms/op` (-10.3%), alloc `74.10 -> 59.63 MB/op` (-19.5%). Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because decoded BED features and exons are identical.

---

## 14. Fix tag color cache key in AlignmentRenderer

- **Branch:** `pr/alignment-renderer-tag-color-bug`
- **Compare:** https://github.com/jalvstad/igv/compare/main...pr/alignment-renderer-tag-color-bug
- **Suggested PR Title:** `Fix tag color cache key in AlignmentRenderer`
- **Diff size:** `+1/-1` in `src/main/java/org/igv/alignment/AlignmentRenderer.java`

### Body

In `AlignmentRenderer.getAlignmentColor` (`case TAG` with a `groupByTag` set), `tagValueColors` is queried with `ctableKey` (`groupByTag + ":" + group`), but on a cache miss the table was inserted under `group` instead of `ctableKey`. As a result, every lookup missed and rebuilt a new color table (e.g. `getTenXColorTable(group)` for `HP`) on every alignment.

Store the created table under `ctableKey` so subsequent lookups hit the cache.

Existing test suite and 52 golden checksums pass unchanged. No new unit tests required because this is a 1-line typo fix in a private cache map lookup/insert pair.
