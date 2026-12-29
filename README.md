# PARAKLETOS

Offline Android Scripture reader. The native development entry point is
ug.co.parakletos.reader.ReaderActivity in reader-native (Android API 26+).

The home screen resumes the last successfully loaded chapter. Bible, Search
and Saved open the reader, offline search and personal study tools.
Reading settings control type size, night mode and high contrast.

## Development

Compile the Java sources under reader-native/src together with scripture-core/src,
scripture-pack/src and scripture-storage/src using Android SDK 34 and Java 8
language compatibility. Use reader-native/AndroidManifest.xml for the development app.
The separate offline-bootstrap and scripture-import modules support earlier
bootstrap and import workflows.

The development build requires a separately provisioned WEBP asset directory
containing engwebp.tsv, ExplicitEmptyReferences.tsv, EditionManifest.json and
PublisherRights.html. Preserve the pinned hashes and local validation checks.
Corpus assets, signing material, installed APKs and device evidence are excluded.

## Verification

The 0.2.6-dev reader was exercised on an Android 14 emulator, including chapter
selection and resume, Search, Saved and reading settings. All eight ReaderDisplayProbe
checks passed. Physical acceptance of this version and approved artwork integration
remain pending. The development app is not a production release.
