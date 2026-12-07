# Kmeer import

`:core:kmeer` converts Kmeer CMO files and the default resource library in an
adaptation ZIP into Kmeext themes with QQ and WeChat views. It runs on JDK 21.

```sh
./gradlew :core:kmeer:run --args='library "/path/to/adaptation.zip" /path/to/compatibility-themes'
./gradlew :core:kmeer:run --args='convert "/path/to/theme.cmo.png" /path/to/theme.kxtheme --base-dir /path/to/compatibility-themes'
./gradlew :core:kmeer:run --args='convert "/path/to/theme.zip" /path/to/variants --base-dir /path/to/compatibility-themes'
./gradlew :core:kmeer:run --args='inspect "/path/to/theme.cmo.png"'
```

Use a new output path. Omit the `.kxtheme` suffix to write a directory.
A ZIP with several CMO variants writes one directory per variant.
For file-name settings, the ZIP import looks for an exact match by relative
path or a unique basename, preferring media near the CMO. An embedded
resource takes precedence over a matching ZIP file.
`--base-dir` accepts the selected base's directory or a directory containing
the generated bases and validates the subtheme before writing it. A regional
override also requires its declared base. The manager installs the seven
shipped bases on initialization. A blank host selects `kmeer.compat.usagi`.
An unknown global host selects the same base and adds a notice. Unrecognized
regional hosts inherit the global base and add a notice.

Each output includes `conversion-report.json` with an entry per source
resource or setting. The report lists unresolved file-name settings and
records the member path of each imported loose file. Compiled NinePatch
images retain their original bytes. Bounded-size PNGs with a source NinePatch border retain
that border and receive the same `.9.png` suffix. Author comments appear
in directory `theme.json` and in the report. The Kmeext exporter strips
JSON comments when packing.

Themes with regional host overrides include `kmeer-parents.json`. The
resolver applies each regional base before overlaying the variant. The report
stores original host values. A single CMO missing referenced media sets
`needsDistributionZip` and shows the distribution ZIP hint. Relaxed visual equivalents
include the floating tab bar in place of its Kmeer expand glyph,
adjustable header spacing for layout modes, and the static image as a
video poster when both are supplied. Exported chat Easter eggs match
slash-separated, case-sensitive keywords in the input field, with
`scope: "input"` and `duration: 0`.

## Built-in compatibility bases

The seven bases under `themes/kmeer.compat.*` use the named media from
Kmeer adaptation 3.14.4 for QQ 9.3.70. Kmeer's author licenses distribution
with Kmeext. See [NOTICE](../../NOTICE.md) for the asset license. The base
manifest records resource-library provenance and SHA-256. A later import uses
the adaptation version in the original archive filename as its package
version. Kmeer themes use `versionCode` as a conversion revision within that
source version, allowing shipped bases to add effect fields on upgrade. An unversioned archive uses `0.0.0` unless its resource library can be
identified as the version shipped here.

The library importer reads known-module `AobaImage` rows. It checks the
account-association column and skips `tao_zi` before reading media. The
`authorizationSkipped` count describes only excluded account-linked rows
among named entries. For each asset ID, `kmeer-resources.json` records the
paths by density and whether the original PNG has `npTc`. Theme slots reuse
the preserved byte files when possible. The conversion report identifies
preserved-only media and the slots they would need.

## Reader scope

The module parses Realm file format 23 using the [Realm Core 13.27
on-disk structures](https://github.com/realm/realm-core/tree/v13.27.0/src/realm).
It traverses committed table and cluster arrays and reads named scalar
strings, integers and binary values, including Realm split blobs.
Kmeer application schemas 1 and 4 are supported. General Realm collections,
links, queries, write transactions and format upgrades are outside its scope.
Account-linked rows and the embedded cache in the adaptation pack are
excluded from theme styling.

The CMO and Realm inputs are limited to 256 MiB and each decoded asset to
64 MiB. Tables are limited to 100,000 rows. The adaptation distribution also
contains unrelated executable files and can exceed 256 MiB as a ZIP.
The importer uses the common ZIP32 central directory reader. EFS names use
UTF-8, legacy names use GB18030, and comments are skipped. Only the selected
`assets/lolita` member is opened, with a 64 MiB limit. Theme ZIPs read their
selected CMO variants and referenced media under an aggregate 256 MiB limit.

## Tests

```sh
./gradlew :core:kmeer:test
KMEEXT_KMEER_SAMPLES=/path/to/samples ./gradlew :core:kmeer:test
```

The second command expects the two original theme ZIPs and the original
adaptation ZIP in one directory. The integration tests accept either the
original adaptation filename or `adaptation-3.14.4-qq9.3.70.zip`.

Phase two preserves Kmeer background layers, image and video geometry, audio
references, density preference and separate layout units. The ported defaults
are marked in source and credited in NOTICE.
