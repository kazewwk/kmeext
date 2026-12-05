# Kmeer import

`:core:kmeer` converts Kmeer CMO files and the default resource library in an
adaptation ZIP into QQ-targeted Velum themes. It runs on JDK 21.

```sh
./gradlew :core:kmeer:run --args='library "/path/to/adaptation.zip" /path/to/compatibility-themes'
./gradlew :core:kmeer:run --args='convert "/path/to/theme.cmo.png" /path/to/theme.vtheme --base-dir /path/to/compatibility-themes'
./gradlew :core:kmeer:run --args='convert "/path/to/theme.zip" /path/to/variants --base-dir /path/to/compatibility-themes'
./gradlew :core:kmeer:run --args='inspect "/path/to/theme.cmo.png"'
```

Use a new output path. Omit the `.vtheme` suffix to write a directory.
A ZIP with several CMO variants writes one directory per variant.
For file-name settings, the ZIP import looks for an exact match by relative
path or a unique basename, preferring media near the CMO. An embedded
resource takes precedence over a matching ZIP file.
`--base-dir` accepts the selected base's directory or a directory containing
the generated bases and validates the subtheme before writing it. Without it,
the subtheme still declares its parent. Install the declared parent in Velum
before importing the subtheme. Unrecognized host modules use `velum.base.glass`.

Each output includes `conversion-report.json` with an entry per source
resource or setting. The report lists unresolved file-name settings and
records the member path of each imported loose file. Compiled NinePatch
images retain their original bytes. Bounded-size PNGs with a source NinePatch border retain
that border and receive the same `.9.png` suffix. Author comments appear
in directory `theme.json` and in the report. The Velum exporter strips
JSON comments when packing.

Themes with regional host overrides include `mix-suggestions.json`. Its
host entries contain a compatible theme ID and selectors for a manager
to use when creating the regional layers. Relaxed visual equivalents
include the floating tab bar in place of its Kmeer expand glyph,
adjustable header spacing for layout modes, and the static image as a
video poster when both are supplied. Exported chat Easter eggs match
slash-separated, case-sensitive keywords in the input field, with
`scope: "input"` and `duration: 0`.

## Default library authorization

The authorization table applies to the SHA-256-verified `assets/lolita`
from Kmeer adaptation 3.14.4 for QQ 9.3.70. It records only the module,
symbolic resource ID and observed checksum parity. The entries were
derived by matching the module and ID from the adaptation's resource-name
constants to the library index, using the rule in
[`docs/research/kmeer.md`](../../docs/research/kmeer.md#67-默认资源库适配包-payload).

An account link or an even checksum excludes the resource before its media
columns are read. A row with both odd and even lookups is excluded as well.
Rows without verified odd-only evidence, including rows from other payloads,
are skipped with a separate report reason. The report includes the name and
reason for each skipped resource and counts confirmed account requirements
in `authorizationSkipped`. Unfilled base slots retain the host styling.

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
The importer bounds the central directory to 1 MiB and the one selected
`assets/lolita` member to 64 MiB. It does not open other members.

## Tests

```sh
./gradlew :core:kmeer:test
VELUM_KMEER_SAMPLES=/path/to/samples ./gradlew :core:kmeer:test
```

The second command expects the two original theme ZIPs and the original
adaptation ZIP in one directory. The integration tests accept either the
original adaptation filename or `adaptation-3.14.4-qq9.3.70.zip`.
