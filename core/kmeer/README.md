# Kmeer import

`:core:kmeer` converts Kmeer CMO files and the default resource library in an
adaptation ZIP into QQ-targeted Velum themes. It runs on JDK 21.

```sh
./gradlew :core:kmeer:run --args='library "/path/to/adaptation.zip" /path/to/compatibility-themes'
./gradlew :core:kmeer:run --args='convert "/path/to/theme.cmo.png" /path/to/theme.vtheme --base-dir /path/to/compatibility-themes'
./gradlew :core:kmeer:run --args='inspect "/path/to/theme.cmo.png"'
```

Use a new output path. Omit the `.vtheme` suffix to write a directory.
`--base-dir` accepts the selected base's directory or a directory containing
the generated bases and validates the subtheme before writing it. Without it,
the subtheme still declares its parent. Install the declared parent in Velum
before importing the subtheme. Unrecognized host modules use `velum.base.glass`.

Each output includes `conversion-report.json` with an entry per source
resource or setting. File-name-only settings are reported when the CMO
does not contain their media. Compiled NinePatch images retain their
original bytes. Bounded-size PNGs with a source NinePatch border retain
that border and receive the same `.9.png` suffix. Author comments appear
in directory `theme.json` and in the report. The Velum exporter strips
JSON comments when packing.

Themes with regional host overrides include `mix-suggestions.json`. Its
host entries contain a compatible theme ID and selectors for a manager
to use when creating the regional layers. Relaxed visual equivalents
include the floating tab bar in place of its Kmeer expand glyph,
adjustable header spacing for layout modes, and the static image as a
video poster when both are supplied. Velum triggers chat Easter eggs
from sent messages. The legacy Kmeer trigger checks draft input.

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
