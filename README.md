# igv-bench

Companion benchmarking, JFR profiling, and golden-pixel verification harness for [`jalvstad/igv`](https://github.com/jalvstad/igv) (fork of [`igvteam/igv`](https://github.com/igvteam/igv)).

## Expected Directory Layout

```text
<parent>/
├── igv/         # fork of igvteam/igv (clean upstream PR branches + fast-igv)
└── igv-bench/   # this repository
```

`settings.gradle` uses Gradle's `includeBuild('../igv')` so benchmarks always compile directly against whatever branch is currently checked out in `../igv`, keeping upstream PRs 100% free of benchmark dependencies.

## Usage

```bash
./gradlew compileJava
```
