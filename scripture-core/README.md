# PARAKLETOS Scripture Core

PK-DEV-02A: dependency-free Java 8-compatible corpus engine.

## Implemented

- Immutable edition and reference identity.
- Bounded UTF-8 TSV import.
- SHA-256 verification.
- Duplicate and malformed-record rejection.
- Exact reference and chapter retrieval.
- Local reading authorization interface.
- Rights recheck before import exposure and each lookup.

## Format

Four tab-separated fields per record:

book_id, chapter_number, verse_number, exact_text

The source checksum covers the complete original file.

## Boundaries

Synthetic fixtures only. No Bible edition is bundled.

The ReadAuthority interface must receive independently authenticated
rights decisions before production use. The test authority is not
a production permission registry.

Revocation blocks subsequent API reads; it cannot retract content
already returned to a caller.

The engine is an in-memory snapshot, not a persistent Android
SQLite repository. Database integration, migration, notes,
bookmarks, signed manifests and physical-device integration
remain separate implementation gates.