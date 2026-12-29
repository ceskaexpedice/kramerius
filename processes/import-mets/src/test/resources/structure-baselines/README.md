# METS structure baselines

Run `./gradlew :processes:import-mets:test --tests '*MetsStructureTest'` as the primary compatibility check for converter refactoring. Each row records a FOXML object and its ordered RELS-EXT statements. The comparison aliases generated UUIDs and excludes the image-server `tiles-url`, which has a separate serialization test.

The eight accepted `convertedOld` exports are represented by `representative-page`, `sound-abe370-0000cd`, `sound-abe370-0000bu`, `sound-abe370-00034f`, `gramophone-records`, `phonograph-cylinders`, `electronic-periodical-supplements-missing-pdf`, and `aba007-0003c4`. The first seven run against checked-in METS sources. `aba007-0003c4` is kept as a reference snapshot pending recovery of its source package.
