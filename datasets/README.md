# datasets — the single deployed copy of the curated artifacts

Moved here from the documentation repository (`Resources/Datasets/`, commit `a67f38a`) at
Sprint 1b, as Decision 28 requires: one copy, moved once. The version-controlled files are
authoritative; anything the backend loads from them into PostgreSQL is a derived load.

| Path | Holds |
|---|---|
| `curation-rules.json` | The one rule file: careers cleaning rules and vocabularies, knowledge-base rules, and the frozen retrieval configuration (`evaluation`: encoder, chunking, k, threshold). The runtime reads its values from here; they are never copied into `application.yml`. |
| `careers.csv` | The careers dataset (Table 3.1 schema, plus `status` and Decision 46's route flags). |
| `provenance.csv` | Per-field provenance for `careers.csv`. |
| `sources.csv` | The source register, with each licence quoted and the attribution text the application must show. |
| `knowledge-base/documents/*.md` | The 63 knowledge-base documents. The `profile-`, `sector-` and `field-` files are generated; never edit them by hand. |
| `assistant/intent-examples.json` | The assistant's intent detection (Decision 64, items U1 and K4): the example phrases of each intent, the general questions it is calibrated against, and the keyword rules for pay and demand, for distress, and for a vague "what now?" (where-to-start plan, Phase 1). The runtime embeds the phrases at start-up; edit the file to teach the assistant a new phrasing. |
| `knowledge-base/documents.csv` | The document register, with each document's origin (`uk`, `international`, `kenya` or `dataset`), which the prompt names beside a passage (Decision 69(e)). |
| `knowledge-base/kb-provenance.csv` | Per-section provenance for the adapted documents. |

**Line endings are pinned to LF** (`.gitattributes`), because chunking must see the same bytes on
every checkout.

**Curation still happens in the documentation repository.** Its research records stay there: the
evaluation sets and their sealed results, the dated source copies, the KeSIC and KeSCO extracts,
the exclusion log, the distribution table, the manifest and the spot-check sheets. Its tools
(`Resources/Datasets/tools/`) read the files here through the `CAREERGUIDANCE_DATA_DIR`
environment variable, pointed at this folder. Change the data here, then run the validators there.
